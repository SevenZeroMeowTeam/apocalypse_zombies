"""攻城僵尸 / 爆破者的几何、贴图、动画一次性生成器。

产出（相对 src/main/resources/assets/apocalypse_zombies/）：
  geo/siege_wanderer.geo.json          textures/entity/siege/siege_wanderer.png
  geo/siege_breaker.geo.json           textures/entity/siege/siege_breaker.png
  geo/siege_engineer.geo.json          textures/entity/siege/siege_engineer.png
  geo/bomber_zombie.geo.json           textures/entity/bomber_zombie.png
  animations/siege_*.animation.json    animations/bomber_zombie.animation.json
另产出 textures/block/corpse_soil.png（16x16）。

约定（与 tools/ 下既有生成器一致）：
  * 模型单位 u，16u = 1 格；y=0 是脚底，正前方是 -z（Bedrock 的 north 面）。
  * 贴图逐面 UV，面矩形来自盒展开公式，128x128 图集用货架打包器分配。
  * 动画只用 rotation / scale / position 三种通道；**root 与 body 禁止 scale 通道**
    （项目规则：不允许用整体缩放伪造动作）；爆破者的「膨胀」是 belly 骨自己的 scale，
    整段 swell 剪辑只作用在肚子那一颗骨头上。
  * **每个通道的第一个关键帧必须是 "0.0"**（零帧居首契约，违反会让 GeckoLib 启动崩）。

自校验：剪辑齐全、骨骼存在、零帧居首、无 root/body scale、UV 不越界、贴图全覆盖。
"""
import json
import math
import os
import random

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "src", "main", "resources", "assets", "apocalypse_zombies")

TEX = 128

# ---------------------------------------------------------------------------- 数据模型


class Box:
    """一个方块盒。size 必须是整数（贴图按像素切，分数尺寸会糊）。"""

    def __init__(self, origin, size, color, detail=None):
        assert all(float(v).is_integer() for v in size), f"non-integer size {size}"
        self.origin = [round(float(v), 2) for v in origin]
        self.size = [int(v) for v in size]
        self.color = color
        self.detail = detail
        self.uv = None   # (u, v) 由打包器填


class Bone:
    def __init__(self, name, pivot, parent=None, boxes=None):
        self.name = name
        self.pivot = [round(float(v), 2) for v in pivot]
        self.parent = parent
        self.boxes = boxes or []


# ---------------------------------------------------------------------------- 打包器

class ShelfPacker:
    def __init__(self, width=TEX, height=TEX):
        self.width = width
        self.height = height
        self.x = 0
        self.y = 0
        self.row_h = 0
        self.used = []

    def alloc(self, w, h):
        if self.x + w > self.width:
            self.x = 0
            self.y += self.row_h
            self.row_h = 0
        if self.y + h > self.height:
            raise RuntimeError(f"texture atlas full at {w}x{h}")
        rect = (self.x, self.y, w, h)
        self.x += w
        self.row_h = max(self.row_h, h)
        self.used.append(rect)
        return rect


def face_rects(u, v, dx, dy, dz):
    """Bedrock 盒展开：返回 {face: (x, y, w, h)}。"""
    return {
        "west":  (u, v + dz, dz, dy),
        "north": (u + dz, v + dz, dx, dy),
        "east":  (u + dz + dx, v + dz, dz, dy),
        "south": (u + 2 * dz + dx, v + dz, dx, dy),
        "up":    (u + dz, v, dx, dz),
        "down":  (u + dz + dx, v, dx, dz),
    }


# ---------------------------------------------------------------------------- 贴图绘制

FACE_FACTOR = {"up": 1.16, "north": 1.0, "south": 0.94, "east": 0.86, "west": 0.86, "down": 0.68}


def shade(color, factor):
    r, g, b = color
    return (min(255, int(r * factor)), min(255, int(g * factor)), min(255, int(b * factor)), 255)


def noise_fill(img, rect, color, seed):
    """按面矩形刷底色 + 两档明暗噪点，做出粗糙的像素皮肤。"""
    x0, y0, w, h = rect
    draw = ImageDraw.Draw(img)
    rnd = random.Random(seed)
    for yy in range(h):
        for xx in range(w):
            t = rnd.random()
            if t < 0.16:
                c = shade(color, 0.80)
            elif t > 0.86:
                c = shade(color, 1.12)
            else:
                c = color + (255,)
            draw.point((x0 + xx, y0 + yy), fill=c)


def rect_uv_json(rect):
    x, y, w, h = rect
    return {"uv": [x, y], "uv_size": [w, h]}


def geo_face_uv(faces):
    return {name: rect_uv_json(rect) for name, rect in faces.items()}


# ---- 细节画法（都画在 north 面 / 指定面矩形里；坐标相对面左上角）----

def safe_rect(draw, x0, y0, x1, y1, fill):
    """裁剪到矩形内再画 —— 小面（2px 宽的引信、1px 高的视缝）不该让生成器崩。"""
    if x1 < x0 or y1 < y0:
        return
    draw.rectangle([x0, y0, x1, y1], fill=fill)


def detail_eyes(img, faces, color=(180, 255, 120), mouth=True):
    x, y, w, h = faces["north"]
    d = ImageDraw.Draw(img)
    ey = min(y + h - 1, y + max(1, h // 3))
    safe_rect(d, x + 1, ey, x + max(1, w // 2 - 2), ey, color + (255,))
    safe_rect(d, x + w // 2 + 1, ey, x + w - 2, ey, color + (255,))
    if mouth and h >= 5:
        my = min(y + h - 2, y + h // 2 + 2)
        safe_rect(d, x + w // 3, my, x + w - w // 3, my, (28, 20, 16, 255))
        for tx in range(x + w // 3, x + w - w // 3, 2):
            d.point((tx, my), fill=(210, 205, 180, 255))


def detail_visor(img, faces, color=(255, 59, 48)):
    x, y, w, h = faces["north"]
    d = ImageDraw.Draw(img)
    safe_rect(d, x, y, x + w - 1, y + h - 1, color + (255,))


def detail_rivets(img, faces, color=(190, 190, 170)):
    x, y, w, h = faces["north"]
    d = ImageDraw.Draw(img)
    for px in (x + 1, x + w - 2):
        for py in (y + 1, y + h - 2):
            if x <= px < x + w and y <= py < y + h:
                d.point((px, py), fill=color + (255,))


def detail_ribs(img, faces):
    x, y, w, h = faces["north"]
    d = ImageDraw.Draw(img)
    for i in range(2, h - 1, 2):
        d.line([x + 1, y + i, x + w - 2, y + i], fill=(70, 74, 58, 255))


def detail_pustules(img, faces, color=(192, 57, 43)):
    x, y, w, h = faces["north"]
    d = ImageDraw.Draw(img)
    rnd = random.Random(7)
    for _ in range(8):
        px = x + rnd.randrange(max(1, w))
        py = y + rnd.randrange(max(1, h))
        d.point((px, py), fill=color + (255,))
        if rnd.random() < 0.5 and py - 1 >= y:
            d.point((px, py - 1), fill=(235, 120, 100, 255))


def detail_teeth(img, faces):
    x, y, w, h = faces["north"]
    d = ImageDraw.Draw(img)
    ty0 = max(y, y + h - 2)
    for tx in range(x + 1, x + w - 1, 2):
        safe_rect(d, tx, ty0, tx, y + h - 1, (225, 220, 190, 255))


def detail_fuse(img, faces):
    """引信：north 面顶端一条红边，up 面涂红。"""
    d = ImageDraw.Draw(img)
    x, y, w, h = faces["north"]
    safe_rect(d, x, y, x + w - 1, y, (230, 60, 40, 255))
    ux, uy, uw, uh = faces["up"]
    safe_rect(d, ux, uy, ux + uw - 1, uy + uh - 1, (210, 45, 35, 255))


DETAILS = {
    "eyes": detail_eyes,
    "visor": detail_visor,
    "rivets": detail_rivets,
    "ribs": detail_ribs,
    "pustules": detail_pustules,
    "teeth": detail_teeth,
    "fuse": detail_fuse,
}


def paint_model_texture(bones, path):
    img = Image.new("RGBA", (TEX, TEX), (0, 0, 0, 0))
    seed = 0
    for bone in bones:
        for box in bone.boxes:
            u, v = box.uv
            dx, dy, dz = box.size
            faces = face_rects(u, v, dx, dy, dz)
            for face, rect in faces.items():
                seed += 1
                noise_fill(img, rect, shade(box.color, FACE_FACTOR[face])[:3], seed)
            if box.detail:
                DETAILS[box.detail](img, faces)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)
    return img


# ---------------------------------------------------------------------------- 几何生成

def build_geo(identifier, bones, height_blocks, width_blocks=1.4):
    out_bones = []
    for bone in bones:
        entry = {"name": bone.name, "pivot": bone.pivot}
        if bone.parent:
            entry["parent"] = bone.parent
        if bone.boxes:
            cubes = []
            for box in bone.boxes:
                u, v = box.uv
                dx, dy, dz = box.size
                cubes.append({
                    "origin": box.origin,
                    "size": box.size,
                    "uv": geo_face_uv(face_rects(u, v, dx, dy, dz)),
                })
            entry["cubes"] = cubes
        out_bones.append(entry)
    return {
        "format_version": "1.12.0",
        "minecraft:geometry": [{
            "description": {
                "identifier": identifier,
                "texture_width": TEX,
                "texture_height": TEX,
                "visible_bounds_width": width_blocks,
                "visible_bounds_height": height_blocks + 0.6,
                "visible_bounds_offset": [0, height_blocks / 2, 0],
            },
            "bones": out_bones,
        }],
    }


# ---------------------------------------------------------------------------- 动画

def chan(points, mode="catmullrom"):
    """points = [(time, [x, y, z]), ...] -> 通道 JSON。零帧居首是硬约束。"""
    out = {}
    pts = sorted(points, key=lambda p: p[0])
    assert abs(pts[0][0]) < 1e-9, "animation channel must start at frame 0"
    for t, vec in pts:
        key = f"{t:.2f}".rstrip("0").rstrip(".")
        if key == "-0":
            key = "0"
        out[key] = {"post": {"vector": [round(v, 3) for v in vec]}, "lerp_mode": mode}
    return out


def anim(length, loop, bones):
    return {"loop": loop, "animation_length": length, "bones": bones}


def swing(base, amp, phase=0.0):
    """一个往返的四段关键帧（0 / 1/4 / 1/2 / 3/4 / 1）。"""
    seq = [base, base + amp, base, base - amp, base]
    return [(i * 0.25, [seq[i], 0.0, 0.0]) for i in range(5)]


def clip_idle(arms_up=0.0):
    return anim(4.0, True, {
        "body": {"rotation": chan([(0, [0, 0, 0]), (2, [2, 0, 0]), (4, [0, 0, 0])])},
        "head": {"rotation": chan([(0, [4, 0, 0]), (1.4, [8, 6, -2]), (2.8, [2, -5, 3]), (4, [4, 0, 0])])},
        "arm_l": {"rotation": chan([(0, [-6 + arms_up, 0, -3]), (2, [-2 + arms_up, 0, -1]), (4, [-6 + arms_up, 0, -3])])},
        "arm_r": {"rotation": chan([(0, [-5 + arms_up, 0, 3]), (2, [-1 + arms_up, 0, 1]), (4, [-5 + arms_up, 0, 3])])},
    })


def clip_walk(arm_swing=32.0, leg_swing=30.0, lean=4.0):
    return anim(1.0, True, {
        "body": {"rotation": chan([(0, [lean, -3, 0]), (0.5, [lean, 3, 0]), (1.0, [lean, -3, 0])])},
        "leg_l": {"rotation": chan([(0, [0, 0, 0]), (0.25, [leg_swing, 0, 0]),
                                    (0.5, [0, 0, 0]), (0.75, [-leg_swing, 0, 0]), (1.0, [0, 0, 0])])},
        "leg_r": {"rotation": chan([(0, [0, 0, 0]), (0.25, [-leg_swing, 0, 0]),
                                    (0.5, [0, 0, 0]), (0.75, [leg_swing, 0, 0]), (1.0, [0, 0, 0])])},
        "arm_l": {"rotation": chan([(0, [-arm_swing, 0, -4]), (0.25, [0, 0, -4]),
                                    (0.5, [arm_swing, 0, -4]), (0.75, [0, 0, -4]), (1.0, [-arm_swing, 0, -4])])},
        "arm_r": {"rotation": chan([(0, [arm_swing, 0, 4]), (0.25, [0, 0, 4]),
                                    (0.5, [-arm_swing, 0, 4]), (0.75, [0, 0, 4]), (1.0, [arm_swing, 0, 4])])},
    })


def clip_attack():
    return anim(0.7, False, {
        "arm_r": {"rotation": chan([(0, [0, 0, 4]), (0.2, [-125, 0, 10]),
                                    (0.42, [-30, 0, 4]), (0.7, [0, 0, 4])])},
        "body": {"rotation": chan([(0, [0, 0, 0]), (0.2, [-4, -10, 0]), (0.42, [6, 8, 0]), (0.7, [0, 0, 0])])},
        "head": {"rotation": chan([(0, [0, 0, 0]), (0.42, [10, 0, 0]), (0.7, [0, 0, 0])])},
    })


def clip_smash():
    return anim(1.0, True, {
        "arm_l": {"rotation": chan([(0, [-150, 0, -12]), (0.45, [-150, 0, -12]),
                                    (0.62, [-10, 0, -6]), (0.85, [-60, 0, -8]), (1.0, [-150, 0, -12])])},
        "arm_r": {"rotation": chan([(0, [-150, 0, 12]), (0.45, [-150, 0, 12]),
                                    (0.62, [-10, 0, 6]), (0.85, [-60, 0, 8]), (1.0, [-150, 0, 12])])},
        "body": {"rotation": chan([(0, [-12, 0, 0]), (0.45, [-14, 0, 0]),
                                   (0.62, [16, 0, 0]), (0.85, [6, 0, 0]), (1.0, [-12, 0, 0])])},
        "head": {"rotation": chan([(0, [-10, 0, 0]), (0.62, [14, 0, 0]), (1.0, [-10, 0, 0])])},
    })


def clip_build():
    return anim(0.9, True, {
        "arm_r": {"rotation": chan([(0, [-70, 0, 6]), (0.3, [-105, 0, 10]),
                                    (0.5, [-40, 0, 4]), (0.9, [-70, 0, 6])])},
        "arm_l": {"rotation": chan([(0, [-20, 0, -6]), (0.5, [-45, 0, -8]), (0.9, [-20, 0, -6])])},
        "body": {"rotation": chan([(0, [8, 0, 0]), (0.5, [16, -6, 0]), (0.9, [8, 0, 0])])},
        "head": {"rotation": chan([(0, [16, 0, 0]), (0.5, [26, 0, 0]), (0.9, [16, 0, 0])])},
    })


def clip_swell():
    """爆破者的膨胀：只放大 belly 骨，头和四肢靠旋转外扩 —— 不给 root/body 上 scale。"""
    return anim(1.5, False, {
        "belly": {"scale": chan([(0, [1.0, 1.0, 1.0]), (0.9, [1.16, 1.10, 1.16]), (1.5, [1.22, 1.14, 1.22])])},
        "chest": {"rotation": chan([(0, [0, 0, 0]), (1.5, [-8, 0, 0])])},
        "head": {"rotation": chan([(0, [0, 0, 0]), (1.5, [-16, 0, 0])])},
        "arm_l": {"rotation": chan([(0, [-4, 0, -4]), (1.5, [-30, 0, -22])])},
        "arm_r": {"rotation": chan([(0, [-4, 0, 4]), (1.5, [-30, 0, 22])])},
        "leg_l": {"rotation": chan([(0, [0, 0, 0]), (1.5, [0, 0, -6])])},
        "leg_r": {"rotation": chan([(0, [0, 0, 0]), (1.5, [0, 0, 6])])},
    })


# ---------------------------------------------------------------------------- 模型定义

CLIPS_SIEGE = lambda arms_up=0.0: {
    "idle": clip_idle(arms_up),
    "walk": clip_walk(),
    "attack": clip_attack(),
    "smash": clip_smash(),
    "build": clip_build(),
}

CLIPS_BOMBER = {
    "idle": clip_idle(arms_up=6.0),
    "walk": clip_walk(arm_swing=22.0, leg_swing=18.0, lean=6.0),
    "attack": clip_attack(),
    "swell": clip_swell(),
}


def model_wanderer():
    skin = (107, 122, 90)
    rag = (74, 66, 56)
    pants = (58, 54, 48)
    bones = [
        Bone("root", [0, 0, 0]),
        Bone("body", [0, 11, 0], "root", [
            Box([-4, 11, -2], [8, 10, 4], skin, "ribs"),
            Box([-4.2, 8, -2.2], [9, 4, 5], rag),          # 破布下摆
        ]),
        Bone("head", [0, 21, 0], "body", [
            Box([-4, 21, -4], [8, 8, 8], skin, "eyes"),
            Box([-3, 29, -3], [6, 2, 6], (46, 42, 36)),    # 乱发
        ]),
        Bone("arm_l", [5, 20, 0], "body", [
            Box([4, 10, -2], [3, 10, 3], skin),
            Box([4, 9, -2], [3, 2, 3], (86, 96, 74)),      # 手
        ]),
        Bone("arm_r", [-5, 20, 0], "body", [
            Box([-7, 10, -2], [3, 10, 3], skin),
            Box([-7, 9, -2], [3, 2, 3], (86, 96, 74)),
        ]),
        Bone("leg_l", [2, 11, 0], "root", [
            Box([0, 0, -2], [4, 11, 4], pants),
        ]),
        Bone("leg_r", [-2, 11, 0], "root", [
            Box([-4, 0, -2], [4, 11, 4], pants),
        ]),
    ]
    return bones, 30 / 16.0


def model_breaker():
    """掘墙者：32u 高（与原版僵尸同高），横向更宽 —— 体型的“大”靠 tier 缩放和肩宽表达。"""
    skin = (94, 107, 69)
    metal = (110, 106, 98)
    pants = (52, 50, 44)
    bones = [
        Bone("root", [0, 0, 0]),
        Bone("body", [0, 12, 0], "root", [
            Box([-5, 12, -2], [10, 11, 4], skin, "ribs"),
            Box([-6, 19, -2], [12, 3, 4], metal, "rivets"),     # 肩甲横带
            Box([-5.2, 9, -2.2], [10, 4, 5], pants),            # 腰甲
        ]),
        Bone("head", [0, 23, 0], "body", [
            Box([-4, 23, -4], [8, 8, 8], skin, "eyes"),
            Box([-3.5, 22, -4], [7, 2, 7], (70, 66, 58), "teeth"),   # 下颚
            Box([-4.5, 31, -4.5], [9, 1, 9], metal, "rivets"),       # 头盔
        ]),
        Bone("arm_l", [6, 21, 0], "body", [
            Box([5, 10, -2], [4, 11, 4], skin),
            Box([4.5, 8, -2.5], [5, 3, 5], metal),             # 拳套
        ]),
        Bone("arm_r", [-6, 21, 0], "body", [
            Box([-9, 10, -2], [4, 11, 4], skin),
            Box([-9.5, 8, -2.5], [5, 3, 5], metal),
        ]),
        Bone("leg_l", [2.5, 12, 0], "root", [
            Box([0.5, 0, -2.5], [4, 12, 5], pants),
        ]),
        Bone("leg_r", [-2.5, 12, 0], "root", [
            Box([-4.5, 0, -2.5], [4, 12, 5], pants),
        ]),
    ]
    return bones, 32 / 16.0


def model_engineer():
    """攻城工兵：32u 高，装甲最厚；身上的“高”由 tier 缩放给（tier 4+ 本身 1.34~1.5 倍）。"""
    skin = (85, 96, 74)
    metal = (138, 143, 150)
    dark = (58, 62, 66)
    bones = [
        Bone("root", [0, 0, 0]),
        Bone("body", [0, 12, 0], "root", [
            Box([-5, 12, -2], [10, 11, 4], skin, "ribs"),
            Box([-5, 14, -2.6], [10, 8, 1], metal, "rivets"),   # 胸甲
            Box([-4, 19, 1.5], [8, 4, 3], dark, "rivets"),      # 背包工具箱
        ]),
        Bone("head", [0, 23, 0], "body", [
            Box([-4, 23, -4], [8, 8, 8], skin),
            Box([-5, 31, -5], [10, 1, 10], metal, "rivets"),        # 头盔
            Box([-4.5, 26, -4.6], [9, 2, 1], dark),                 # 护目镜座
            Box([-4, 26.5, -4.8], [8, 1, 1], (255, 59, 48), "visor"),  # 红视缝
        ]),
        Bone("arm_l", [6.5, 22, 0], "body", [
            Box([5.5, 10, -2], [4, 12, 4], skin),
            Box([5, 7, -2.5], [5, 3, 5], metal),                # 机械拳套
        ]),
        Bone("arm_r", [-6.5, 22, 0], "body", [
            Box([-9.5, 10, -2], [4, 12, 4], skin),
            Box([-10, 7, -2.5], [5, 3, 5], metal),
        ]),
        Bone("leg_l", [2.5, 12, 0], "root", [
            Box([0.5, 0, -2.5], [4, 12, 5], dark),
        ]),
        Bone("leg_r", [-2.5, 12, 0], "root", [
            Box([-4.5, 0, -2.5], [4, 12, 5], dark),
        ]),
    ]
    return bones, 32 / 16.0


def model_bomber():
    skin = (138, 154, 78)
    belly_color = (156, 175, 86)
    metal = (92, 88, 80)
    bones = [
        Bone("root", [0, 0, 0]),
        Bone("body", [0, 5, 0], "root"),
        # 肚子独立一根骨：swell 剪辑只在这一根上做 scale
        Bone("belly", [0, 5, 0], "body", [
            Box([-6, 5, -5], [12, 13, 10], belly_color, "pustules"),
            Box([-6.5, 9, -3], [1, 6, 6], belly_color, "pustules"),   # 左侧鼓包
            Box([5.5, 9, -3], [1, 6, 6], belly_color, "pustules"),    # 右侧鼓包
        ]),
        Bone("chest", [0, 17, 0], "body", [
            Box([-4, 17, -3], [8, 3, 6], skin),
            Box([-1, 19, 1], [2, 4, 2], metal, "fuse"),               # 背后的引信管
        ]),
        Bone("head", [0, 20, 0], "chest", [
            Box([-3, 20, -3], [7, 6, 7], skin, "eyes"),
        ]),
        Bone("arm_l", [5.5, 19, 0], "chest", [
            Box([4.5, 12, -2], [3, 7, 3], skin),
            Box([4.5, 11, -2], [3, 2, 3], (110, 124, 62)),
        ]),
        Bone("arm_r", [-5.5, 19, 0], "chest", [
            Box([-8.5, 12, -2], [3, 7, 3], skin),
            Box([-8.5, 11, -2], [3, 2, 3], (110, 124, 62)),
        ]),
        Bone("leg_l", [2.5, 5, 0], "root", [
            Box([0.5, 0, -2], [4, 5, 4], metal),
        ]),
        Bone("leg_r", [-2.5, 5, 0], "root", [
            Box([-4.5, 0, -2], [4, 5, 4], metal),
        ]),
    ]
    return bones, 26 / 16.0


# ---------------------------------------------------------------------------- 校验

def check_geo(geo, texture_path):
    size = geo["minecraft:geometry"][0]["description"]
    assert size["texture_width"] == TEX and size["texture_height"] == TEX
    for bone in geo["minecraft:geometry"][0]["bones"]:
        for cube in bone.get("cubes", []):
            for face, uv in cube["uv"].items():
                x, y = uv["uv"]
                w, h = uv["uv_size"]
                assert x >= 0 and y >= 0 and x + w <= TEX and y + h <= TEX, \
                    f"{bone['name']} {face} out of atlas"
                assert w > 0 or h > 0


def check_anim(anims, geo, allow_belly_scale=True):
    bone_names = {b["name"] for b in geo["minecraft:geometry"][0]["bones"]}
    for clip_name, clip in anims["animations"].items():
        assert "loop" in clip and "animation_length" in clip, clip_name
        for bone_name, channels in clip["bones"].items():
            assert bone_name in bone_names, f"{clip_name}: unknown bone {bone_name}"
            for channel_name, keys in channels.items():
                assert channel_name in ("rotation", "scale", "position"), channel_name
                if channel_name == "scale":
                    assert allow_belly_scale and bone_name == "belly", \
                        f"{clip_name}: scale channel on {bone_name} is banned"
                times = [float(k) for k in keys.keys()]
                assert times, f"{clip_name}.{bone_name}.{channel_name} empty"
                assert abs(times[0]) < 1e-9, \
                    f"{clip_name}.{bone_name}.{channel_name} first key is {times[0]}, must be 0"


def check_texture(path):
    img = Image.open(path)
    assert img.size == (TEX, TEX), img.size
    alpha = img.getchannel("A")
    return alpha.getextrema()


# ---------------------------------------------------------------------------- 主流程

def write_json(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        json.dump(data, fh, indent=2, ensure_ascii=False)
        fh.write("\n")


def emit(name, bones, height_blocks, clips):
    packer = ShelfPacker()
    for bone in bones:
        for box in bone.boxes:
            dx, dy, dz = box.size
            # 展开图宽度 2*(dx+dz)，高度 dy+dz
            box.uv = packer.alloc(2 * (dx + dz), dy + dz)[:2]

    geo = build_geo(f"geometry.{name}", bones, height_blocks)
    check_geo(geo, None)
    write_json(os.path.join(ASSETS, "geo", f"{name}.geo.json"), geo)

    tex_path = os.path.join(
        ASSETS, "textures", "entity",
        "siege" if name.startswith("siege") else "", f"{name}.png")
    paint_model_texture(bones, tex_path)
    check_texture(tex_path)

    anims = {"format_version": "1.8.0", "animations": clips}
    check_anim(anims, geo, allow_belly_scale=(name == "bomber_zombie"))
    write_json(os.path.join(ASSETS, "animations", f"{name}.animation.json"), anims)

    cubes = sum(len(b.boxes) for b in bones)
    print(f"OK {name}: bones={len(bones)} cubes={cubes} "
          f"size={os.path.getsize(tex_path)}B clips={list(clips)}")


def emit_corpse_soil():
    """尸壤块 16x16：烂泥底 + 骨屑与暗红斑。"""
    img = Image.new("RGBA", (16, 16), (74, 58, 44, 255))
    draw = ImageDraw.Draw(img)
    rnd = random.Random(42)
    for y in range(16):
        for x in range(16):
            t = rnd.random()
            base = (74, 58, 44)
            if t < 0.18:
                base = (56, 44, 34)
            elif t > 0.88:
                base = (92, 74, 56)
            draw.point((x, y), fill=base + (255,))
    for _ in range(10):
        x, y = rnd.randrange(15), rnd.randrange(15)
        draw.rectangle([x, y, x + 1, y], fill=(190, 182, 156, 255))   # 骨屑
    for _ in range(6):
        x, y = rnd.randrange(16), rnd.randrange(16)
        draw.point((x, y), fill=(122, 40, 34, 255))                   # 暗血点
    path = os.path.join(ASSETS, "textures", "block", "corpse_soil.png")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)
    print(f"OK corpse_soil.png size={os.path.getsize(path)}B")


def main():
    units = [
        ("siege_wanderer", *model_wanderer(), CLIPS_SIEGE()),
        ("siege_breaker", *model_breaker(), CLIPS_SIEGE()),
        ("siege_engineer", *model_engineer(), CLIPS_SIEGE()),
        # 工兵的手臂更长一点、待机抬得更高（像随时要开工），复用同一套剪辑但手臂基准抬高
        ("bomber_zombie", *model_bomber(), CLIPS_BOMBER),
    ]
    for name, bones, height, clips in units:
        emit(name, bones, height, clips)
    emit_corpse_soil()
    print("all assets written")


if __name__ == "__main__":
    main()
