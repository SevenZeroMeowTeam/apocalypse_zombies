"""silver_bell.bbmodel → 装机资源（贴图 / geo.json / animation.json / mesh.json）

为什么要有这个脚本：银铃的模型是 Blockbench 5.0 free 格式直接导出的（855 个方块 +
103 个网格元素、120 根骨骼、逐面 UV 与逐点 UV），仓库里没有通用的 bbmodel → geo
转换器。这里把转换写死在脚本里，bbmodel 一改就重跑，输出与
art/silver_bell/silver_bell.bbmodel 同步。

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
  * 网格元素（Blockbench 5.0 的 mesh：脸颊、眼片、裙摆、水壶……）GeckoLib 会解析
    poly_mesh 但**不渲染**，所以单独导成 mesh/silver_bell_mesh.json（按骨骼分组的
    顶点/UV 四边形，运行时由 SilverBellMeshLayer 画）。**不能放进 geo/**：GeckoLib
    启动时会把 geo/ 下每个 .json 都当 Bedrock 几何解析，混进非几何 JSON 客户端
    启动即崩。mesh 的顶点是**相对
    element.origin** 存的（方块才是绝对坐标），导出时先加 origin 再 / 16 换成
    blocks；GeckoLib 的渲染层坐标与方块同一套绝对空间。顶点顺序原样保留，法线取
    cross(v1-v0, v2-v0)（实测指向外侧）；三角面补成退化四边形 [a,b,c,c]；UV
    归一化到 0~1。网格元素不允许带 rotation（当前模型没有）。
  * 逐面 UV：bbmodel 的绝对像素矩形 [u1,v1,u2,v2] → uv=[u1,v1],
    uv_size=[u2-u1, v2-v1]。矩形反向（u1>u2 / v1>v2）原样保留为负 uv_size，
    这正是 Bedrock 的镜像写法，GeckoLib 的 GeoQuad 支持负尺寸。
  * 动画：animator 按 group uuid 对应骨骼；x/y/z 合成为 vector；
    step 保留 easing=step，其余一律 catmullrom（bbmodel 里只有这两种插值）。
    非骨骼的 animator（例如舞蹈里的 `effects`）直接跳过并打印警告。
    动画名换成 ASCII，实体代码只认 walk / run / mine / hammer / water，其余七段
    （睡眠、待机、舞蹈）是给模型预览与后续玩法留的。

用法：
    py tools/silver_bell_build.py            # 生成资源（自动 .bak）
    py tools/silver_bell_build.py --check    # 只校验，不写文件（与盘上资源比对）
"""
import base64
import json
import math
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ART = ROOT / "art/silver_bell/silver_bell.bbmodel"
ASSETS = ROOT / "src/main/resources/assets/apocalypse_zombies"
TEXTURE_OUT = ASSETS / "textures/entity/silver_bell.png"
TEXTURE_MESH_OUT = ASSETS / "textures/entity/silver_bell_mesh.png"
GEO_OUT = ASSETS / "geo/silver_bell.geo.json"
ANIM_OUT = ASSETS / "animations/silver_bell.animation.json"
MESH_OUT = ASSETS / "mesh/silver_bell_mesh.json"

# bbmodel 里的中文剪辑名 → 实体代码使用的 ASCII 名
ANIM_NAMES = {
    "走路": "walk",
    "跑步": "run",
    "采矿 · 银镐": "mine",
    "敲打 · 工锤": "hammer",
    "浇水 · 提壶": "water",
    "戴眼罩 · 入睡": "sleep_in",
    "熟睡 · 呼吸": "sleep_breath",
    "待机 · 尾巴掏零食": "idle_snack",
    "待机 · 尾巴掏眼罩小憩": "idle_nap",
    "待机 · 手持黑色 Z 字书": "idle_book",
    "待机 · 尾巴放出与回收迷你蓝鲸": "idle_whale",
    "舞蹈 · DeepSeek 双人舞": "dance",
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


def model_bounds(model):
    xs, ys, zs = [], [], []
    for element in model["elements"]:
        kind = element.get("type", "cube")
        if kind == "cube":
            points = (element["from"], element["to"])
        elif kind == "mesh":
            points = list(element["vertices"].values())
        else:
            continue
        for p in points:
            xs.append(float(p[0]))
            ys.append(float(p[1]))
            zs.append(float(p[2]))
    return min(xs), max(xs), min(ys), max(ys), min(zs), max(zs)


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
                continue  # 网格元素走 build_meshes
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

    xmin, xmax, ymin, ymax, zmin, zmax = model_bounds(model)
    return {
        "format_version": "1.12.0",
        "minecraft:geometry": [{
            "description": {
                "identifier": "geometry.silver_bell",
                "texture_width": model["resolution"]["width"],
                "texture_height": model["resolution"]["height"],
                # 视锥剔除盒：模型 span 向上取整再加一档余量（blocks）。
                "visible_bounds_width": round(max(xmax - xmin, zmax - zmin) / 16.0 * 1.2, 3),
                "visible_bounds_height": round((ymax - ymin) / 16.0 * 1.1, 3),
                "visible_bounds_offset": [0, round((ymin + ymax) / 2.0 / 16.0, 3), 0],
            },
            "bones": bones,
        }],
    }


def build_animations(model):
    groups = {g["uuid"]: g for g in model["groups"]}
    animations = {}
    skipped = set()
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
            if not group:
                skipped.add(uuid)
                continue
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
    if skipped:
        print(f"警告：跳过 {len(skipped)} 个非骨骼 animator（{', '.join(sorted(skipped))}）")
    return {"format_version": "1.8.0", "animations": animations}


def face_normal(a, b, c):
    ux, uy, uz = b[0] - a[0], b[1] - a[1], b[2] - a[2]
    vx, vy, vz = c[0] - a[0], c[1] - a[1], c[2] - a[2]
    nx = uy * vz - uz * vy
    ny = uz * vx - ux * vz
    nz = ux * vy - uy * vx
    length = math.sqrt(nx * nx + ny * ny + nz * nz)
    if length < 1e-9:
        return None
    return [nx / length, ny / length, nz / length]


def quad_normal(points):
    """四边形（三角面已补成退化四边形）里挑一个不共线的三元组算法线。"""
    for i, j, k in ((0, 1, 2), (0, 2, 3), (1, 2, 3), (0, 1, 3)):
        n = face_normal(points[i], points[j], points[k])
        if n is not None:
            return n
    return None


def build_meshes(model):
    """网格元素 → {boneName: {"0": [quad], "1": [quad]}}。

    quad = [nx,ny,nz, x0,y0,z0,u0,v0, x1,y1,z1,u1,v1, x2,y2,z2,u2,v2, x3,y3,z3,u3,v3]
    坐标是 Blockbench 绝对坐标 / 16（blocks），UV 已归一化。
    """
    groups = {g["uuid"]: g for g in model["groups"]}
    elements = {e["uuid"]: e for e in model["elements"]}
    parent = {}
    order = []

    def walk(node, parent_uuid):
        if isinstance(node, dict):
            uuid = node["uuid"]
            parent[uuid] = parent_uuid
            order.append(("group", uuid))
            for child in node.get("children", []):
                walk(child, uuid)
        else:
            parent[node] = parent_uuid
            order.append(("element", node))

    walk(model["outliner"][0], None)
    width = model["resolution"]["width"]
    height = model["resolution"]["height"]

    bones = {}
    stats = {"quads": 0, "tris": 0, "degenerate": 0}
    for kind, uuid in order:
        if kind != "element":
            continue
        element = elements[uuid]
        if element.get("type", "cube") != "mesh":
            continue
        rotation = element.get("rotation") or [0, 0, 0]
        assert all(abs(float(v)) < 1e-6 for v in rotation), \
            f"网格 {element['name']} 带旋转，转换器还不支持"
        group = groups.get(parent[uuid])
        assert group, f"网格 {element['name']} 没有父组"
        ox, oy, oz = (float(v) for v in element.get("origin", (0, 0, 0)))
        for face in element["faces"].values():
            texture = int(face.get("texture", 0))
            uvs = face.get("uv") or {}
            points, texcoords = [], []
            for vertex_key in face["vertices"]:
                x, y, z = element["vertices"][vertex_key]
                # Blockbench 的 mesh 顶点相对 element.origin；方块才是绝对坐标。
                points.append(((ox + float(x)) / 16.0, (oy + float(y)) / 16.0,
                               (oz + float(z)) / 16.0))
                u, v = uvs[vertex_key]
                texcoords.append((float(u) / width, float(v) / height))
            if len(points) == 3:
                points.append(points[2])
                texcoords.append(texcoords[2])
                stats["tris"] += 1
            else:
                assert len(points) == 4, f"网格面顶点数 {len(points)}"
                stats["quads"] += 1
            n = quad_normal(points)
            if n is None:
                stats["degenerate"] += 1
                continue
            quad = [round(n[0], 4), round(n[1], 4), round(n[2], 4)]
            for (px, py, pz), (u, v) in zip(points, texcoords):
                quad.extend([round(px, 5), round(py, 5), round(pz, 5),
                             round(u, 6), round(v, 6)])
            bones.setdefault(group["name"], {}).setdefault(str(texture), []).append(quad)
    return {"texture_size": [width, height], "bones": bones}, stats


def validate(geo, anims, meshes, texture_size):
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
    name_set = set(names)
    for name, anim in anims["animations"].items():
        assert anim["animation_length"] > 0, f"{name} 时长为 0"
        for bone in anim["bones"]:
            assert bone in name_set, f"{name} 引用未知骨骼 {bone}"
    nquads = 0
    for bone, by_tex in meshes["bones"].items():
        assert bone in name_set, f"网格引用了未知骨骼 {bone}"
        for texture, quads in by_tex.items():
            assert texture in ("0", "1"), f"网格使用了未导出的贴图 {texture}"
            for quad in quads:
                assert len(quad) == 23, "网格四边形字段数应为 23"
                nquads += 1
                xs = [quad[3 + i * 5] for i in range(4)]
                ys = [quad[4 + i * 5] for i in range(4)]
                us = [quad[6 + i * 5] for i in range(4)]
                vs = [quad[7 + i * 5] for i in range(4)]
                assert -10 < min(xs) and max(xs) < 10, f"{bone} 网格 x 越界"
                assert -10 < min(ys) and max(ys) < 10, f"{bone} 网格 y 越界"
                assert -0.02 <= min(us) and max(us) <= 1.02, f"{bone} 网格 u 越界"
                assert -0.02 <= min(vs) and max(vs) <= 1.02, f"{bone} 网格 v 越界"
    return ncubes, nquads


def decode_texture(model, index):
    texture = model["textures"][index]
    assert texture["width"] == texture["height"] == model["resolution"]["width"]
    return base64.b64decode(texture["source"].split(",", 1)[1])


def write_or_backup(path, data, binary=False):
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists():
        shutil.copy2(path, path.with_suffix(path.suffix + ".bak"))
    if binary:
        path.write_bytes(data)
    else:
        path.write_text(data, encoding="utf-8")
    print(f"已写 {path.relative_to(ROOT)}")


def main():
    check = "--check" in sys.argv
    model = json.loads(ART.read_text(encoding="utf-8"))
    assert len(model["textures"]) == 2, "预期两张内嵌贴图"
    png_main = decode_texture(model, 0)
    png_mesh = decode_texture(model, 1)

    geo = build_geo(model)
    anims = build_animations(model)
    meshes, stats = build_meshes(model)
    ncubes, nquads = validate(geo, anims, meshes,
                              (model["resolution"]["width"], model["resolution"]["height"]))
    geo_text = json.dumps(geo, ensure_ascii=False)
    anim_text = json.dumps(anims, ensure_ascii=False)
    mesh_text = json.dumps(meshes, ensure_ascii=False, separators=(",", ":"))
    print(f"geo: {len(geo['minecraft:geometry'][0]['bones'])} 骨骼 / {ncubes} 方块；"
          f"网格: {nquads} 面（{stats['tris']} 三角补成退化四边形）"
          f"{'，跳过 %d 个退化面' % stats['degenerate'] if stats['degenerate'] else ''}"
          f" / {len(meshes['bones'])} 骨骼；"
          f"动画: {len(anims['animations'])} 段；贴图 {model['resolution']['width']}x"
          f"{model['resolution']['height']} 两张")

    if check:
        failures = []
        pairs = ((GEO_OUT, geo_text, False), (ANIM_OUT, anim_text, False),
                 (MESH_OUT, mesh_text, False), (TEXTURE_OUT, png_main, True),
                 (TEXTURE_MESH_OUT, png_mesh, True))
        for path, expected, binary in pairs:
            if not path.is_file():
                failures.append(f"{path.relative_to(ROOT)} 缺失")
            elif binary:
                if path.read_bytes() != expected:
                    failures.append(f"{path.relative_to(ROOT)} 与 bbmodel 不一致")
            elif path.read_text(encoding="utf-8") != expected:
                failures.append(f"{path.relative_to(ROOT)} 与 bbmodel 不一致")
        if failures:
            print("--check 失败：" + "；".join(failures))
            return 1
        print("--check 通过（未写入）")
        return 0

    write_or_backup(GEO_OUT, geo_text)
    write_or_backup(ANIM_OUT, anim_text)
    write_or_backup(MESH_OUT, mesh_text)
    write_or_backup(TEXTURE_OUT, png_main, binary=True)
    write_or_backup(TEXTURE_MESH_OUT, png_mesh, binary=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
