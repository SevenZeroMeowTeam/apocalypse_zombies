# -*- coding: utf-8 -*-
"""枪械盒式模型生成器（纯 Python，不进 Blockbench）。

给 Kar98k / UMP45 用的最小工具链：一段方块清单 → Bedrock geometry 1.12 + 逐面 UV
图集 + 动画 JSON；另外带一个正交预览，方便在没有游戏的情况下看轮廓。

坐标约定与现有枪一致（见 mosin_nagant.geo.json）：
    +y 向上，-z 指向枪口，+x 是射手右手侧；1 单位 = 1/16 格。
贴图按“世界尺寸 × 密度”给每个面开矩形，货架装箱进 512²，再按材质逐像素上色；
颜色是确定性噪声，重跑字节一致。
"""
from __future__ import annotations

import base64
import json
import math
import zlib
from pathlib import Path

from PIL import Image, ImageDraw

FACES = ("north", "east", "south", "west", "up", "down")
SHADE = {"north": 0.94, "south": 1.04, "east": 0.98, "west": 0.86, "up": 1.10, "down": 0.72}


def fnum(v):
    v = round(float(v), 4)
    return 0.0 if v == 0 else v


def v3(v):
    return [fnum(v[0]), fnum(v[1]), fnum(v[2])]


class Gun:
    def __init__(self, name, identifier, size=512, density=12, materials=None):
        self.name = name
        self.identifier = identifier
        self.size = size
        self.density = density
        self.materials = dict(materials or {})
        self.bones = []          # (name, parent, pivot)
        self.bone_names = set()
        self.cubes = []          # dict
        self.atlas = None        # list of face rects

    # ---------------------------------------------------------------- bones / boxes

    def bone(self, name, parent, pivot):
        assert name not in self.bone_names, "重复骨骼 " + name
        self.bone_names.add(name)
        self.bones.append((name, parent, [fnum(p) for p in pivot]))
        return name

    def box(self, bone, name, a, b, mat, faces=None, rot=None, pivot=None):
        assert bone in self.bone_names, "未登记骨骼 " + bone
        lo = [min(a[i], b[i]) for i in range(3)]
        hi = [max(a[i], b[i]) for i in range(3)]
        rec = {
            "bone": bone,
            "name": name,
            "from": [fnum(v) for v in lo],
            "to": [fnum(v) for v in hi],
            "mat": mat,
            "faces": faces or {},
            "rotation": [fnum(v) for v in (rot or (0, 0, 0))],
            "pivot": [fnum(v) for v in (pivot if pivot is not None else
                                        [(lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2])],
        }
        assert all(rec["to"][i] > rec["from"][i] for i in range(3)), name + " 尺寸为 0"
        self.cubes.append(rec)
        return rec

    def ring(self, bone, name, z0, z1, cy, radius, thickness, mat, n=8, faces=None, skip=()):
        """沿 Z 的 n 边形环：相当于一段多面枪管。thickness>=radius 时是实心柱。"""
        t = min(thickness, radius)
        w = 2 * radius * math.sin(math.pi / n) * 1.10
        made = []
        for i in range(n):
            deg = (i + 0.5) * (360.0 / n)
            if any(abs(((deg - s) % 360 + 540) % 360 - 180) < 2 for s in skip):
                continue
            rad = math.radians(deg)
            cx = math.cos(rad) * (radius - t / 2)
            cyy = cy + math.sin(rad) * (radius - t / 2)
            a = [cx - t / 2, cyy - w / 2, z0]
            b = [cx + t / 2, cyy + w / 2, z1]
            made.append(self.box(bone, "%s_%d" % (name, i), a, b, mat,
                                 faces=faces, rot=(0, 0, deg)))
        return made

    # ---------------------------------------------------------------- texture / UV

    def _face_size(self, cube, face):
        d = [cube["to"][i] - cube["from"][i] for i in range(3)]
        if face in ("north", "south"):
            return d[0], d[1]
        if face in ("east", "west"):
            return d[2], d[1]
        return d[0], d[2]

    def pack(self):
        ucap = 128
        items = []
        for ci, cube in enumerate(self.cubes):
            for face in FACES:
                w, h = self._face_size(cube, face)
                pw = min(ucap, max(1, int(round(w * self.density))))
                ph = min(ucap, max(1, int(round(h * self.density))))
                mat = cube["faces"].get(face, cube["mat"])
                items.append({"ci": ci, "face": face, "w": pw, "h": ph, "mat": mat})
        items.sort(key=lambda it: (-it["h"], -it["w"]))
        pad = 1
        x = y = pad
        shelf = 0
        for it in items:
            if x + it["w"] + pad > self.size:
                y += shelf + pad
                shelf = 0
                x = pad
            it["u0"], it["v0"] = x, y
            it["u1"], it["v1"] = x + it["w"], y + it["h"]
            x += it["w"] + pad
            shelf = max(shelf, it["h"])
            if it["v1"] + pad > self.size:
                raise SystemExit("图集放不下：%s（密度 %d）" % (self.name, self.density))
        self.atlas = items
        return items

    def paint(self):
        img = Image.new("RGBA", (self.size, self.size), (0, 0, 0, 0))
        px = img.load()

        def h2(x, y, salt):
            n = (x * 374761393 + y * 668265263 + salt * 1442695040) & 0xFFFFFFFF
            n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
            return ((n ^ (n >> 16)) & 0xFFFFFFFF) / 4294967295.0

        for it in self.atlas:
            base = self.materials.get(it["mat"])
            if base is None:
                raise SystemExit("未定义材质 " + it["mat"])
            k = SHADE[it["face"]]
            wood = it["mat"].startswith("WOOD")
            metal = not wood and not it["mat"].startswith(("BRS", "CPR"))
            u0, v0, u1, v1 = it["u0"], it["v0"], it["u1"], it["v1"]
            for yy in range(v0, v1):
                for xx in range(u0, u1):
                    m = 1.0
                    if wood:
                        if (xx + yy * 5) % 13 == 0:
                            m *= 0.88
                        if h2(xx, yy, 7) < 0.10:
                            m *= 0.80
                        if (yy * 3 + xx) % 31 == 0:
                            m *= 0.86
                    elif metal:
                        m *= 0.95 + h2(xx, yy, 3) * 0.10
                        if (xx + yy) % 17 == 0:
                            m *= 0.94
                    else:
                        m *= 0.97 + h2(xx, yy, 5) * 0.06
                    m *= k
                    w, hh = u1 - u0, v1 - v0
                    if w > 3 and hh > 3 and (xx in (u0, u1 - 1) or yy in (v0, v1 - 1)):
                        m *= 0.90
                    p = (max(0, min(255, int(base[0] * m))),
                         max(0, min(255, int(base[1] * m))),
                         max(0, min(255, int(base[2] * m))), 255)
                    px[xx, yy] = p
        self.image = img
        return img

    # ---------------------------------------------------------------- outputs

    def geo(self):
        by_ci = {}
        for it in self.atlas:  # type: dict
            by_ci.setdefault(it["ci"], {})[it["face"]] = it
        bones = {}
        order = []
        for name, parent, pivot in self.bones:
            b = {"name": name, "pivot": pivot}
            if parent is not None:
                b["parent"] = parent
            bones[name] = b
            order.append(name)
        for ci, cube in enumerate(self.cubes):
            it_faces = by_ci[ci]
            faces = {}
            for face in FACES:
                it = it_faces[face]
                faces[face] = {"uv": [it["u0"], it["v0"]],
                               "uv_size": [it["u1"] - it["u0"], it["v1"] - it["v0"]]}
            out = {
                "origin": cube["from"],
                "size": [fnum(cube["to"][i] - cube["from"][i]) for i in range(3)],
                "uv": faces,
            }
            if any(abs(v) > 1e-6 for v in cube["rotation"]):
                out["rotation"] = cube["rotation"]
                out["pivot"] = cube["pivot"]
            bones[cube["bone"]].setdefault("cubes", []).append(out)
        return {
            "format_version": "1.12.0",
            "minecraft:geometry": [{
                "description": {
                    "identifier": self.identifier,
                    "texture_width": self.size,
                    "texture_height": self.size,
                    "visible_bounds_width": 2.6,
                    "visible_bounds_height": 1.8,
                    "visible_bounds_offset": [0, 0.2, 0],
                },
                "bones": [bones[n] for n in order],
            }],
        }

    def save(self, out_dir, art_dir=None, texture_dir=None):
        out_dir = Path(out_dir)
        out_dir.mkdir(parents=True, exist_ok=True)
        art_dir = Path(art_dir or out_dir)
        art_dir.mkdir(parents=True, exist_ok=True)
        texture_dir = Path(texture_dir or out_dir)
        texture_dir.mkdir(parents=True, exist_ok=True)
        self.pack()
        self.paint()
        geo = self.geo()
        (out_dir / (self.name + ".geo.json")).write_text(
            json.dumps(geo, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
        png = texture_dir / (self.name + ".png")
        self.image.save(png)
        (art_dir / (self.name + ".geo.json")).write_text(
            json.dumps(geo, ensure_ascii=False, indent=1), encoding="utf-8")
        (art_dir / (self.name + ".png")).write_bytes(png.read_bytes())
        return geo

    def save_animation(self, anims, out_dir, art_dir=None):
        out_dir = Path(out_dir)
        out_dir.mkdir(parents=True, exist_ok=True)
        art_dir = Path(art_dir or out_dir)
        art_dir.mkdir(parents=True, exist_ok=True)
        text = json.dumps(anims, ensure_ascii=False, separators=(",", ":"))
        (out_dir / (self.name + ".animation.json")).write_text(text, encoding="utf-8")
        (art_dir / (self.name + ".animation.json")).write_text(
            json.dumps(anims, ensure_ascii=False, indent=1), encoding="utf-8")

    # ---------------------------------------------------------------- checks

    def validate(self, anims):
        for name, parent, pivot in self.bones:
            if parent:
                assert parent in self.bone_names, name + " 父骨骼缺失"
        for cube in self.cubes:
            assert cube["bone"] in self.bone_names
            for face in FACES:
                it = next(x for x in self.atlas if x["ci"] == self.cubes.index(cube)
                          and x["face"] == face)
                assert 0 <= it["u0"] <= it["u1"] <= self.size
                assert 0 <= it["v0"] <= it["v1"] <= self.size
        names = {b[0] for b in self.bones}
        for clip, an in anims["animations"].items():
            assert an["animation_length"] > 0, clip
            for bone in an["bones"]:
                assert bone in names, clip + " 引用未知骨骼 " + bone
        return len(self.cubes)

    # ---------------------------------------------------------------- preview

    def preview(self, path, focus_bone=None):
        """正交侧视 / 俯视拼图，只为在仓库里看轮廓（不进游戏）。"""
        import sys
        cubes = [c for c in self.cubes if focus_bone is None or c["bone"] == focus_bone]
        if not cubes:
            return
        xs = [v for c in cubes for v in (c["from"][0], c["to"][0])]
        zs = [v for c in cubes for v in (c["from"][2], c["to"][2])]
        ys = [v for c in cubes for v in (c["from"][1], c["to"][1])]
        scale = 18
        pad = 20
        w = int((max(zs) - min(zs)) * scale) + pad * 2
        h = int((max(ys) - min(ys)) * scale) + pad * 2
        th = int((max(xs) - min(xs)) * scale) + pad * 2
        img = Image.new("RGBA", (w, h + th + pad * 2), (30, 32, 36, 255))
        dr = ImageDraw.Draw(img)

        def side(oy):
            for c in sorted(cubes, key=lambda c: -c["from"][0]):
                x0 = pad + (c["from"][2] - min(zs)) * scale
                x1 = pad + (c["to"][2] - min(zs)) * scale
                y0 = oy + (max(ys) - c["to"][1]) * scale
                y1 = oy + (max(ys) - c["from"][1]) * scale
                mat = self.materials.get(c["mat"], (200, 200, 200))
                k = 0.75 if c["from"][0] < 0 else 1.0
                dr.rectangle([x0, y0, max(x0 + 1, x1), max(y0 + 1, y1)],
                             fill=tuple(int(v * k) for v in mat) + (255,))

        def top(oy):
            for c in sorted(cubes, key=lambda c: -c["from"][1]):
                x0 = pad + (c["from"][2] - min(zs)) * scale
                x1 = pad + (c["to"][2] - min(zs)) * scale
                y0 = oy + (max(xs) - c["to"][0]) * scale
                y1 = oy + (max(xs) - c["from"][0]) * scale
                mat = self.materials.get(c["mat"], (200, 200, 200))
                dr.rectangle([x0, y0, max(x0 + 1, x1), max(y0 + 1, y1)],
                             fill=tuple(mat) + (255,))

        side(pad)
        top(h + pad * 2)
        dr.text((pad, 4), "side (-z -> right)   |   top", fill=(230, 230, 230, 255))
        img.save(path)


# -------------------------------------------------------------------- animation helpers

def kf(**channels):
    """keyframes: kf(rot=[(0,[0,0,0]),(1,[1,2,3])], pos=[...], scale=[...])"""
    out = {}
    for ch, keys in channels.items():
        name = {"rot": "rotation", "pos": "position", "scale": "scale"}[ch]
        out[name] = {("%.4f" % t).rstrip("0").rstrip("."): {"vector": v3(v)} for t, v in keys}
    return out


def clip(length, loop, bones):
    return {"animation_length": fnum(length), "bones": bones, **({"loop": True} if loop else {})}


def anims(*clips):
    return {"format_version": "1.8.0",
            "animations": {name: body for name, body in clips}}


def hide(bone, channel="scale"):
    return {bone: {channel: {"0.0": {"vector": [0, 0, 0]}}}}
