#!/usr/bin/env python3
"""railgun 探针：从三个正交机位各拍一张 orbit_gun.fsh，定位「黑盒子」是哪个部件。

用法：python tools/railgun_probe.py
输出：build/shader-preview/probe_{muzzle,side,top}.png
"""
import math
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SHADERS = ROOT / "src" / "main" / "resources" / "assets" / "apocalypse_zombies" / "shaders"
OUT = ROOT / "build" / "shader-preview"
sys.path.insert(0, str(ROOT / "tools"))

import moderngl  # noqa: E402

WIDTH, HEIGHT = 960, 540


def load(path):
    return Path(path).read_text(encoding="utf-8")


def basis(pos, target):
    fwd = [target[i] - pos[i] for i in range(3)]
    n = math.sqrt(sum(c * c for c in fwd))
    fwd = [c / n for c in fwd]
    right = [-fwd[2], 0.0, fwd[0]]
    n = math.sqrt(sum(c * c for c in right)) or 1.0
    right = [c / n for c in right]
    up = [
        right[1] * fwd[2] - right[2] * fwd[1],
        right[2] * fwd[0] - right[0] * fwd[2],
        right[0] * fwd[1] - right[1] * fwd[0],
    ]
    return fwd, right, up


def main():
    ctx = moderngl.create_standalone_context()
    vsrc = load(SHADERS / "core" / "orbit_gun.vsh")
    fsrc_path = SHADERS / "core" / "orbit_gun.fsh"
    if "--fsh" in sys.argv:
        fsrc_path = Path(sys.argv[sys.argv.index("--fsh") + 1])
    fsrc = load(fsrc_path)
    vsrc = vsrc.replace("in vec3 Position;", "in vec2 in_position;")
    vsrc = vsrc.replace("vUV = Position.xy;", "vUV = in_position;")
    vsrc = vsrc.replace("gl_Position = vec4(Position.xy, 0.9999, 1.0);",
                        "gl_Position = vec4(in_position, 0.9999, 1.0);")
    # —— 二分开关：禁用某个部件组，看墙何时消失
    # D = 原始材质色调试：绕过光照/tonemap，直接输出材质编号颜色（mat 0 = 品红）
    if "D" in sys.argv:
        fsrc = fsrc.replace(
            "    fragColor = vec4(col * Alpha, alpha);",
            "    vec3 dbg = (hit.x > 0.0) ? ((hit.y > 0.5)\n"
            "        ? vec3(fract(hit.y * 0.37), fract(hit.y * 0.61), fract(hit.y * 0.83))\n"
            "        : vec3(1.0, 0.0, 1.0)) : vec3(0.0);\n"
            "    fragColor = vec4(dbg, 1.0);")
    cuts = {
        # X = 全部几何改超远（墙还在 ⇒ 不是 gunMap 几何画的）
        "X": [("if (bound > 0.30) return vec2(bound, 0.0);",
               "if (true) return vec2(1e5, 0.0);\n    if (bound > 0.30) return vec2(bound, 0.0);")],
        # L = 关掉全部「炮自己的光」
        "L": [("vec3 light = gunChargePoint(rd, tHit) + gunInflow(rd, tHit)\n               + gunFlash(rd, tHit) + gunBeam(rd, tHit);",
               "vec3 light = vec3(0.0);")],
    }
    for flag in sys.argv[1:]:
        if flag in cuts:
            for old, new in cuts[flag]:
                if old not in fsrc:
                    raise RuntimeError(f"裁剪目标没找到: {flag} :: {old[:60]}")
                fsrc = fsrc.replace(old, new)
    prog = ctx.program(vertex_shader=vsrc, fragment_shader=fsrc)

    probes = [
        ("probe_side18", (-18.0, 0.0, -5.75), (0.0, 0.0, -5.75), 0.22),
        ("probe_top", (0.0, 14.0, -5.75), (0.0, 0.0, -5.75), 0.22),
        ("probe_muzzle", (-9.0, 0.0, -9.0), (0.0, 0.0, -19.0), 0.30),
    ]
    for name, pos, target, tan_half in probes:
        fwd, right, up = basis(pos, target)
        uniforms = {
            "CamPos": tuple(pos),
            "CamForward": tuple(fwd),
            "CamRight": tuple(right),
            "CamUp": tuple(up),
            "TanHalf": tan_half,
            "Aspect": WIDTH / HEIGHT,
            "PixelSize": 2.0 * tan_half / HEIGHT,
            "Charge": 0.92,
            "Fired": -1.0,
            "GameTime": 7.5,
            "Alpha": 1.0,
        }
        for key, value in uniforms.items():
            loc = prog.get(key, None)
            if loc is None:
                raise RuntimeError(f"uniform 缺失: {key}")
            if isinstance(value, tuple):
                loc.value = value
            else:
                loc.value = value
        fbo = ctx.simple_framebuffer((WIDTH, HEIGHT))
        fbo.use()
        fbo.clear(0.0, 0.0, 0.0, 1.0)
        ctx.disable(ctx.DEPTH_TEST | ctx.CULL_FACE)
        ctx.enable(ctx.BLEND)
        ctx.blend_func = ctx.SRC_ALPHA, ctx.ONE_MINUS_SRC_ALPHA
        vao = ctx.vertex_array(prog, [(ctx.buffer(b"".join(
            __import__("struct").pack("<2f", x, y) for x, y in
            ((-1, -1), (1, -1), (1, 1), (-1, -1), (1, 1), (-1, 1))
        )), "2f", "in_position")])
        vao.render(moderngl.TRIANGLES)
        data = fbo.read(components=4)
        OUT.mkdir(parents=True, exist_ok=True)
        from PIL import Image
        img = Image.frombytes("RGBA", (WIDTH, HEIGHT), data, "raw", "RGBA", 0, -1).convert("RGB")
        path = OUT / f"{name}.png"
        img.save(path)
        print(f"-> {path}")


if __name__ == "__main__":
    main()
