#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""配方网格冲突门禁 —— 本模组的合成配方不得与原版（或本模组其它配方）抢同一张网格。

为什么需要它：1.20.1 的 `RecipeManager.getRecipeFor` 是 `findFirst` —— 多条合成配方能被同一
张网格满足时只返回第一条，排在后面的那条在游戏里**永远摆不出来**（配方书 / REI 里却照常显示，
玩家照着摆就是不出产物）。铜装备与硬核生存同形同料那次事故就是这种坑（见 check_hcsurvival_conflict.py）。
新加配方时凭肉眼很难确认它没有和某条原版配方撞形，所以这里照原版的匹配规则逐条互算。

原版规则（对照 1.20.1 的 ShapedRecipe / ShapelessRecipe 源码核对过）：
  - 有序配方：图案先裁掉空行空列，网格里图案之外必须全空；正摆、左右镜像两种摆法都算匹配；
  - 无序配方：网格里**有东西的格数必须正好等于材料数**，且每个材料各由不同的一格满足；
  - 于是 —— 有序 ↔ 有序：格点位置相同且对应格认同一件物品即相撞（正摆对正摆、正摆对镜像各算一次）；
    有序 ↔ 无序：无序的材料数正好等于有序图案的格数，且能一一对应到图案的格子上即相撞；
    无序 ↔ 无序：材料数相同且两边材料能全部配对即相撞。

配料是否「认同一件东西」按物品集合求交：标签展开成它的全部成员，展开不了的配料一律当作
「可能相撞」—— 宁可多报，不可漏报。

顺带做原版解析规则的健康检查（违反的那条配方在游戏里会被整条丢弃、只留一行报错）：
图案 1~3 行、每行等长且不超过 3 列；图案里用到的符号必须在 key 里；key 里的符号必须在图案里用到。

撞形但**产物完全相同**（同物品同数量）的记为「无害冗余」，只提示、不拦：先命中哪条结果都一样。

用法：
    python tools/check_recipe_collisions.py                       # 本模组 ↔ 原版 ↔ 开发机实例（自动定位）
    python tools/check_recipe_collisions.py --jar <client.jar>     # 指定原版 jar
    python tools/check_recipe_collisions.py --mods-dir <mods 目录>  # 指定实例目录
    python tools/check_recipe_collisions.py --no-instance          # 不读实例模组
    加 --strict 时，与实例模组相撞也算失败（默认只提示 —— 那是整合包层面的冲突，不归本模组）。
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
NS = 'apocalypse_zombies'
MOD_RECIPES = ROOT / 'src' / 'main' / 'resources' / 'data' / NS / 'recipes'
DEFAULT_CLIENT_JAR = (Path.home() / '.gradle/caches/forge_gradle/minecraft_repo'
                      / 'versions/1.20.1/client.jar')
# Forge 自带的 forge: 标签（forge:ingots/iron 这种）不在任何模组 jar 里，在 Forge 本体 jar 里
DEFAULT_FORGE_JARS = sorted((Path.home() / '.gradle/caches/forge_gradle/maven_downloader/net/minecraftforge/forge')
                            .glob('1.20.1-*/forge-1.20.1-*-universal.jar'))

SHAPED = 'minecraft:crafting_shaped'
SHAPELESS = 'minecraft:crafting_shapeless'
TAG_RE = re.compile(r'^data/([^/]+)/tags/items/(.+)\.json$')
RECIPE_RE = re.compile(r'^data/([^/]+)/recipes/(.+)\.json$')


# ---------------------------------------------------------------- 配料

def read_tag_entries(zf: zipfile.ZipFile, tags: dict) -> None:
    """把 jar 里的物品标签并进 tags：标签 id → {条目}（'#其它标签' 或物品 id）。同一个标签多个 jar 都定义时取并集。"""
    for name in zf.namelist():
        m = TAG_RE.match(name)
        if not m:
            continue
        try:
            raw = json.loads(zf.read(name).decode('utf-8'))
        except (UnicodeDecodeError, ValueError):  # noqa: BLE001 —— 坏标签按不存在处理
            continue
        # jar 里的标签是 {"values": [...]}（成员写字符串，也允许 {"id": …}）；数据包写法则是直接的数组
        members = raw.get('values') if isinstance(raw, dict) else raw
        if not isinstance(members, list):
            continue
        entries = tags.setdefault('%s:%s' % (m.group(1), m.group(2)), set())
        for entry in members:
            if isinstance(entry, dict) and isinstance(entry.get('id'), str):
                entries.add(entry['id'])
            elif isinstance(entry, str):
                entries.add(entry)


class Ingredients:
    """配料归一成 (种类, 稳定标识, 认的物品集合)。

    物品集合为 None 表示展开不了（自定义配料 / 找不到的标签）；空集合表示这条配料永远匹配不上。
    """

    def __init__(self, tags: dict):
        self.tags = tags
        self._cache: dict = {}
        self.unresolved: set = set()  # 用到过、但展开不了的标签

    def _resolve(self, tag: str, stack: tuple = ()):
        if tag in self._cache:
            return self._cache[tag]
        if tag not in self.tags:
            self.unresolved.add(tag)
            return None
        if tag in stack:  # 标签互相引用成环
            return frozenset()
        out = set()
        for entry in self.tags[tag]:
            if entry.startswith('#'):
                part = self._resolve(entry[1:], stack + (tag,))
                if part:
                    out |= part
            else:
                out.add(entry)
        self._cache[tag] = frozenset(out)
        return self._cache[tag]

    def parse(self, node) -> tuple:
        if isinstance(node, list):  # 数组形式 = 「其中任意一个」（原版灵魂火把的煤 / 木炭就是这么写的）
            parts = [self.parse(x) for x in node]
            known = [p[2] for p in parts if p[2] is not None]
            if len(known) != len(parts):
                return ('any', json.dumps(node, sort_keys=True), None)
            return ('any', '|'.join(sorted(p[1] for p in parts)), frozenset().union(*known))
        if not isinstance(node, dict):
            return ('?', json.dumps(node, sort_keys=True), None)
        if isinstance(node.get('item'), str):
            return ('item', node['item'], frozenset([node['item']]))
        if isinstance(node.get('tag'), str):
            tag = node['tag'][1:] if node['tag'].startswith('#') else node['tag']
            return ('tag', tag, self._resolve(tag))
        if isinstance(node.get('items'), list):
            ids = frozenset(x for x in node['items'] if isinstance(x, str))
            return ('items', '|'.join(sorted(ids)), ids)
        return ('?', json.dumps(node, sort_keys=True, ensure_ascii=False), None)


def overlaps(a: tuple, b: tuple) -> bool:
    """两种配料能否被同一件物品同时满足。展开不了的按「能」算。"""
    sa, sb = a[2], b[2]
    if (sa is not None and not sa) or (sb is not None and not sb):
        return False  # 有一边永远匹配不上
    if sa is None or sb is None:
        return True
    return not sa.isdisjoint(sb)


def result_key(recipe: dict) -> tuple:
    result = recipe.get('result') or {}
    if not isinstance(result, dict):
        return (str(result), 1)
    try:
        count = int(result.get('count', 1))
    except (TypeError, ValueError):
        count = 1
    return (str(result.get('item', '?')), count)


# ---------------------------------------------------------------- 配方归一

def normalize_cells(cells: list) -> list:
    """去掉空行空列（原版 shrink 的效果），按 (行, 列) 排序。"""
    if not cells:
        return []
    r0 = min(c[0] for c in cells)
    c0 = min(c[1] for c in cells)
    return sorted(((r - r0, c - c0, ing) for r, c, ing in cells), key=lambda c: (c[0], c[1]))


def parse_shaped(recipe: dict, ing: Ingredients) -> list:
    """有序配方 → [正摆格点, 镜像格点]。不合法的图案抛 ValueError。"""
    pattern = [str(row) for row in recipe.get('pattern') or []]
    key = recipe.get('key') or {}
    if not pattern or len(pattern) > 3:
        raise ValueError('图案必须是 1~3 行')
    width = len(pattern[0])
    if width > 3 or any(len(row) != width for row in pattern):
        raise ValueError('图案每一行必须等长且不超过 3 列（实际：%s）' % pattern)
    cells = []
    for r, row in enumerate(pattern):
        for c, ch in enumerate(row):
            if ch == ' ':
                continue
            if ch not in key:
                raise ValueError('图案里的 %r 在 key 里没有定义' % ch)
            cells.append((r, c, ing.parse(key[ch])))
    unused = set(key) - {row[c] for row in pattern for c in range(width)} - {' '}
    if unused:
        raise ValueError('key 里定义了图案没用到的符号：%s' % sorted(unused))
    if not cells:
        raise ValueError('图案是全空格')
    # 镜像 = 按 shrink 后的图案**整个宽度**左右翻转（空列的位置也跟着翻）
    c0 = min(c[1] for c in cells)
    mirrored_width = max(c[1] for c in cells) - c0
    mirror = [(r, mirrored_width - (c - c0), i) for r, c, i in cells]
    return [normalize_cells(cells), normalize_cells(mirror)]


def parse_shapeless(recipe: dict, ing: Ingredients) -> list:
    return [ing.parse(node) for node in recipe.get('ingredients') or []]


def classify(recipe: dict, ing: Ingredients) -> dict | None:
    rtype = recipe.get('type')
    if rtype == SHAPED:
        cells = parse_shaped(recipe, ing)
        return {'shaped': True, 'cells': cells, 'needs': []}
    if rtype == SHAPELESS:
        return {'shaped': False, 'cells': [], 'needs': parse_shapeless(recipe, ing)}
    return None  # 特殊配方 / 外家配方类型：没有固定材料，判不了


# ---------------------------------------------------------------- 撞形判定

def perfect_match(a: list, b: list) -> bool:
    """两组配料能否一一配对（每对都能被同一件物品满足）。数量不等直接判否。"""
    if len(a) != len(b) or not a:
        return False
    match_b = [-1] * len(b)

    def augment(i: int, seen: list) -> bool:
        for j, other in enumerate(b):
            if seen[j] or not overlaps(a[i], other):
                continue
            seen[j] = True
            if match_b[j] == -1 or augment(match_b[j], seen):
                match_b[j] = i
                return True
        return False

    return all(augment(i, [False] * len(b)) for i in range(len(a)))


def collides(x: dict, y: dict) -> str | None:
    """两条配方会不会被同一张网格同时满足；相撞时返回原因。"""
    if x['shaped'] and y['shaped']:
        for cells in x['cells']:
            for other in y['cells']:
                if len(cells) == len(other) and all(
                        p[0] == q[0] and p[1] == q[1] and overlaps(p[2], q[2]) for p, q in zip(cells, other)):
                    return '同形'
        return None
    if x['shaped'] != y['shaped']:
        shaped, loose = (x, y) if x['shaped'] else (y, x)
        for cells in shaped['cells']:
            if perfect_match([cell[2] for cell in cells], loose['needs']):
                return '有序图案能被无序配方原样摆出'
        return None
    return '同料' if perfect_match(x['needs'], y['needs']) else None


# ---------------------------------------------------------------- 装载

def load_dir(base: Path, namespace: str, where: str, ing: Ingredients, out: list,
             problems: list) -> int:
    n = 0
    for path in sorted(base.rglob('*.json')):
        rid = '%s:%s' % (namespace, path.relative_to(base).as_posix()[:-len('.json')])
        try:
            raw = json.loads(path.read_text(encoding='utf-8'))
            item = classify(raw, ing)
        except Exception as exc:  # noqa: BLE001 —— 本模组的配方解析失败就是问题本身
            problems.append('%s 无法判定：%s' % (rid, exc))
            continue
        if item is None:
            continue
        item.update(id=rid, result=result_key(raw), where=where)
        out.append(item)
        n += 1
    return n


def load_zip(path: Path, tags: dict, out: list, vanilla_only: bool = False) -> int:
    n = 0
    try:
        zf = zipfile.ZipFile(path)
    except (OSError, zipfile.BadZipFile):
        return 0
    with zf:
        read_tag_entries(zf, tags)
        if out is None:  # 只要标签（Forge 本体 jar 就是这种）
            return 0
        ing = Ingredients(tags)
        for name in zf.namelist():
            m = RECIPE_RE.match(name)
            if not m or (vanilla_only and m.group(1) != 'minecraft'):
                continue
            try:
                raw = json.loads(zf.read(name).decode('utf-8'))
                item = classify(raw, ing)
            except Exception:  # noqa: BLE001 —— 外家配方判不了就跳过
                continue
            if item is None:
                continue
            item.update(id='%s:%s' % (m.group(1), m.group(2)), result=result_key(raw),
                        where='原版' if vanilla_only else path.name)
            out.append(item)
            n += 1
    return n


def report(title: str, left: list, right: list, fatal: bool) -> list:
    real, harmless = [], []
    seen = set()
    for x in left:
        for y in right:
            if x is y or (x['where'] == y['where'] and x['id'] > y['id']):
                continue  # 同一批里每对只报一次
            key = (x['id'], y['id'])
            if key in seen:
                continue
            seen.add(key)
            why = collides(x, y)
            if why:
                (harmless if x['result'] == y['result'] else real).append((x['id'], y['id'], why))
    print('=== %s（%d 条 ↔ %d 条）===' % (title, len(left), len(right)))
    for a, b, why in harmless:
        print('  ○ 无害冗余：%s 与 %s %s —— 产物相同' % (a, b, why))
    for a, b, why in real:
        print('  ✗ 相撞：%s 与 %s（%s）—— 两条里只有一条能合出来' % (a, b, why))
    return real if fatal else []


def unresolved_tags(recipes: list) -> set:
    """这批配方里用到、但展开不了的标签。"""
    out = set()
    for r in recipes:
        for ing in [cell[2] for cells in r['cells'] for cell in cells] + r['needs']:
            if ing[0] == 'tag' and ing[2] is None:
                out.add(ing[1])
    return out


def main() -> int:
    ap = argparse.ArgumentParser(description='配方网格冲突门禁（本模组 ↔ 原版 / 实例模组）')
    ap.add_argument('--jar', default=str(DEFAULT_CLIENT_JAR), help='原版 client.jar 路径')
    ap.add_argument('--mods-dir', default=None,
                    help='游戏实例 mods/ 目录（默认自动定位开发机在用的实例，见下）')
    ap.add_argument('--no-instance', action='store_true', help='完全不读实例模组，只查原版')
    ap.add_argument('--forge-jar', default=None, help='Forge 本体 jar（提供 forge: 标签；默认用 Gradle 缓存里的 1.20.1 版本）')
    ap.add_argument('--strict', action='store_true', help='与实例模组相撞也算失败')
    args = ap.parse_args()

    tags: dict = {}
    forge_jar = Path(args.forge_jar) if args.forge_jar else (DEFAULT_FORGE_JARS[-1] if DEFAULT_FORGE_JARS else None)
    if forge_jar is not None and forge_jar.is_file():
        load_zip(forge_jar, tags, None)
    others: list = []
    jar = Path(args.jar)
    if jar.is_file():
        load_zip(jar, tags, others, vanilla_only=True)
    else:
        print('（找不到原版 client.jar：%s —— 用 --jar 指定，否则只做本模组内部检查）' % jar)

    mods_dir = None
    if not args.no_instance:
        mods_dir = args.mods_dir
        if not mods_dir:
            # 以前不传 --mods-dir 就静默读 0 条外家配方，「本模组 ↔ 实例模组（38 ↔ 0）」一路绿到
            # 有人真在游戏里撞车为止。现在默认自动定位开发机在用的实例（与猫耳娘配方表同源）。
            try:
                from cat_girl_recipes_sync import discover_mods_dir
                found = discover_mods_dir(None)
            except Exception:                               # noqa: BLE001 —— 自动定位失败不算错
                found = None
            if found and found.is_dir():
                mods_dir = str(found)
        if not mods_dir:
            print('（没定位到游戏实例 mods/ —— 只与原版互算；用 --mods-dir 指定，'
                  '或 --no-instance 明确关掉）')

    instance: list = []
    if mods_dir:
        print('实例 mods/ = %s' % mods_dir)
        for path in sorted(Path(mods_dir).glob('*.jar')):
            if not path.name.lower().startswith('apocalypse_zombies-'):  # 本模组以开发目录为准
                load_zip(path, tags, instance)

    mod: list = []
    problems: list = []
    n_mod = load_dir(MOD_RECIPES, NS, '本模组', Ingredients(tags), mod, problems)
    for p in problems:
        print('  ✗ %s' % p)

    problems = ['%s 与 %s 相撞' % (a, b) for a, b, _ in report('本模组内部', mod, mod, True)]
    problems += ['%s 与 %s 相撞' % (a, b) for a, b, _ in report('本模组 ↔ 原版', mod, others, True)]
    instance_hits = report('本模组 ↔ 实例模组', mod, instance, args.strict)

    # 本模组的配方引用了不存在的标签 = 这条配料永远匹配不上，配方在游戏里合不出来
    problems += ['%s 引用了不存在的标签' % r['id'] for r in mod
                 if any(ing[0] == 'tag' and ing[2] is None for cells in r['cells'] for c in cells
                        for ing in [c[2]])]
    unknown = unresolved_tags(others) | unresolved_tags(instance)
    if unknown:
        print('  （有 %d 个外家标签展开不了，涉及它们的判定按「可能相撞」算，例如：%s）'
              % (len(unknown), '、'.join(sorted(unknown)[:6])))

    print()
    if problems:
        print('%d 处冲突：' % len(problems))
        for p in problems:
            print('  [x]', p)
        return 1
    tail = '；与实例模组相撞 %d 处（仅提示）' % len(instance_hits) if mods_dir and instance_hits else ''
    print('全部通过：%d 条本模组合成配方，与原版 %d 条 + 实例模组 %d 条合成配方互算无冲突%s'
          % (n_mod, len(others), len(instance), tail))
    return 0

if __name__ == '__main__':
    sys.exit(main())
