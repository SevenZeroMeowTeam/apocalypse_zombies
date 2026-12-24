# -*- coding: utf-8 -*-
"""配方「挡形」报告 —— 找出整合包里两条（或多条）配方抢同一张网格、产物却不同的冲突群。

为什么要它：1.20.1 的 `RecipeManager.getRecipeFor` 是 `findFirst` 跑在 **HashMap 的迭代顺序**上
（`RecipeManager.recipes` 是 `Map<RecipeType, Map<ResourceLocation, Recipe>>`，Guava `newHashMap`），
跟谁先加载、跟资源包顺序都无关。于是同一张网格能被多条配方满足时，**只有第一条有机会被命中**，
其余那几条在生存里等于不存在 —— 配方书 / REI 照常显示，玩家照着摆就是拿不到想要的东西
（或拿到另一件）。这不是显示问题，是数据层面的真冲突。

`check_recipe_collisions.py` 管的是「本模组的配方别撞别人」；这里补的是**外家之间**的那一半：
原版用物品标签（`#minecraft:planks`）写的通用配方，天然会被任何外家「同图案 + 具体物品」的配方抢走，
典型如 `minecraft:bookshelf` 与 Oh The Biomes We've Gone 的 21 个书架 —— 摆白杨木板 + 书，
两边都认，谁被命中看 HashMap 心情。

判定与原版一致（复用 `check_recipe_collisions` 的匹配器）：
  * 有序 ↔ 有序：裁剪空行空列后格点相同、对应格材料集合有交集（正摆 / 镜像各算一次）；
  * 有序 ↔ 无序：无序材料数正好等于图案格数且能一一对上；
  * 无序 ↔ 无序：材料数相同且能全部配对；
  * 产物完全相同（同物品同数量）的算「无害冗余」，不进报告。

用法：
    python tools/check_recipe_shadowing.py                 # 自动定位开发机实例，报告全部冲突群
    python tools/check_recipe_shadowing.py --mods-dir <目录>
    python tools/check_recipe_shadowing.py --top 8         # 每个群列几条
    python tools/check_recipe_shadowing.py --fail          # 有冲突就 exit 1（默认只报告，不拦）

注意：标签展开不了的外家配料按「可能相撞」算（宁可多报）。报告里标 `[标签未展开]` 的那几条
证据不足，真要动手前先在 REI 里复核。
"""
from __future__ import annotations

import argparse
import collections
import json
import sys
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from check_recipe_collisions import (DEFAULT_CLIENT_JAR, DEFAULT_FORGE_JARS, Ingredients,
                                     RECIPE_RE, TAG_RE, classify, collides, result_key)
from cat_girl_recipes_sync import discover_mods_dir

OUR_NS = 'apocalypse_zombies'


def read_tags(zf, tags):
    for name in zf.namelist():
        m = TAG_RE.match(name)
        if not m:
            continue
        try:
            raw = json.loads(zf.read(name).decode('utf-8'))
        except (UnicodeDecodeError, ValueError):
            continue
        mem = raw.get('values') if isinstance(raw, dict) else raw
        if not isinstance(mem, list):
            continue
        ent = tags.setdefault('%s:%s' % (m.group(1), m.group(2)), set())
        for e in mem:
            if isinstance(e, str):
                ent.add(e)
            elif isinstance(e, dict) and isinstance(e.get('id'), str):
                ent.add(e['id'])


def load_recipes(jars, ing, client):
    out = []
    for jar in jars:
        if not jar.is_file():
            continue
        with zipfile.ZipFile(jar) as zf:
            for name in zf.namelist():
                m = RECIPE_RE.match(name)
                if not m:
                    continue
                if jar == client and m.group(1) != 'minecraft':
                    continue
                try:
                    raw = json.loads(zf.read(name).decode('utf-8'))
                    item = classify(raw, ing)
                except Exception:                               # noqa: BLE001 —— 判不了的不进报告
                    continue
                if item is None:
                    continue
                cond = raw.get('conditions')
                cells = [c[2] for ccs in item['cells'] for c in ccs] + item['needs']
                item['id'] = '%s:%s' % (m.group(1), m.group(2))
                item['result'] = result_key(raw)
                item['uncertain'] = any(i[0] == 'tag' and i[2] is None for i in cells)
                item['cond'] = bool(cond)
                out.append(item)
    return out


def bucket_key(r):
    """撞形的必要条件分桶：有序按「裁剪后的格点集合（与它的镜像算同一类）」，无序按材料数。

    镜像也并进来是必须的：`collides` 会拿正摆对镜像摆，只按正摆格点分桶会漏掉「两条互为镜像」
    的那一类冲突（本模组的斧 / 锄与 hcsurvival 的 `_1/_2` 就是这种）。
    """
    if r['shaped']:
        pos = tuple(sorted((c[0], c[1]) for c in r['cells'][0]))
        maxc = max(c for _, c in pos) if pos else 0
        mir = tuple(sorted((row, maxc - col) for row, col in pos))
        return ('S', frozenset({pos, mir}))
    return ('U', len(r['needs']))


def cluster(pairs, ids):
    parent = {i: i for i in ids}

    def find(x):
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    for a, b in pairs:
        ra, rb = find(a), find(b)
        if ra != rb:
            parent[ra] = rb
    groups = collections.defaultdict(list)
    for i in ids:
        groups[find(i)].append(i)
    return list(groups.values())


def main():
    ap = argparse.ArgumentParser(description='整合包配方挡形报告（外家 ↔ 外家）')
    ap.add_argument('--mods-dir', default=None, help='游戏实例 mods/ 目录（默认自动定位）')
    ap.add_argument('--jar', default=str(DEFAULT_CLIENT_JAR), help='原版 client.jar 路径')
    ap.add_argument('--top', type=int, default=6, help='每个冲突群最多列几条（默认 6）')
    ap.add_argument('--fail', action='store_true', help='有冲突即 exit 1')
    a = ap.parse_args()

    mods = Path(a.mods_dir) if a.mods_dir else discover_mods_dir(None)
    client = Path(a.jar) if Path(a.jar).is_file() else DEFAULT_CLIENT_JAR
    if not mods or not mods.is_dir():
        print('找不到游戏实例 mods/：用 --mods-dir 或环境变量 APOCALYPSE_MODS_DIR 指定')
        return 2
    jars = ([DEFAULT_FORGE_JARS[-1]] if DEFAULT_FORGE_JARS else [])
    jars += ([client] if client and client.is_file() else [])
    jars += sorted(p for p in mods.glob('*.jar') if not p.name.lower().startswith('%s-' % OUR_NS))
    tags = {}
    for jar in jars:
        if jar.is_file():
            with zipfile.ZipFile(jar) as zf:
                read_tags(zf, tags)
    ing = Ingredients(tags)
    pool = load_recipes(jars, ing, client)
    print('扫描配方：%d 条（实例 %s，标签 %d 个）' % (len(pool), mods, len(tags)))

    buckets = collections.defaultdict(list)
    for idx, r in enumerate(pool):
        buckets[bucket_key(r)].append(idx)
    pairs = []
    for group in buckets.values():
        for i, x in enumerate(group):
            for y in group[i + 1:]:
                rx, ry = pool[x], pool[y]
                if rx['id'] == ry['id'] or rx['result'] == ry['result']:
                    continue
                if collides(rx, ry):
                    pairs.append((x, y))

    ids = sorted({i for p in pairs for i in p})
    groups = [g for g in cluster(pairs, ids) if len({pool[i]['result'] for i in g}) > 1]
    ns = collections.Counter(pool[i]['id'].split(':')[0] for g in groups for i in g)
    print('挡形冲突群：%d 个，牵住配方 %d 条' % (len(groups), len(ids)))
    print('按命名空间：', ', '.join('%s %d' % (k, v) for k, v in ns.most_common(12)))
    print()
    for g in sorted(groups, key=len, reverse=True):
        rec = [pool[i] for i in g]
        shape = '无序 %d 格' % len(rec[0]['needs']) if not rec[0]['shaped'] else '有序 %d 格' % len(rec[0]['cells'][0])
        print('■ %s ｜ %d 条配方在同一片网格上抢命中（产物 %d 种；群内是「与某条共用网格」的关系，'
              '不必两两相撞）' % (shape, len(rec), len({r['result'] for r in rec})))
        for r in sorted(rec, key=lambda x: x['id'])[:a.top]:
            mark = []
            if r['id'].startswith('%s:' % OUR_NS):
                mark.append('本模组')
            if r['uncertain']:
                mark.append('标签未展开')
            if r['cond']:
                mark.append('有条件')
            print('    %-56s → %-40s %s' % (r['id'], r['result'][0], ' '.join(mark)))
        if len(rec) > a.top:
            print('    …另 %d 条' % (len(rec) - a.top))
        print()
    print('谁被命中取决于 HashMap 迭代顺序，同一台机器固定但不可靠；要根治只能改外家图案，'
          '或让本模组那侧让开（见 check_recipe_collisions.py / CopperGearRecipeCompat）。')
    return 1 if (groups and a.fail) else 0


if __name__ == '__main__':
    sys.exit(main())
