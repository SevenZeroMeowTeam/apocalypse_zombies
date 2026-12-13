"""silver_bell.bbmodel → Yes Steve Model 模型包（不写入模组）

产物放在 art/ysm/silver_bell/，与 mod 的 geo/animation 资源互不影响，也
不会进 jar。YSM（Yes Steve Model）只渲染 Bedrock 几何里的 cubes，bbmodel 的
mesh 元素（脸片、眼片、迷你蓝鲸、服装）在 YSM 里会整体消失，所以这里把
8784 个网格四边形烘焙成「两面薄方块」：

  * 四边形取一个循环起点，让四个 UV 尽量落在轴对齐矩形的四个角上；
  * 四边形 → 局部盒：X 轴 = q1-q0、Y 轴 = q0-q3、Z 轴 = X×Y（模型里所有
    网格面的绕序法线都是 -Z，即 Z 指向模型内侧），Z 向厚 0.1 单位；
  * 三角面没有对应的原语，只能补成「占一半的平行四边形」，多出的半边一定
    压在邻面上；把整块沿 +Z 沉进去一个厚度，让它确定性地输给正常四边形，
    三角面之间只会有近乎同纹理的抢深度；
  * 方块旋转由轴向矩阵反解 Euler，按 GeoBuilder.applyTransform 的符号约定
    （rx=-x, ry=-y, rz=+z，组合顺序 Rz·Ry·Rx）写回；
  * 北面顶点表 [p3,p7,p5,p1] 与南面 [p8,p4,p2,p6] 的 UV 角点顺序不同，两面
    各写一份逐面 UV，保证两面贴图方向都与原 mesh 一致（YSM 默认双面渲染）。

YSM 一个皮肤只认一张贴图，所以两张 256² 并成 1024×512 图集（2× 最近邻
放大，tex1 整体右移 512），所有 UV 同步 ×2 并取整。

用法：
    py tools/silver_bell_ysm.py            # 生成模型包 + zip（自动 .bak）
    py tools/silver_bell_ysm.py --check    # 只校验并与盘上产物比对
"""
import json
import math
import sys
import zipfile
from io import BytesIO
from pathlib import Path

from PIL import Image

from silver_bell_build import (ANIM_NAMES, ART, FACES, ROOT, bedrock_pivot,
                               bedrock_rotation, build_animations,
                               decode_texture, fnum, write_or_backup)

PACK_DIR = ROOT / "art/ysm/silver_bell"
ZIP_PATH = ROOT / "art/ysm/silver_bell.zip"
MANIFEST_OUT = PACK_DIR / "ysm.json"
MODEL_OUT = PACK_DIR / "models/main.json"
ANIM_MAIN_OUT = PACK_DIR / "animations/main.animation.json"
ANIM_EXTRA_OUT = PACK_DIR / "animations/extra.animation.json"
TEXTURE_OUT = PACK_DIR / "textures/银铃.png"

ATLAS_W, ATLAS_H = 1024, 512
TEX_SCALE = 2           # 256² → 512²，两图并排
TEX_OFFSET = 512        # tex1 在图集里的横向偏移
MESH_THICKNESS = 0.1    # 网格面烘焙厚度（单位，1/160 格）
# 与 mod 网格层同一判据：三角化后最大叉积长度（块²）仍小于 1e-9 的面跳过；
# 本工具坐标是模型单位（1 格 = 16 单位），叉积长度要乘 16²。
DEGENERATE_CROSS = 1e-9 * 16 * 16
FIT_LIMIT = 0.4         # 烘焙后角点位移上限（单位）；0.4u ≈ 0.025 格
MAX_UV_DEV = 96.0       # 逐顶点 UV 偏移上限（图集像素）；最差的是几片细长三角
TARGET_HEIGHT = 1.894   # 成品高度（格）：默认 YSM 模型 43.3u × 0.7 的高度

# YSM 状态机动画名 → 本模型的剪辑。缺省状态不播动画（静止姿态）。
STATE_MAP = {
    "idle": "idle_whale",
    "walk": "walk",
    "run": "run",
    "sneak": "walk",
    "sneaking": "idle_whale",
    "sit": "idle_book",
    "sleep": "sleep_breath",
    "swim": "water",
    "swing_hand": "hammer",
}

ANIM_DISPLAY = {ascii_name: chinese for chinese, ascii_name in ANIM_NAMES.items()}


def _sub(a, b):
    return [a[0] - b[0], a[1] - b[1], a[2] - b[2]]


def _add(a, b):
    return [a[0] + b[0], a[1] + b[1], a[2] + b[2]]


def _mul(a, s):
    return [a[0] * s, a[1] * s, a[2] * s]


def _cross(a, b):
    return [a[1] * b[2] - a[2] * b[1],
            a[2] * b[0] - a[0] * b[2],
            a[0] * b[1] - a[1] * b[0]]


def _len(a):
    return math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])


def _fit(value, sign):
    """UV 尺寸取整后不能为 0（YSM 2.6 要求），按原始方向补 1 像素。"""
    if value != 0:
        return int(value)
    return 1 if sign >= 0 else -1


def _clamp_rect(rect):
    """补出来的 1 像素不能戳出图集边界。"""
    u, v = rect["uv"]
    du, dv = rect["uv_size"]
    if u + du < 0:
        du = -u if u > 0 else 1
    if u + du > ATLAS_W:
        du = ATLAS_W - u
    if v + dv < 0:
        dv = -v if v > 0 else 1
    if v + dv > ATLAS_H:
        dv = ATLAS_H - v
    return {"uv": [u, v], "uv_size": [du, dv]}


def _quad_uv(t, texture):
    """四边形角点的像素 UV → 北/南两面的逐面 UV。

    t = [q0, q1, q2, q3] 的 UV。北面顶点表是 q0,q1,q2,q3，南面是 q1,q0,q3,q2，
    且 GeoBuilder 的角点配对是 [(u2,v1),(u1,v1),(u1,v2),(u2,v2)]，
    所以两面要用方向相反的 u 尺寸。
    """
    u_a, v_a = t[0]
    u_b = t[1][0]
    v_b = t[2][1]
    u0 = round(TEX_SCALE * u_a + texture * TEX_OFFSET)
    u1 = round(TEX_SCALE * u_b + texture * TEX_OFFSET)
    v0 = round(TEX_SCALE * v_a)
    v1 = round(TEX_SCALE * v_b)
    return {
        "north": _clamp_rect({"uv": [u1, v0],
                              "uv_size": [_fit(u0 - u1, u_a - u_b), _fit(v1 - v0, v_b - v_a)]}),
        "south": _clamp_rect({"uv": [u0, v0],
                              "uv_size": [_fit(u1 - u0, u_b - u_a), _fit(v1 - v0, v_b - v_a)]}),
    }


def _cube_face_uv(face, u1, v1, u2, v2):
    """方块面 UV → 图集 UV（tex0 固定）。上下两面按 Bedrock 约定翻转。"""
    if face in ("up", "down"):
        a, b = round(TEX_SCALE * u2), round(TEX_SCALE * u1)
        c, d = round(TEX_SCALE * v2), round(TEX_SCALE * v1)
        return _clamp_rect({"uv": [a, c],
                            "uv_size": [_fit(b - a, u1 - u2), _fit(d - c, v1 - v2)]})
    a, b = round(TEX_SCALE * u1), round(TEX_SCALE * u2)
    c, d = round(TEX_SCALE * v1), round(TEX_SCALE * v2)
    return _clamp_rect({"uv": [a, c],
                        "uv_size": [_fit(b - a, u2 - u1), _fit(d - c, v2 - v1)]})


def _euler_rotation(x_axis, y_axis, z_axis):
    """轴向矩阵 → YSM 方块欧拉角。

    目标旋转 R = [X Y Z]（列向量）。GeoBuilder 用
    M = Rz(rz)·Ry(ry)·Rx(rx) 作用在内部坐标上，内部坐标与 bbmodel 存储坐标
    一致，所以直接对 R 反解 Euler；再按 rx=-x、ry=-y、rz=+z 换回 JSON。
    """
    m20 = x_axis[2]
    b = math.asin(max(-1.0, min(1.0, -m20)))
    a = math.atan2(y_axis[2], z_axis[2])
    c = math.atan2(x_axis[1], x_axis[0])
    return [fnum(-math.degrees(a)), fnum(-math.degrees(b)), fnum(math.degrees(c))]


def _bake_candidate(start, points, uvs, texture, sink, quad):
    """按某个循环起点烘一个盒面，返回 (cube, approx, fit, far, dev)；无效起点返回 None。

    fit  = 北面三个真实角相对原网格顶点的最大位移（模型单位）；
    far  = 第 4 个角相对平行四边形补角的位移（只对四边形有意义）；
    dev  = 北面顶点实际 UV 相对原网格 UV 的最大偏移（图集像素）。
    """
    q = [points[(start + i) % 4] for i in range(4)]
    t = [uvs[(start + i) % 4] for i in range(4)]
    edge_x = _sub(q[1], q[0])
    edge_y = _sub(q[0], q[3])
    sx, sy = _len(edge_x), _len(edge_y)
    if sx < 1e-6 or sy < 1e-6:
        return None     # 这个起点会把盒面压成一条线
    x_axis = _mul(edge_x, 1.0 / sx)
    y_axis = _mul(edge_y, 1.0 / sy)
    z_axis = _cross(x_axis, y_axis)
    if _len(z_axis) < 1e-9:
        return None
    if sink:
        shift = _mul(z_axis, sink / _len(z_axis))
        q = [_add(p, shift) for p in q]
    corner = q[3]
    approx = _len(_sub(q[2], _add(q[3], _mul(x_axis, sx))))
    cube = {
        "origin": [fnum(-(corner[0] + sx)), fnum(corner[1]), fnum(corner[2])],
        "size": [fnum(sx), fnum(sy), MESH_THICKNESS],
        "pivot": [fnum(-corner[0]), fnum(corner[1]), fnum(corner[2])],
        "rotation": _euler_rotation(x_axis, y_axis, z_axis),
        "uv": _quad_uv(t, texture),
    }
    north, north_uv = _reconstruct_north(cube)
    fit = max(_len(_sub(north[i], q[i])) for i in (0, 1, 3))
    far = _len(_sub(north[2], _add(q[3], _mul(x_axis, sx))))
    indexes = range(4) if quad else (0, 1, 2)
    dev = max(math.hypot(north_uv[i][0] - (TEX_SCALE * t[i][0] + texture * TEX_OFFSET),
                         north_uv[i][1] - TEX_SCALE * t[i][1]) for i in indexes)
    return cube, approx, fit, far, dev


def bake_quad(points, uvs, texture, sink=0.0, quad=True):
    """网格面（单位坐标 + 像素 UV）→ 单面薄方块，返回 (cube, approx, fit, dev)。

    刚性矩形只能近似还原剪切过的面，起点要同时照顾几何和贴图：1 单位误差
    ≈ 32 图集像素（16 像素/单位 × 2× 放大），按这个比例加权取最优起点。
    只看 UV 的话，细长三角会选出两条边近乎反平行的起点，把面转飞出去。

    sink>0 时整块沿 +Z（模型内侧）沉 sink 个厚度，用于三角面：补出来的
    「幻影半边」沉底后会输给所有正常面，只剩三角面之间同平面的抢深度。
    """
    best = None
    for start in range(4):
        candidate = _bake_candidate(start, points, uvs, texture, sink, quad)
        if candidate is None:
            continue
        score = candidate[2] * 32.0 + candidate[4]
        if best is None or score < best[0]:
            best = (score, candidate)
    if best is None:
        return None, 0.0, 0.0, 0.0
    cube, approx, fit, far, dev = best[1]
    # 自检：按 GeoBuilder 的解析路径走一遍，北面角点必须落回原面上。
    assert fit < FIT_LIMIT, f"北面角点偏差 {fit:.4f} 超过 {FIT_LIMIT}"
    if quad:
        assert far < FIT_LIMIT, f"北面近似角偏差 {far:.4f} 超过 {FIT_LIMIT}"
    assert dev < MAX_UV_DEV, f"贴图偏移 {dev:.1f}px 超过 {MAX_UV_DEV}px"
    return cube, approx, fit, dev


def _reconstruct_north(cube):
    """按 GeoBuilder 的解析路径还原北面四角与逐顶点 UV（内部坐标 = bbmodel 坐标）。"""
    ox = -(cube["origin"][0] + cube["size"][0])
    oy = cube["origin"][1]
    oz = cube["origin"][2]
    sx, sy, _ = cube["size"]
    corners = [[ox, oy + sy, oz], [ox + sx, oy + sy, oz],
               [ox + sx, oy, oz], [ox, oy, oz]]
    pivot = [-cube["pivot"][0], cube["pivot"][1], cube["pivot"][2]]
    rx, ry, rz = (math.radians(-cube["rotation"][0]),
                  math.radians(-cube["rotation"][1]),
                  math.radians(cube["rotation"][2]))
    cos_x, sin_x = math.cos(rx), math.sin(rx)
    cos_y, sin_y = math.cos(ry), math.sin(ry)
    cos_z, sin_z = math.cos(rz), math.sin(rz)
    out = []
    for p in corners:
        x, y, z = p[0] - pivot[0], p[1] - pivot[1], p[2] - pivot[2]
        y, z = y * cos_x - z * sin_x, y * sin_x + z * cos_x
        x, z = x * cos_y + z * sin_y, -x * sin_y + z * cos_y
        x, y = x * cos_z - y * sin_z, x * sin_z + y * cos_z
        out.append([x + pivot[0], y + pivot[1], z + pivot[2]])
    rect = cube["uv"]["north"]
    u, v = rect["uv"]
    du, dv = rect["uv_size"]
    uvs = [(u + du, v), (u, v), (u, v + dv), (u + du, v + dv)]
    return out, uvs


def _model_bounds(model):
    xs, ys, zs = [], [], []
    for element in model["elements"]:
        kind = element.get("type", "cube")
        if kind == "cube":
            points = [element["from"], element["to"]]
        elif kind == "mesh":
            ox, oy, oz = (float(v) for v in element.get("origin", (0, 0, 0)))
            points = [[ox + float(v[0]), oy + float(v[1]), oz + float(v[2])]
                      for v in element["vertices"].values()]
        else:
            continue
        for p in points:
            xs.append(float(p[0]))
            ys.append(float(p[1]))
            zs.append(float(p[2]))
    return min(xs), max(xs), min(ys), max(ys), min(zs), max(zs)


def build_geometry(model):
    groups = {g["uuid"]: g for g in model["groups"]}
    elements = {e["uuid"]: e for e in model["elements"]}
    parent = {}
    order = []
    by_bone = {}

    def walk(node, parent_uuid):
        if isinstance(node, dict):
            uuid = node["uuid"]
            parent[uuid] = parent_uuid
            order.append(("group", uuid))
            for child in node.get("children", []):
                walk(child, uuid)
        else:
            uuid = node
            parent[uuid] = parent_uuid
            order.append(("element", uuid))
            by_bone.setdefault(parent_uuid, []).append(uuid)

    walk(model["outliner"][0], None)

    stats = {"cubes": 0, "mesh_cubes": 0, "tex1": 0, "tri": 0,
             "degenerate": 0, "approx": 0.0, "fit": 0.0, "uv_dev": 0.0}
    bones = []
    for kind, uuid in order:
        if kind != "group":
            continue
        group = groups[uuid]
        bone = {"name": group["name"], "pivot": bedrock_pivot(group["origin"])}
        if parent[uuid] is not None:
            bone["parent"] = groups[parent[uuid]]["name"]
        if any(abs(v) > 1e-6 for v in group["rotation"]):
            bone["rotation"] = bedrock_rotation(group["rotation"])

        cubes = []
        for element_uuid in by_bone.get(uuid, []):
            element = elements[element_uuid]
            if element.get("type", "cube") != "cube":
                continue
            fx, fy, fz = (float(v) for v in element["from"])
            tx, ty, tz = (float(v) for v in element["to"])
            size = [tx - fx, ty - fy, tz - fz]
            cube = {
                "origin": [fnum(-(fx + size[0])), fnum(fy), fnum(fz)],
                "size": [fnum(size[0]), fnum(size[1]), fnum(size[2])],
                "uv": {},
            }
            for face in FACES:
                data = element["faces"].get(face)
                if not data:
                    continue
                u1, v1, u2, v2 = (float(v) for v in data["uv"])
                cube["uv"][face] = _cube_face_uv(face, u1, v1, u2, v2)
            rotation = element.get("rotation")
            if rotation and any(abs(float(v)) > 1e-6 for v in rotation):
                cube["rotation"] = bedrock_rotation(rotation)
                cube["pivot"] = bedrock_pivot(element.get("origin", [0, 0, 0]))
            cubes.append(cube)
            stats["cubes"] += 1

        for element_uuid in by_bone.get(uuid, []):
            element = elements[element_uuid]
            if element.get("type") != "mesh":
                continue
            ox, oy, oz = (float(v) for v in element.get("origin", (0, 0, 0)))
            for face in element["faces"].values():
                texture = int(face.get("texture", 0))
                assert texture in (0, 1), f"网格使用了第 {texture} 张贴图"
                points, uvs = [], []
                for vertex_key in face["vertices"]:
                    x, y, z = element["vertices"][vertex_key]
                    points.append([ox + float(x), oy + float(y), oz + float(z)])
                    u, v = face["uv"][vertex_key]
                    uvs.append((float(u), float(v)))
                four = len(points) == 4
                sink = 0.0
                if not four:
                    assert len(points) == 3, f"网格面顶点数 {len(points)}"
                    points.append(points[2])
                    uvs.append(uvs[2])
                    sink = MESH_THICKNESS
                    stats["tri"] += 1
                spread = max(
                    _len(_cross(_sub(points[j], points[i]), _sub(points[k], points[i])))
                    for i, j, k in ((0, 1, 2), (0, 2, 3), (1, 2, 3), (0, 1, 3)))
                if spread < DEGENERATE_CROSS:
                    stats["degenerate"] += 1
                    continue
                cube, approx, fit, dev = bake_quad(points, uvs, texture, sink, quad=four)
                if cube is None:
                    stats["degenerate"] += 1
                    continue
                stats["mesh_cubes"] += 1
                stats["tex1"] += 1 if texture else 0
                stats["fit"] = max(stats["fit"], fit)
                stats["uv_dev"] = max(stats["uv_dev"], dev)
                if four:
                    stats["approx"] = max(stats["approx"], approx)
                cubes.append(cube)

        if cubes:
            bone["cubes"] = cubes
        bones.append(bone)

    xmin, xmax, ymin, ymax, zmin, zmax = _model_bounds(model)
    geometry = {
        "format_version": "1.12.0",
        "minecraft:geometry": [{
            "description": {
                "identifier": "geometry.silver_bell",
                "texture_width": ATLAS_W,
                "texture_height": ATLAS_H,
                "visible_bounds_width": round(max(xmax - xmin, zmax - zmin) / 16.0 * 1.2, 3),
                "visible_bounds_height": round((ymax - ymin) / 16.0 * 1.1, 3),
                "visible_bounds_offset": [0, round((ymin + ymax) / 2.0 / 16.0, 3), 0],
            },
            "bones": bones,
        }],
    }
    return geometry, stats, (ymax - ymin) / 16.0


def build_atlas(model):
    res = int(model["resolution"]["width"])
    assert res * 4 == ATLAS_W and res * 2 == ATLAS_H
    atlas = Image.new("RGBA", (ATLAS_W, ATLAS_H), (0, 0, 0, 0))
    for index in range(2):
        image = Image.open(BytesIO(decode_texture(model, index))).convert("RGBA")
        assert image.size == (res, res), f"内嵌贴图 {index} 尺寸 {image.size}"
        atlas.paste(image.resize((res * 2, res * 2), Image.NEAREST),
                    (index * TEX_OFFSET, 0))
    buffer = BytesIO()
    atlas.save(buffer, format="PNG")
    return buffer.getvalue()


def validate(geometry, anims, stats):
    bones = geometry["minecraft:geometry"][0]["bones"]
    names = [b["name"] for b in bones]
    assert len(names) == len(set(names)), "骨骼名重复"
    name_set = set(names)
    cubes = 0
    for bone in bones:
        assert bone.get("parent") is None or bone["parent"] in name_set, \
            f"{bone['name']} 父骨骼缺失"
        for cube in bone.get("cubes", []):
            cubes += 1
            if "rotation" in cube:
                assert "pivot" in cube, f"{bone['name']} 旋转块缺 pivot"
            for face, data in cube["uv"].items():
                u, v = data["uv"]
                du, dv = data["uv_size"]
                xs = sorted((u, u + du))
                vs = sorted((v, v + dv))
                assert 0 <= xs[0] and xs[1] <= ATLAS_W, \
                    f"{bone['name']}/{face} u 越界: {data}"
                assert 0 <= vs[0] and vs[1] <= ATLAS_H, \
                    f"{bone['name']}/{face} v 越界: {data}"
                assert du != 0 and dv != 0, f"{bone['name']}/{face} 零尺寸 UV"
    for name, anim in anims.items():
        for bone in anim["bones"]:
            assert bone in name_set, f"{name} 引用未知骨骼 {bone}"
    assert 0.0 <= stats["approx"] < FIT_LIMIT, f"四边形平行四边形误差过大 {stats['approx']}"
    assert 0.0 <= stats["fit"] < FIT_LIMIT, f"角点拟合残差过大 {stats['fit']}"
    assert 0.0 <= stats["uv_dev"] < MAX_UV_DEV, f"顶点贴图偏移过大 {stats['uv_dev']:.1f}px"
    return cubes


def build_manifest(anims, height_scale):
    return {
        "spec": 2,
        "metadata": {
            "name": "银铃",
            "tips": "《末日铃兰》的蓝鲸小裁缝 —— Yes Steve Model 移植版\n"
                    "网格面已烘焙为方块，不写入模组本体。",
        },
        "properties": {
            "height_scale": height_scale,
            "width_scale": height_scale,
            "preview_animation": "idle",
            "disable_preview_rotation": False,
            "gui_no_lighting": False,
            "default_texture": "银铃",
            "render_layers_first": False,
            "free": True,
            "extra_animation": {name: ANIM_DISPLAY[name] for name in anims},
        },
        "files": {
            "player": {
                "model": {"main": "models/main.json"},
                "animation": {
                    "main": "animations/main.animation.json",
                    "extra": "animations/extra.animation.json",
                },
                "texture": ["textures/银铃.png"],
            },
        },
    }


def build_zip(files):
    buffer = BytesIO()
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, data in files:
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, data)
    return buffer.getvalue()


def main():
    check = "--check" in sys.argv
    model = json.loads(ART.read_text(encoding="utf-8"))
    assert len(model["textures"]) == 2, "预期两张内嵌贴图"

    built = build_animations(model)["animations"]
    missing = [clip for clip in STATE_MAP.values() if clip not in built]
    assert not missing, f"状态映射引用了不存在的剪辑：{missing}"
    main_anims = {"format_version": "1.8.0",
                  "animations": {state: built[clip] for state, clip in STATE_MAP.items()}}
    extra_anims = {"format_version": "1.8.0", "animations": built}

    geometry, stats, height_blocks = build_geometry(model)
    cubes = validate(geometry, built, stats)
    assert cubes == stats["cubes"] + stats["mesh_cubes"], "方块统计不一致"

    height_scale = round(TARGET_HEIGHT / height_blocks, 2)
    manifest = build_manifest(built, height_scale)
    texture = build_atlas(model)

    files = [
        ("ysm.json", json.dumps(manifest, ensure_ascii=False, indent=2) + "\n"),
        ("models/main.json", json.dumps(geometry, ensure_ascii=False, separators=(",", ":"))),
        ("animations/main.animation.json",
         json.dumps(main_anims, ensure_ascii=False, separators=(",", ":"))),
        ("animations/extra.animation.json",
         json.dumps(extra_anims, ensure_ascii=False, separators=(",", ":"))),
        ("textures/银铃.png", texture),
    ]
    archive = build_zip(files)

    print(f"骨骼 {len(geometry['minecraft:geometry'][0]['bones'])}；"
          f"方块 {stats['cubes']} 个普通 + {stats['mesh_cubes']} 个网格烘焙"
          f"（{stats['tri']} 个三角面补成半片平行四边形烘焙"
          f"{'，跳过 %d 个退化面' % stats['degenerate'] if stats['degenerate'] else ''}）；"
          f"tex1 面 {stats['tex1']}；顶点 UV 偏移 ≤{stats['uv_dev']:.1f}px / "
          f"平行四边形误差 {stats['approx']:.4f} 单位 / 角点残差 {stats['fit']:.4f} 单位")
    print(f"模型高 {height_blocks:.3f} 格 → height_scale {height_scale}；"
          f"图集 {ATLAS_W}x{ATLAS_H}；动画 {len(built)} 段（状态映射 {len(STATE_MAP)} 条）")

    outputs = ((MANIFEST_OUT, files[0][1]), (MODEL_OUT, files[1][1]),
               (ANIM_MAIN_OUT, files[2][1]), (ANIM_EXTRA_OUT, files[3][1]),
               (TEXTURE_OUT, files[4][1]), (ZIP_PATH, archive))
    if check:
        failures = []
        for path, expected in outputs:
            if not path.is_file():
                failures.append(f"{path.relative_to(ROOT)} 缺失")
                continue
            if isinstance(expected, str):
                # write_text 在 Windows 会把 \n 写成 \r\n，按文本读回来再比
                if path.read_text(encoding="utf-8") != expected:
                    failures.append(f"{path.relative_to(ROOT)} 与 bbmodel 不一致")
            elif path.read_bytes() != expected:
                failures.append(f"{path.relative_to(ROOT)} 与 bbmodel 不一致")
        if failures:
            print("--check 失败：" + "；".join(failures))
            return 1
        print("--check 通过（未写入）")
        return 0

    for path, expected in outputs:
        write_or_backup(path, expected, binary=isinstance(expected, bytes))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
