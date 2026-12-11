"""silver_bell.bbmodel → 装机资源（贴图 / geo.json / animation.json）

为什么要有这个脚本：银铃的模型是 Blockbench 5.0 free 格式直接导出的（529 个方块、
70 根骨骼、逐面 UV），仓库里没有通用的 bbmodel → geo 转换器。这里把三条转换写死
在脚本里，bbmodel 一改就重跑，输出与 art/silver_bell/silver_bell.bbmodel 同步。

转换约定（与 GeckoLib 4.8.4 / Bedrock geometry 1.12 对齐）：
  * **坐标镜像**：.bbmodel 存的是 Blockbench 内部空间（Java 向），Bedrock 是它的
    X 镜像 —— 与 Blockbench 自带 Bedrock 导出完全一致：
    bone/cube 的 pivot.x、cube.origin.x（= -to.x）取反；骨骼与方块旋转只反 X/Y、
    保留 Z；动画旋转 x/y 取反、position 只反 x、scale 不变；方块 up/down 面 UV
    翻转（uv 挪到对角、size 取负）。漏掉任何一条都会出现「模型左右镜像 / 动画
    关节反向」。
  * 组（groups）→ 骨骼（bones），outliner 的嵌套 → parent；group.origin → pivot，
    group.rotation → 骨骼 rotation。根组就叫 root，GeckoLib 没有保留名冲突。
  * 元素（elements）→ cubes：from → origin，to-from → size；
    element.rotation + element.origin → cube.rotation + cube.pivot。
    非方块元素（Blockbench 5.0 的 mesh，如「连续脸颊」）在 Bedrock 1.12 几何里
    没有对应表示，Blockbench 官方 Bedrock 导出同样直接丢弃 —— 这里保持一致并打印警告。
  * 逐面 UV：bbmodel 的绝对像素矩形 [u1,v1,u2,v2] → uv=[u1,v1],
    uv_size=[u2-u1, v2-v1]。矩形反向（u1>u2 / v1>v2）原样保留为负 uv_size，
    这正是 Bedrock 的镜像写法，GeckoLib 的 GeoQuad 支持负尺寸。
  * 动画：animator 按 group uuid 对应骨骼；x/y/z 合成为 vector；
    step 保留 easing=step，其余一律 catmullrom（bbmodel 里只有这两种插值）。
    动画名换成 ASCII（walk / run / mine / hammer / water），实体代码只认这套名字。

用法：
    py tools/silver_bell_build.py            # 生成三份资源（自动 .bak）
    py tools/silver_bell_build.py --check    # 只校验，不写文件
"""
import base64
import json
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ART = ROOT / "art/silver_bell/silver_bell.bbmodel"
ASSETS = ROOT / "src/main/resources/assets/apocalypse_zombies"
TEXTURE_OUT = ASSETS / "textures/entity/silver_bell.png"
GEO_OUT = ASSETS / "geo/silver_bell.geo.json"
ANIM_OUT = ASSETS / "animations/silver_bell.animation.json"

# bbmodel 里的中文剪辑名 → 实体代码使用的 ASCII 名
ANIM_NAMES = {
    "走路": "walk",
    "跑步": "run",
    "采矿 · 银镐": "mine",
    "敲打 · 工锤": "hammer",
    "浇水 · 提壶": "water",
}

FACES = ("north", "east", "south", "west", "up", "down")


def fnum(v):
    """数字 → JSON 友好的 float（去掉 -0.0）。"""
    v = round(float(v), 4)
    return 0.0 if v == 0 else v


def bedrock_pivot(origin):
    """Blockbench 内部坐标 → Bedrock：pivot.x 镜像取反，Y/Z 不变。"""
    return [fnum(-float(origin[0])), fnum(origin[1]), fnum(origin[2])]


def bedrock_rotation(rotation):
    """Blockbench 内部旋转 → Bedrock：只反 X/Y，Z 保留。"""
    return [fnum(-float(rotation[0])), fnum(-float(rotation[1])), fnum(rotation[2])]


def time_key(t):
    s = f"{round(float(t), 3):.3f}".rstrip("0").rstrip(".")
    return s if s else "0"


def build_geo(model):
    groups = {g["uuid"]: g for g in model["groups"]}
    elements = {e["uuid"]: e for e in model["elements"]}
    parent = {}
    children = {}
    order = []

    def walk(node, parent_uuid):
        if isinstance(node, dict):
            uuid = node["uuid"]
            parent[uuid] = parent_uuid
            children[uuid] = []
            order.append(("group", uuid))
            for child in node.get("children", []):
                walk(child, uuid)
                children[uuid].append(child["uuid"] if isinstance(child, dict) else child)
        else:
            parent[node] = parent_uuid
            order.append(("element", node))

    walk(model["outliner"][0], None)
    by_bone = {}
    for kind, uuid in order:
        if kind == "element":
            by_bone.setdefault(parent[uuid], []).append(uuid)

    bones = []
    skipped = []
    for kind, uuid in order:
        if kind != "group":
            continue
        group = groups[uuid]
        bone = {"name": group["name"]}
        if parent[uuid] is not None:
            bone["parent"] = groups[parent[uuid]]["name"]
        bone["pivot"] = bedrock_pivot(group["origin"])
        if any(abs(v) > 1e-6 for v in group["rotation"]):
            bone["rotation"] = bedrock_rotation(group["rotation"])
        cubes = []
        for euuid in by_bone.get(uuid, []):
            element = elements[euuid]
            if element.get("type", "cube") != "cube":
                skipped.append(element["name"])
                continue
            fx, fy, fz = (float(v) for v in element["from"])
            tx, ty, tz = (float(v) for v in element["to"])
            size = [fnum(tx - fx), fnum(ty - fy), fnum(tz - fz)]
            cube = {
                # Bedrock 的 cube 原点是最小角；X 镜像后最小角变成 -to.x。
                "origin": [fnum(-(fx + size[0])), fnum(fy), fnum(fz)],
                "size": size,
                "uv": {},
            }
            for face in FACES:
                data = element["faces"].get(face)
                if not data:
                    continue
                u1, v1, u2, v2 = data["uv"]
                u1, v1, u2, v2 = float(u1), float(v1), float(u2), float(v2)
                if face in ("up", "down"):
                    # Bedrock 的上下两面 UV 方向与 Blockbench 内部相反。
                    uv = [fnum(u2), fnum(v2)]
                    uv_size = [fnum(u1 - u2), fnum(v1 - v2)]
                else:
                    uv = [fnum(u1), fnum(v1)]
                    uv_size = [fnum(u2 - u1), fnum(v2 - v1)]
                cube["uv"][face] = {"uv": uv, "uv_size": uv_size}
            rotation = element.get("rotation")
            if rotation and any(abs(v) > 1e-6 for v in rotation):
                cube["rotation"] = bedrock_rotation(rotation)
                cube["pivot"] = bedrock_pivot(element.get("origin", [0, 0, 0]))
            cubes.append(cube)
        if cubes:
            bone["cubes"] = cubes
        bones.append(bone)

    if skipped:
        print(f"警告：跳过 {len(skipped)} 个非方块元素（Bedrock 1.12 几何不支持）："
              + '、'.join(skipped))

    return {
        "format_version": "1.12.0",
        "minecraft:geometry": [{
            "description": {
                "identifier": "geometry.silver_bell",
                "texture_width": model["resolution"]["width"],
                "texture_height": model["resolution"]["height"],
                "visible_bounds_width": 2,
                "visible_bounds_height": 3.5,
                "visible_bounds_offset": [0, 1.5, 0],
            },
            "bones": bones,
        }],
    }


def build_animations(model):
    groups = {g["uuid"]: g for g in model["groups"]}
    animations = {}
    for anim in model["animations"]:
        name = ANIM_NAMES.get(anim["name"])
        assert name, f"未登记的动画名：{anim['name']!r}"
        bones = {}
        end = 0.0
        for uuid, animator in anim["animators"].items():
            keyframes = animator.get("keyframes") or []
            if not keyframes:
                continue
            group = groups.get(uuid)
            assert group, f"动画 {name} 引用了未知骨骼 {uuid}"
            channels = {}
            for keyframe in keyframes:
                time = float(keyframe["time"])
                end = max(end, time)
                points = keyframe["data_points"]
                assert all(("x", "y", "z") == tuple(sorted(p)) for p in points), \
                    f"{name}/{group['name']}：数据点不是 x/y/z"
                x, y, z = (float(points[0][axis]) for axis in ("x", "y", "z"))
                channel = keyframe["channel"]
                if channel == "position":
                    vector = [fnum(-x), fnum(y), fnum(z)]
                elif channel == "rotation":
                    vector = [fnum(-x), fnum(-y), fnum(z)]
                else:
                    vector = [fnum(x), fnum(y), fnum(z)]
                easing = "step" if keyframe.get("interpolation") == "step" else "catmullrom"
                channels.setdefault(channel, {})[time_key(time)] = {
                    "vector": vector,
                    "easing": easing,
                }
            if channels:
                bones[group["name"]] = channels
        animations[name] = {
            "loop": anim.get("loop") == "loop",
            "animation_length": fnum(anim.get("length") or end),
            "bones": bones,
        }
    return {"format_version": "1.8.0", "animations": animations}


def validate(geo, anims, texture_size):
    w, h = texture_size
    assert geo["minecraft:geometry"][0]["description"]["identifier"] == "geometry.silver_bell"
    bones = geo["minecraft:geometry"][0]["bones"]
    names = [b["name"] for b in bones]
    assert len(names) == len(set(names)), "骨骼名重复"
    ncubes = 0
    for bone in bones:
        assert bone.get("parent") is None or bone["parent"] in names, f"{bone['name']} 父骨骼缺失"
        for cube in bone.get("cubes", []):
            ncubes += 1
            for face, data in cube["uv"].items():
                u, v = data["uv"]
                du, dv = data["uv_size"]
                xs = sorted((u, u + du))
                ys = sorted((v, v + dv))
                assert 0 <= xs[0] and xs[1] <= w and 0 <= ys[0] and ys[1] <= h, \
                    f"{bone['name']}/{face} UV 越界: {data}"
            if "rotation" in cube:
                assert "pivot" in cube, f"{bone['name']} 旋转块缺 pivot"
    for name, anim in anims["animations"].items():
        assert anim["animation_length"] > 0, f"{name} 时长为 0"
        for bone in anim["bones"]:
            assert bone in names, f"{name} 引用未知骨骼 {bone}"
    return ncubes


def main():
    check = "--check" in sys.argv
    model = json.loads(ART.read_text(encoding="utf-8"))
    texture = model["textures"][0]
    assert texture["width"] == texture["height"] == model["resolution"]["width"]
    png = base64.b64decode(texture["source"].split(",", 1)[1])

    geo = build_geo(model)
    anims = build_animations(model)
    ncubes = validate(geo, anims, (texture["width"], texture["height"]))
    print(f"geo: {len(geo['minecraft:geometry'][0]['bones'])} 骨骼 / {ncubes} 块；"
          f"动画: {', '.join(anims['animations'])}；贴图 {texture['width']}x{texture['height']} "
          f"({len(png)} 字节)")

    if check:
        print("--check 通过（未写入）")
        return

    for out, data in ((GEO_OUT, json.dumps(geo, ensure_ascii=False)),
                      (ANIM_OUT, json.dumps(anims, ensure_ascii=False))):
        out.parent.mkdir(parents=True, exist_ok=True)
        if out.exists():
            shutil.copy2(out, out.with_suffix(out.suffix + ".bak"))
        out.write_text(data, encoding="utf-8")
        print(f"已写 {out.relative_to(ROOT)}")

    TEXTURE_OUT.parent.mkdir(parents=True, exist_ok=True)
    if TEXTURE_OUT.exists():
        shutil.copy2(TEXTURE_OUT, TEXTURE_OUT.with_suffix(".png.bak"))
    TEXTURE_OUT.write_bytes(png)
    print(f"已写 {TEXTURE_OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
