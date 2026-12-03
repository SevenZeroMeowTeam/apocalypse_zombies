#!/usr/bin/env python3
"""railgun 二分驱动：对 orbit_gun.fsh 逐个禁用 M_DARK 部件，量 probe_side18 的墙高。"""
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "src/main/resources/assets/apocalypse_zombies/shaders/core/orbit_gun.fsh"
TMP = ROOT / "build/shader-preview"

CUTS = {
    "base": [],
    "G_桁架": [("    res = gunOpU(res, gunTruss(p, lite));", "    // truss cut")],
    "P_电容": [("float cap = gunSdCylZ(vec3(abs(p.x) - 1.30, p.y, p.z - z), 0.20, 0.60);",
              "float cap = 1e5;"),
             ("float capTip = gunSdCylZ(vec3(abs(p.x) - 1.30, p.y, p.z - z - 0.62), 0.14, 0.03);",
              "float capTip = 1e5;")],
    "W_反应堆笼": [("float cage = gunSdSeg(s6, vec3(0.85, 0.0, 5.20), vec3(1.20, 0.0, 5.20), 0.06);",
                "float cage = 1e5;")],
    "N_推进钟": [("bell = min(gunSdConeZ(b4, 0.45, 0.34, 0.18),\n                   -gunSdConeZ(b4, 0.45, 0.30, 0.10));",
               "bell = 1e5;")],
    "D调试色": [],
}


def measure(path):
    subprocess.run([sys.executable, str(ROOT / "tools/railgun_probe.py"),
                    "--fsh", str(path)], check=True, capture_output=True)
    from PIL import Image
    img = Image.open(TMP / "probe_side18.png").convert("RGB")
    w, h = img.size
    px = img.load()
    rows = [y for y in range(h) if any(px[x, y] != (0, 0, 0) for x in range(0, w, 8))]
    if not rows:
        return 0, None
    return rows[-1] - rows[0], px[w // 2, (rows[0] + rows[-1]) // 2]


def main():
    src = SRC.read_text(encoding="utf-8")
    for name, pairs in CUTS.items():
        txt = src
        bad = False
        for old, new in pairs:
            if old not in txt:
                print(f"{name}: 裁剪目标缺失!")
                bad = True
                break
            txt = txt.replace(old, new)
        if bad:
            continue
        if name == "D调试色":
            txt = txt.replace(
                "    fragColor = vec4(col * Alpha, alpha);",
                "    vec3 dbg = (hit.x > 0.0) ? ((hit.y > 0.5)\n"
                "        ? vec3(fract(hit.y * 0.37), fract(hit.y * 0.61), fract(hit.y * 0.83))\n"
                "        : vec3(1.0, 0.0, 1.0)) : vec3(0.0);\n"
                "    fragColor = vec4(dbg, 1.0);")
        path = TMP / f"_bisect_{name}.fsh"
        path.write_text(txt, encoding="utf-8")
        try:
            height, mid = measure(path)
            print(f"{name}: 墙高 {height}px  中点色 {mid}")
        except subprocess.CalledProcessError as e:
            print(f"{name}: 渲染失败 {e.stderr.decode(errors='replace')[-300:]}")


if __name__ == "__main__":
    main()
