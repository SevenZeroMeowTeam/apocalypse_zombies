"""离线把模组的着色器渲染成 PNG —— 不开 Minecraft 也能看到效果。

为什么需要它
------------
本模组的演出层大半是 shader 写的，但 **shader 只在玩家的机器上编译**。
本机开不了图形客户端（本目录的沙箱不允许起窗口），于是以前只能「写完 → 打包 →
装到游戏里 → 让玩家自己看」，出错也是玩家先看到。

这个脚本用本机的 OpenGL 3.3 上下文（moderngl）把 shader 真正跑一遍：
- 走的是**和 Minecraft 一样的 GLSL 150 管线**（同一个 Mesa 驱动，同一个显卡）；
- 编译失败会在这里就报出来，不用等玩家；
- 编译通过就**真的渲染一帧存成 PNG**，效果直接能看。

用法
----
    python tools/shader_preview.py                     # 渲染全部
    python tools/shader_preview.py --only sky          # 只渲染天幕
    python tools/shader_preview.py --list              # 列出可渲染项
"""
from __future__ import annotations

import argparse
import math
import pathlib
import struct
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SHADERS = ROOT / "src/main/resources/assets/apocalypse_zombies/shaders"
OUT_DIR = ROOT / "build/shader-preview"

# —— 全屏三角形/四边形的顶点（和 MC 的 PostPass 一样用 NDC）
QUAD = [(-1.0, -1.0), (3.0, -1.0), (-1.0, 3.0)]


def make_context():
    import moderngl
    return moderngl.create_standalone_context(require=330)


def load(path: pathlib.Path) -> str:
    """读取 shader 源码。Minecraft 会在 #version 之外注入 uniform，这里只做最小处理。"""
    return path.read_text(encoding="utf-8")


def build_program(ctx, vsrc: str, fsrc: str, uniforms: dict):
    """编译 program 并设置 uniform。uniform 名不存在时静默跳过（和 MC 的 safeGetUniform 一致）。"""
    prog = ctx.program(vertex_shader=vsrc, fragment_shader=fsrc)
    for name, value in uniforms.items():
        if name not in prog:
            continue
        try:
            if hasattr(value, "read"):          # 贴图 → 绑到 sampler
                # moderngl 5.x：sampler uniform 要用 u.texture = tex 并 tex.use(unit)
                prog[name].texture = value
                value.use(0)
            elif isinstance(value, bool):
                prog[name].value = float(value)
            elif isinstance(value, (int, float)):
                prog[name].value = float(value)
            elif len(value) == 2:
                prog[name].value = tuple(float(v) for v in value)
            elif len(value) == 3:
                prog[name].value = tuple(float(v) for v in value)
            elif len(value) == 4:
                prog[name].value = tuple(float(v) for v in value)
        except Exception:
            pass
    return prog


def render(ctx, prog, width: int, height: int, uniforms: dict, label: str):
    """渲染一帧到 PNG。"""
    import moderngl
    from PIL import Image

    fbo = ctx.simple_framebuffer((width, height))
    fbo.use()
    ctx.clear(0.0, 0.0, 0.0, 0.0)

    # 全屏三角形：NDC 坐标直接当顶点属性
    vertices = [(-1.0, -1.0), (3.0, -1.0), (-1.0, 3.0)]
    data = b"".join(struct.pack("<2f", x, y) for x, y in vertices)
    vbo = ctx.buffer(data)
    try:
        vao = ctx.vertex_array(prog, [(vbo, "2f", "in_position")])
        vao.render(moderngl.TRIANGLES, 3)
    except Exception as exc:
        print(f"    draw failed: {exc}")
        return None
    data = fbo.read(components=3, alignment=1)
    img = Image.frombytes("RGB", (width, height), data).transpose(Image.Transpose.FLIP_TOP_BOTTOM)
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    path = OUT_DIR / (label + ".png")
    img.save(path)
    return path


def preview_orbit_sky(ctx, width, height):
    """轨道维度的程序化天幕：三层星场 + 银河 + 地球 + 月球。"""
    vsrc = load(SHADERS / "core/orbit_sky.vsh")
    fsrc = load(SHADERS / "core/orbit_sky.fsh")
    # 把 MC 注入的 Position 属性改成本脚本用的名字
    vsrc = vsrc.replace("in vec3 Position;", "in vec2 in_position;")
    vsrc = vsrc.replace("vUV = Position.xy;", "vUV = in_position;")
    vsrc = vsrc.replace("gl_Position = vec4(Position.xy, 0.9999, 1.0);",
                        "gl_Position = vec4(in_position, 0.9999, 1.0);")
    prog = build_program(ctx, vsrc, fsrc, {
        "CamForward": (0.0, 0.0, 1.0),
        "CamRight": (1.0, 0.0, 0.0),
        "CamUp": (0.0, 1.0, 0.0),
        "TanHalf": math.tan(math.radians(70.0) * 0.5),
        "Aspect": width / height,
        "Alpha": 1.0,
        "GameTime": 12.0,
    })
    return render(ctx, prog, width, height, {}, "orbit_sky")


def preview_orbit_beam(ctx, width, height):
    """实体光柱：世界空间圆柱 quad 的四段体积渐变。"""
    vsrc = load(SHADERS / "core/orbit_beam.vsh")
    fsrc = load(SHADERS / "core/orbit_beam.fsh")
    # 本脚本用「包围盒 NDC + UV0 角向/高度」模拟 Java 那边的圆柱 quad
    vsrc = """
#version 150
in vec2 in_position;
out vec2 texCoord0;
out vec4 vertexColor;
void main() {
    // 角向：x 方向 0..1 绕柱一周；高度：y 方向 0..1
    float ang = (in_position.x * 0.5 + 0.5);
    float h = (in_position.y * 0.5 + 0.5);
    texCoord0 = vec2(ang, h);
    vertexColor = vec4(1.0);
    gl_Position = vec4(in_position, 0.0, 1.0);
}
"""
    prog = build_program(ctx, vsrc, fsrc, {
        "ModelViewMat": [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1],
        "ProjMat": [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1],
        "ColorModulator": (1.0, 1.0, 1.0, 1.0),
        "GameTime": 3.0,
        "Radius": 3.0,
        "Strength": 1.0,
        "Energy": 0.85,
        "Haze": 0.4,
        "Core": (1.0, 0.98, 0.95),
        "Body": (1.0, 0.2, 0.12),
        "Deep": (0.62, 0.0, 0.02),
        "Scanline": 0.35,
    })
    return render(ctx, prog, width, height, {}, "orbit_beam")


def preview_orbital(ctx, width, height):
    """打击合成器：拿一张合成图当输入，跑一遍冲击帧/分级/颗粒。"""
    from PIL import Image
    vsrc = """
#version 150
in vec2 in_position;
out vec2 texCoord;
void main() {
    texCoord = in_position * 0.5 + 0.5;
    gl_Position = vec4(in_position, 0.0, 1.0);
}
"""
    fsrc = load(SHADERS / "program/orbital.fsh")
    # 造一张输入图：暖色渐变 + 几个亮块 + 暗角，模拟「打击瞬间的画面」
    base = Image.new("RGB", (width, height))
    px = base.load()
    for y in range(height):
        for x in range(width):
            u = x / width
            v = y / height
            r = int(40 + 180 * (1.0 - v) * (0.4 + 0.6 * math.sin(u * 6.0) ** 2))
            g = int(30 + 90 * (1.0 - v) * 0.7)
            b = int(60 + 120 * (1.0 - u) * 0.5)
            if 0.42 < u < 0.58 and 0.38 < v < 0.62:
                r, g, b = 245, 235, 220
            px[x, y] = (min(r, 255), min(g, 255), min(b, 255))
    tex = ctx.texture((width, height), 3)
    tex.write(base.tobytes())
    prog = build_program(ctx, vsrc, fsrc, {
        "DiffuseSampler": tex,
        "InSize": (width, height),
        "OutSize": (width, height),
        "Time": 2.0,
        "Strength": 1.0,
        "Radial": 0.6,
        "Chroma": 0.5,
        "Impact": 1.0,
        "Flash": 0.0,
        "Vignette": 0.5,
        "Grade": (0.16, 0.04, 0.01),
        "ZoomBlur": 0.35,
        "Bloom": 0.65,
        "Desaturate": 0.35,
        "Contrast": 0.55,
        "Grain": 0.35,
        "ImpactMode": 0.0,
        "ImpactStrength": 0.9,
        "ImpactCenter": (0.5, 0.5),
        "Exposure": 1.0,
        "Accent": (1.0, 0.33, 0.06),
    })
    path = render(ctx, prog, width, height, {}, "orbital_impact")
    tex.release()
    return path


def _gun_camera(width, height):
    """轨道炮的 3/4 侧视机位：相机完全在枪身空间里，炮口在画面左侧。"""
    pos = (-22.0, 8.7, -9.0)
    target = (0.0, 0.0, -4.5)
    fwd = [target[i] - pos[i] for i in range(3)]
    n = math.sqrt(sum(c * c for c in fwd))
    fwd = [c / n for c in fwd]
    # right = normalize(cross(fwd, worldUp))，up = cross(right, fwd)
    right = [-fwd[2], 0.0, fwd[0]]
    n = math.sqrt(sum(c * c for c in right))
    right = [c / n for c in right]
    up = [
        right[1] * fwd[2] - right[2] * fwd[1],
        right[2] * fwd[0] - right[0] * fwd[2],
        right[0] * fwd[1] - right[1] * fwd[0],
    ]
    tan_half = math.tan(math.radians(45.0) * 0.5)
    return {
        "CamPos": tuple(pos),
        "CamForward": tuple(fwd),
        "CamRight": tuple(right),
        "CamUp": tuple(up),
        "TanHalf": tan_half,
        "Aspect": width / height,
        # 每像素的张切空间尺寸 = 2*tanHalf/画面高度
        "PixelSize": 2.0 * tan_half / height,
        "Charge": 0.80,
        "Fired": -1.0,
        "GameTime": 7.5,
        "Alpha": 1.0,
    }


def _render_gun(ctx, width, height, label, over):
    """渲染轨道炮近景。over = 需要覆盖的 uniform。"""
    vsrc = load(SHADERS / "core/orbit_gun.vsh")
    fsrc = load(SHADERS / "core/orbit_gun.fsh")
    # 本脚本的顶点属性叫 in_position（MC 里叫 Position）
    vsrc = vsrc.replace("in vec3 Position;", "in vec2 in_position;")
    vsrc = vsrc.replace("vUV = Position.xy;", "vUV = in_position;")
    vsrc = vsrc.replace("gl_Position = vec4(Position.xy, 0.9999, 1.0);",
                        "gl_Position = vec4(in_position, 0.9999, 1.0);")
    uniforms = _gun_camera(width, height)
    uniforms.update(over)
    prog = build_program(ctx, vsrc, fsrc, uniforms)
    return render(ctx, prog, width, height, {}, label)


def preview_orbit_gun(ctx, width, height):
    """轨道炮「弧光长矛」：解析 SDF 炮体（充能中，充电波正沿炮身向炮口推进）。"""
    return _render_gun(ctx, width, height, "orbit_gun", {})


def preview_orbit_gun_fired(ctx, width, height):
    """轨道炮：开火瞬间（炮口闪光 + 后坐 + 出膛弹道）。"""
    return _render_gun(ctx, width, height, "orbit_gun_fired",
                       {"Charge": 1.0, "Fired": 0.06})


# ————————————————————————————————————————————————————————————
#  轨道炮多机位时间轴（v6.1，与 OrbitalGunStage.CAM_TIMES / CAM_POSES 保持一致）
# ————————————————————————————————————————————————————————————

GUN_LOCK_TICKS = 140          # 与 Config.lock_ticks 默认一致
GUN_FIRE_TICKS = 7
GUN_WATCH_TICKS = 9
GUN_LOCK_KEY_COUNT = 5
# 前 5 个刻度 = 锁定时长的倍率；后 2 个 = 锁定结束后再过的 tick 数
GUN_CAM_TIMES = [0.0, 0.20, 0.45, 0.75, 1.0, GUN_FIRE_TICKS, GUN_FIRE_TICKS + GUN_WATCH_TICKS]
# 每行 = px, py, pz, tx, ty, tz, tanHalf（炮身空间：炮轴 y=0，炮口 z=-18）
GUN_CAM_POSES = [
    (-34.0, 11.0, 4.0, -1.0, 0.0, -5.0, 0.50),    # M0 远景建立
    (-30.0, 9.0, 1.0, -0.6, 0.0, -6.0, 0.46),     # M0→M1 边界
    (-12.0, 3.5, -7.0, -0.4, 0.1, -10.0, 0.36),   # M1 沿炮身掠行
    (-6.5, 2.0, -15.0, 0.0, 0.1, -17.2, 0.24),    # M2 炮口特写（v6.5 重摆到炮口组正侧前方）
    (-6.2, 1.9, -15.4, 0.0, 0.1, -17.2, 0.24),    # M2→fire 保持段（微推近）
    (-14.0, 6.5, -3.0, 0.0, 0.2, -16.5, 0.36),    # M3 开火推离（拉到 23 单位外，白闪只占头 2 tick）
    (-5.0, 15.0, 7.0, 0.0, -0.5, -24.0, 0.46),    # M4 目送
]


def gun_camera_at(elapsed, lock=GUN_LOCK_TICKS):
    """按 OrbitalGunStage 的机位时间轴插值出 (px,py,pz,tx,ty,tz,tanHalf)。"""
    def key_time(i):
        return GUN_CAM_TIMES[i] * lock if i < GUN_LOCK_KEY_COUNT else lock + GUN_CAM_TIMES[i]

    a = GUN_CAM_POSES[0]
    b = GUN_CAM_POSES[0]
    t = 0.0
    for i in range(len(GUN_CAM_POSES) - 1):
        t0, t1 = key_time(i), key_time(i + 1)
        if t0 <= elapsed <= t1:
            a, b = GUN_CAM_POSES[i], GUN_CAM_POSES[i + 1]
            t = (elapsed - t0) / (t1 - t0) if t1 > t0 else 0.0
            break
        if elapsed < t0:
            a = b = GUN_CAM_POSES[i]
            break
        a = b = GUN_CAM_POSES[i + 1]
    s = t * t * (3.0 - 2.0 * t)
    return [a[c] + (b[c] - a[c]) * s for c in range(7)]


def _gun_uniforms_from_shot(shot, width, height, charge, fired):
    """把一个机位快照转成 orbit_gun.fsh 的相机 uniforms（与 _gun_camera 同一套基向量）。"""
    px, py, pz, tx, ty, tz, tan_half = shot
    pos = (px, py, pz)
    target = (tx, ty, tz)
    fwd = [target[i] - pos[i] for i in range(3)]
    n = math.sqrt(sum(c * c for c in fwd))
    fwd = [c / n for c in fwd]
    right = [-fwd[2], 0.0, fwd[0]]
    n = math.sqrt(sum(c * c for c in right))
    right = [c / n for c in right]
    up = [
        right[1] * fwd[2] - right[2] * fwd[1],
        right[2] * fwd[0] - right[0] * fwd[2],
        right[0] * fwd[1] - right[1] * fwd[0],
    ]
    return {
        "CamPos": tuple(pos),
        "CamForward": tuple(fwd),
        "CamRight": tuple(right),
        "CamUp": tuple(up),
        "TanHalf": tan_half,
        "Aspect": width / height,
        "PixelSize": 2.0 * tan_half / height,
        "Charge": charge,
        "Fired": fired,
        "GameTime": 7.5,
        "Alpha": 1.0,
    }


def preview_orbit_gun_shots(ctx, width, height):
    """轨道炮多机位剪辑：M0 远景 → M1 掠行 → M2 特写 → M3 开火 → M4 目送。

    用的就是游戏里 v6.1 的同一条机位时间轴 —— 这里渲出来的每一帧
    就是玩家在对应 tick 看到的画面构图。
    """
    shots = [
        ("orbit_gun_m0", 0.10 * GUN_LOCK_TICKS),
        ("orbit_gun_m1", 0.35 * GUN_LOCK_TICKS),
        ("orbit_gun_m2", 0.92 * GUN_LOCK_TICKS),
        ("orbit_gun_m3", GUN_LOCK_TICKS + 3.0),
        ("orbit_gun_m4", GUN_LOCK_TICKS + 11.0),
    ]
    last = None
    for name, elapsed in shots:
        # 与 Java 侧一致：未开火必须给 -1（给 0 会触发 gFlash=1 的白爆帧，污染自检）
        fired = (elapsed - GUN_LOCK_TICKS) / 20.0 if elapsed > GUN_LOCK_TICKS else -1.0
        charge = min(1.0, elapsed / GUN_LOCK_TICKS)
        uniforms = _gun_uniforms_from_shot(gun_camera_at(elapsed), width, height, charge, fired)
        vsrc = load(SHADERS / "core/orbit_gun.vsh")
        fsrc = load(SHADERS / "core/orbit_gun.fsh")
        vsrc = vsrc.replace("in vec3 Position;", "in vec2 in_position;")
        vsrc = vsrc.replace("vUV = Position.xy;", "vUV = in_position;")
        vsrc = vsrc.replace("gl_Position = vec4(Position.xy, 0.9999, 1.0);",
                            "gl_Position = vec4(in_position, 0.9999, 1.0);")
        prog = build_program(ctx, vsrc, fsrc, uniforms)
        path = render(ctx, prog, width, height, {}, name)
        analyze_gun_png(path, name)
        last = path
    return last


def analyze_gun_png(path, label="orbit_gun"):
    """用 Pillow 量一下渲染结果：覆盖率、亮度、剪影形状。"""
    from PIL import Image

    img = Image.open(path).convert("RGB")
    w, h = img.size
    px = img.load()
    bright = []
    for y in range(h):
        for x in range(w):
            r, g, b = px[x, y]
            bright.append((r, g, b))

    def lum(c):
        return (0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]) / 255.0

    # 背景 = 全黑（shader 在没打到炮的地方写 vec4(0,0,0,0)）
    mask = [[max(bright[y * w + x]) > 8 for x in range(w)] for y in range(h)]
    total = w * h
    cover = sum(sum(row) for row in mask) / total
    mean_lum = sum(lum(c) for c in bright) / total
    gun_lum = [lum(bright[y * w + x]) for y in range(h) for x in range(w)
               if mask[y][x]]
    peak = max((max(c) for c in bright), default=0)
    hot = sum(1 for c in bright if max(c) > 200) / total
    cyan = sum(1 for c in bright if c[2] > 40 and c[2] > c[0] * 1.35) / total

    # 剪影：包围盒、逐列高度
    cols = [x for x in range(w) if any(mask[y][x] for y in range(h))]
    rows = [y for y in range(h) if any(mask[y][x] for x in range(w))]
    info = {
        "label": label,
        "size": f"{w}x{h}",
        "coverage": cover,
        "mean_lum": mean_lum,
        "gun_mean_lum": (sum(gun_lum) / len(gun_lum)) if gun_lum else 0.0,
        "peak": peak,
        "hot_frac": hot,
        "cyan_frac": cyan,
    }
    if cols:
        x0, x1 = cols[0], cols[-1]
        info["bbox"] = (x0, min(rows), x1, max(rows))
        info["aspect"] = (x1 - x0) / max(1, max(rows) - min(rows))
        col_h = []
        for x in range(x0, x1 + 1):
            ys = [y for y in range(h) if mask[y][x]]
            col_h.append((max(ys) - min(ys) + 1) if ys else 0)
        span = len(col_h)
        muzzle = sum(col_h[:max(1, span // 5)]) / max(1, span // 5)
        mid = sum(col_h[span // 2 - span // 10: span // 2 + span // 10]) / max(1, span // 5)
        info["muzzle_h"] = muzzle
        info["mid_h"] = mid
        info["muzzle_wider"] = muzzle > mid * 1.15
    print(f"  [{label}] {info['size']}  非背景像素 {cover*100:.1f}%  "
          f"平均亮度 {mean_lum:.4f}  枪体平均亮度 {info['gun_mean_lum']:.4f}  "
          f"峰值 {peak}  过曝像素 {hot*100:.2f}%  青色(能量辉光) {cyan*100:.2f}%")
    if "bbox" in info:
        print(f"      剪影包围盒 {info['bbox']}  长宽比 {info['aspect']:.2f}  "
              f"炮口端高度 {info['muzzle_h']:.1f}px vs 中段 {info['mid_h']:.1f}px  "
              f"炮口更宽: {info['muzzle_wider']}")
    return info


# ————————————————————————————————————————————————————————————
#  HUD 图形层（core/orbit_hud）：一个形状 = 一个四边形
# ————————————————————————————————————————————————————————————
#
#  布局：名字, 模式, 参数, x, y, 宽, 高, 颜色, 透明度, 取样点x, 取样点y
#  顺序即绘制顺序（投影在面板下面）。
#
#  HUD 形状是**绝对像素坐标**（和 Java 侧一致），所以画布尺寸是固定的：
#  下面的取样点坐标都按这个画布写死。
HUD_CANVAS = (960, 420)
HUD_SHAPES = [
    ("shadowA", 1, 6, 46, 36, 268, 148, 0x05070C, 0.60, 180, 177),
    ("plateA", 0, 6, 60, 50, 240, 120, 0x1B2430, 0.96, 180, 110),
    ("shadowB", 1, 3, 54, 214, 172, 68, 0x05070C, 0.60, 140, 280),
    ("plateB", 0, 3, 60, 220, 160, 56, 0x2E4A5C, 0.96, 140, 248),
    ("plateC", 0, 6, 480, 340, 180, 60, 0x4A3B6B, 0.96, 570, 370),
    ("discFill", 2, 0, 364, 74, 72, 72, 0xE08A3C, 1.0, 400, 110),
    ("discGlow", 2, 2, 464, 74, 72, 72, 0x40E0D0, 1.0, 500, 110),
    ("discRing", 2, 3, 564, 74, 72, 72, 0xE05A8A, 1.0, 600, 76),
    ("arc", 3, 4, 668, 68, 84, 84, 0x49D8FF, 1.0, 710, 70),
    ("reticle", 6, 4, 808, 78, 64, 64, 0xFFD166, 1.0, 840, 110),
    ("rule", 7, 4, 60, 330, 360, 6, 0x9AE66E, 1.0, 100, 333),
]


def _hud_vertex_data(shapes):
    """把形状列表变成顶点数据，编码方式与 Java 侧 OrbitHudShapes 完全一致。"""
    verts = []
    for shape in shapes:
        (_name, mode, param, x, y, w, h, rgb, alpha) = shape[:9]
        packed = (((rgb >> 19) & 0x1F) << 11) | (((rgb >> 10) & 0x3F) << 5) | ((rgb >> 3) & 0x1F)
        hi = (packed >> 8) & 0xFF
        lo = packed & 0xFF
        a8 = max(0, min(255, int(round(alpha * 255.0))))
        state = 0x80 | ((param & 7) << 4) | (mode & 0xF)
        u = w + 0.25
        v = h + 0.25
        corners = [
            ((x, y), (u, v)),
            ((x, y + h), (u, v + 0.5)),
            ((x + w, y + h), (u + 0.5, v + 0.5)),
            ((x + w, y), (u + 0.5, v)),
        ]
        for i in (0, 1, 2, 0, 2, 3):
            (px, py), (uu, vv) = corners[i]
            verts.append((px, py, uu, vv, hi / 255.0, lo / 255.0, a8 / 255.0, state / 255.0))
    return verts


def preview_orbit_hud(ctx, width, height):
    """HUD 图形层：面板 / 投影 / 圆盘 / 进度弧 / 准星 / 标尺。

    HUD 形状用的是**绝对像素坐标**（和 Java 侧一样，布局是固定像素的），
    所以预览必须用 HUD_SHAPES 布局所依据的画布尺寸，否则形状会画到画布外。
    """
    import moderngl
    from PIL import Image

    canvas_w, canvas_h = HUD_CANVAS

    vsrc = """
#version 150
in vec2 in_pos;
in vec2 in_uv;
in vec4 in_color;
uniform vec2 ScreenSize;
out vec2 texCoord0;
out vec4 vertexColor;
void main() {
    vec2 ndc = vec2(in_pos.x / ScreenSize.x * 2.0 - 1.0, 1.0 - in_pos.y / ScreenSize.y * 2.0);
    gl_Position = vec4(ndc, 0.0, 1.0);
    texCoord0 = in_uv;
    vertexColor = in_color;
}
"""
    fsrc = load(SHADERS / "core/orbit_hud.fsh")
    prog = build_program(ctx, vsrc, fsrc, {
        "ColorModulator": (1.0, 1.0, 1.0, 1.0),
        "ScreenSize": (float(canvas_w), float(canvas_h)),
    })

    verts = _hud_vertex_data(HUD_SHAPES)
    data = b"".join(struct.pack("<8f", *v) for v in verts)
    vbo = ctx.buffer(data)

    fbo = ctx.simple_framebuffer((canvas_w, canvas_h))
    fbo.use()
    ctx.clear(0.0, 0.0, 0.0, 0.0)
    ctx.enable(ctx.BLEND)
    # moderngl 5.x 的 blend_func 只有 setter 可用
    ctx.blend_func = (ctx.SRC_ALPHA, ctx.ONE_MINUS_SRC_ALPHA)
    vao = ctx.vertex_array(prog, [(vbo, "2f 2f 4f", "in_pos", "in_uv", "in_color")])
    vao.render(moderngl.TRIANGLES, len(verts))
    data = fbo.read(components=4, alignment=1)
    img = Image.frombytes("RGBA", (canvas_w, canvas_h), data).transpose(Image.Transpose.FLIP_TOP_BOTTOM)
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    path = OUT_DIR / "orbit_hud.png"
    img.save(path)
    return path


def analyze_hud_png(path):
    """量一下 HUD 预览图：颜色种类、圆角轮廓、进度弧填充、抗锯齿中间值。"""
    from PIL import Image

    img = Image.open(path).convert("RGBA")
    w, h = img.size
    data = img.load()

    exact = set()
    quant = set()
    aa = 0
    opaque = 0
    for y in range(h):
        for x in range(w):
            r, g, b, a = data[x, y]
            if 0 < a < 255:
                aa += 1
            if a >= 200:
                opaque += 1
                exact.add((r, g, b))
                quant.add((r >> 4, g >> 4, b >> 4))

    # 面板 C（没有投影垫着）用来量圆角：方角的话，左上角应该和内部一样满
    corner = data[480, 340][3]       # 左上角：圆角切掉的地方
    edge = data[570, 340][3]         # 上边中点
    inner = data[570, 370][3]        # 面板内部
    # 方角面板的话，左上角应该和内部一样亮
    rounded = corner < 40 and edge > 200 and inner > 200 and (inner - corner) > 150

    # 进度弧：中心 (710,110)，环半径 40，八个方向各采一个点
    arc_pts = []
    for k in range(8):
        a = k * math.pi / 4.0
        sx = int(round(710.0 + 40.0 * math.sin(a)))
        sy = int(round(110.0 - 40.0 * math.cos(a)))
        r, g, b, al = data[sx, sy]
        arc_pts.append((k * 45, al, r + g + b))
    lit = [p for p in arc_pts if p[1] >= 200 and p[2] > 200]
    dark = [p for p in arc_pts if p[1] >= 200 and p[2] <= 200]
    partial = len(lit) >= 2 and len(dark) >= 2

    # 形状颜色：每个形状取一个代表点，按颜色距离分组
    groups = []
    for shape in HUD_SHAPES:
        name = shape[0]
        r, g, b, a = data[shape[9], shape[10]]
        if a < 8:
            continue
        for grp in groups:
            if (abs(r - grp[0][0]) + abs(g - grp[0][1]) + abs(b - grp[0][2])) < 60:
                grp[1].append(name)
                break
        else:
            groups.append([(r, g, b), [name]])

    print(f"  [orbit_hud] {w}x{h}  不透明像素 {opaque}  "
          f"不同颜色(精确) {len(exact)} / (量化) {len(quant)}  "
          f"形状颜色 {len(groups)} 种")
    for c, members in groups:
        print(f"      {members} -> RGB{c}")
    print(f"      圆角：角 alpha={corner} 边 alpha={edge} 内部 alpha={inner} "
          f"-> {'圆角(不是方角)' if rounded else '方角?!'}")
    print(f"      进度弧：亮段 {len(lit)}/8 暗段 {len(dark)}/8 "
          f"-> {'部分填充' if partial else '没有部分填充?!'}")
    print(f"      抗锯齿：0<alpha<255 的像素 {aa} 个 "
          f"-> {'有中间值(边缘被抗锯齿)' if aa > 100 else '没有中间值?!'}")
    return {
        "distinct_exact": len(exact),
        "distinct_quant": len(quant),
        "shape_colours": len(groups),
        "aa_pixels": aa,
        "corner_alpha": corner,
        "edge_alpha": edge,
        "inner_alpha": inner,
        "rounded": rounded,
        "arc_lit": len(lit),
        "arc_dark": len(dark),
        "arc_partial": partial,
    }


def _lum_stats(pixels, w, h, label):
    """量一张图：平均亮度 / 峰值 / 亮区半径（亮区 = 亮度 > 峰值的 2%）。"""
    total = w * h
    lums = []
    for i in range(total):
        r = pixels[i * 3] / 255.0
        g = pixels[i * 3 + 1] / 255.0
        b = pixels[i * 3 + 2] / 255.0
        lums.append(0.2126 * r + 0.7152 * g + 0.0722 * b)
    peak = max(lums) if lums else 0.0
    mean = sum(lums) / total if total else 0.0
    cut = max(peak * 0.02, 1.0e-4)
    cx, cy = w / 2.0, h / 2.0
    radius = 0.0
    bright = 0
    for y in range(h):
        for x in range(w):
            if lums[y * w + x] > cut:
                bright += 1
                d = max(abs(x + 0.5 - cx), abs(y + 0.5 - cy))
                if d > radius:
                    radius = d
    print(f"     {label:>8s} {w:4d}x{h:<4d} 平均亮度 {mean:.6f}  峰值 {peak:.4f}  "
          f"亮区 {bright:6d}px  亮区半径 {radius:5.1f}px ({radius / max(1.0, max(cx, cy)) * 100:5.2f}% 半宽)")
    return {"mean": mean, "peak": peak, "radius": radius, "bright": bright,
            "spread": radius / max(1.0, max(cx, cy))}


def _bind_sampler(prog, name, tex, unit):
    """把纹理绑到纹理单元，并把 sampler uniform 指到那个单元。

    moderngl 的 sampler uniform 存的是**纹理单元号**（不是纹理 id），
    所以这里先 use(unit) 再写 uniform 值。
    """
    tex.use(unit)
    prog[name].value = unit


def preview_bloom(ctx, width, height):
    """bloom 金字塔：纯黑背景 + 中央亮方块 → 5 级降采样 → 4 级升采样 → 合成。

    打印每一级的平均亮度 / 峰值 / 亮区半径，用来验证「越往下越暗、越往外越散」。
    """
    import moderngl
    from PIL import Image

    vsrc = """
#version 150
in vec2 in_position;
out vec2 texCoord;
void main() {
    texCoord = in_position * 0.5 + 0.5;
    gl_Position = vec4(in_position, 0.0, 1.0);
}
"""
    prog_down = ctx.program(vertex_shader=vsrc,
                            fragment_shader=load(SHADERS / "program/orbit_bloom_down.fsh"))
    prog_up = ctx.program(vertex_shader=vsrc,
                          fragment_shader=load(SHADERS / "program/orbit_bloom_up.fsh"))

    data = b"".join(struct.pack("<2f", x, y) for x, y in QUAD)
    vbo = ctx.buffer(data)
    vao_down = ctx.vertex_array(prog_down, [(vbo, "2f", "in_position")])
    vao_up = ctx.vertex_array(prog_up, [(vbo, "2f", "in_position")])

    # 输入图：纯黑背景 + 中央一个小亮方块（模拟打击瞬间的一点强光）
    base = Image.new("RGB", (width, height), (0, 0, 0))
    px = base.load()
    cx, cy = width // 2, height // 2
    side = max(2, width // 64)
    for y in range(cy - side, cy + side):
        for x in range(cx - side, cx + side):
            px[x, y] = (255, 255, 255)
    src = ctx.texture((width, height), 3)
    src.write(base.tobytes())

    def new_target(w, h):
        tex = ctx.texture((w, h), 3)
        fbo = ctx.framebuffer(color_attachments=[tex])
        return tex, fbo

    # —— 降采样 5 级（首级做亮部提取）——
    print(f"  [bloom] 降采样（源 {width}x{height}，亮方块 {side * 2}px，亮部阈值 0.5）")
    levels = []
    src_tex = src
    src_w, src_h = width, height
    for i in range(5):
        nw, nh = max(1, (src_w + 1) // 2), max(1, (src_h + 1) // 2)
        tex, fbo = new_target(nw, nh)
        fbo.use()
        ctx.clear(0.0, 0.0, 0.0, 1.0)
        prog_down["InSize"] = (float(src_w), float(src_h))
        prog_down["Threshold"] = 0.5
        prog_down["Prefilter"] = 1.0 if i == 0 else 0.0
        # 差分提取关掉：用阈值提取（AuxSampler 仍然要绑上，否则纹理单元是空的）
        prog_down["DiffPrefilter"] = 0.0
        _bind_sampler(prog_down, "DiffuseSampler", src_tex, 0)
        _bind_sampler(prog_down, "AuxSampler", src_tex, 1)
        vao_down.render(moderngl.TRIANGLES, 3)
        levels.append({"tex": tex, "fbo": fbo, "w": nw, "h": nh})
        src_tex, src_w, src_h = tex, nw, nh

    down_stats = []
    for i, lv in enumerate(levels):
        raw = lv["fbo"].read(components=3, alignment=1)
        down_stats.append(_lum_stats(raw, lv["w"], lv["h"], f"D{i}"))

    # —— 升采样 4 次（加到下面一级上）——
    print("  [bloom] 升采样（9 抽样 tent 滤波后加到下面一级）")
    small_tex = levels[4]["tex"]
    small_w, small_h = levels[4]["w"], levels[4]["h"]
    ups = []
    for i in range(3, -1, -1):
        nw, nh = levels[i]["w"], levels[i]["h"]
        tex, fbo = new_target(nw, nh)
        fbo.use()
        ctx.clear(0.0, 0.0, 0.0, 1.0)
        prog_up["InSize"] = (float(small_w), float(small_h))
        prog_up["Radius"] = 1.0
        prog_up["Strength"] = 1.0
        _bind_sampler(prog_up, "DiffuseSampler", small_tex, 0)
        _bind_sampler(prog_up, "AuxSampler", levels[i]["tex"], 1)
        vao_up.render(moderngl.TRIANGLES, 3)
        ups.append({"tex": tex, "fbo": fbo, "w": nw, "h": nh})
        small_tex, small_w, small_h = tex, nw, nh

    up_stats = []
    for k, uv in enumerate(ups):
        raw = uv["fbo"].read(components=3, alignment=1)
        up_stats.append(_lum_stats(raw, uv["w"], uv["h"], f"U{3 - k}"))

    # —— 合成：output = scene + bloom × strength ——
    bloom_tex = ups[-1]["tex"]
    comp_tex, comp_fbo = new_target(width, height)
    comp_fbo.use()
    ctx.clear(0.0, 0.0, 0.0, 1.0)
    prog_up["InSize"] = (float(ups[-1]["w"]), float(ups[-1]["h"]))
    prog_up["Radius"] = 0.0
    prog_up["Strength"] = 0.8
    _bind_sampler(prog_up, "DiffuseSampler", bloom_tex, 0)
    _bind_sampler(prog_up, "AuxSampler", src, 1)
    vao_up.render(moderngl.TRIANGLES, 3)

    print("  [bloom] 合成（output = scene + bloom × 0.8）")
    raw = comp_fbo.read(components=3, alignment=1)
    comp_stats = _lum_stats(raw, width, height, "composite")

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    out = OUT_DIR / "bloom_composite.png"
    Image.frombytes("RGB", (width, height), raw).transpose(Image.Transpose.FLIP_TOP_BOTTOM).save(out)

    # —— 结论 ——
    dimming = down_stats[-1]["peak"] < down_stats[0]["peak"]
    spreading = down_stats[-1]["spread"] > down_stats[0]["spread"]
    up_bigger = up_stats[-1]["radius"] >= up_stats[0]["radius"]
    print(f"     逐级变暗（峰值 {down_stats[0]['peak']:.4f} → {down_stats[-1]['peak']:.4f}）: "
          f"{'是' if dimming else '否'}")
    print(f"     逐级外扩（亮区半径占比 {down_stats[0]['spread'] * 100:.2f}% → "
          f"{down_stats[-1]['spread'] * 100:.2f}%）: {'是' if spreading else '否'}")
    print(f"     升采样逐级外扩（亮区半径 {up_stats[0]['radius']:.1f}px → "
          f"{up_stats[-1]['radius']:.1f}px）: {'是' if up_bigger else '否'}   "
          f"合成峰值 {comp_stats['peak']:.4f}")
    return out


PREVIEWS = {
    "sky": ("轨道维度程序化天幕", preview_orbit_sky),
    "beam": ("实体光柱（体积渐变）", preview_orbit_beam),
    "hud": ("HUD 图形层（面板/圆盘/进度弧/准星/标尺）", preview_orbit_hud),
    "gun": ("轨道炮「弧光长矛」（解析 SDF 炮体 · 充能中）", preview_orbit_gun),
    "gun_fired": ("轨道炮：开火瞬间（闪光 + 后坐 + 弹道）", preview_orbit_gun_fired),
    "gun_shots": ("轨道炮多机位剪辑（M0 远景 → M1 掠行 → M2 特写 → M3 开火 → M4 目送）", preview_orbit_gun_shots),
    "orbital": ("打击合成器（冲击帧 + 分级）", preview_orbital),
    "bloom": ("bloom 金字塔（5 级降采样 + 4 级升采样 + 合成）", preview_bloom),
}


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--only", choices=sorted(PREVIEWS), action="append")
    ap.add_argument("--list", action="store_true")
    ap.add_argument("--width", type=int, default=960)
    ap.add_argument("--height", type=int, default=540)
    args = ap.parse_args()

    if args.list:
        for key, (desc, _) in sorted(PREVIEWS.items()):
            print(f"  {key:10s} {desc}")
        return 0

    try:
        ctx = make_context()
    except ImportError:
        print("moderngl not installed - cannot render previews", file=sys.stderr)
        return 1

    print(f"GL {ctx.info.get('GL_VERSION')} | {ctx.info.get('GL_RENDERER')}")
    keys = args.only or sorted(PREVIEWS)
    failures = 0
    for key in keys:
        desc, fn = PREVIEWS[key]
        print(f"[{key}] {desc}")
        try:
            path = fn(ctx, args.width, args.height)
            if path:
                print(f"    -> {path}")
                if key.startswith("gun"):
                    analyze_gun_png(path, key)
                if key == "hud":
                    analyze_hud_png(path)
            else:
                failures += 1
        except Exception as exc:
            print(f"    FAILED: {exc}")
            failures += 1
    print(f"\n{len(keys) - failures}/{len(keys)} previews rendered")
    return 1 if failures else 0


if __name__ == "__main__":
    raise SystemExit(main())
