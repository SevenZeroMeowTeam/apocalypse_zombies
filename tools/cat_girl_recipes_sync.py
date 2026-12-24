# -*- coding: utf-8 -*-
"""猫耳娘配方表自动同步器。

把「她在当前整合包里做得出来的所有东西」抽出来，归一化成一张配方表，写进猫耳娘自己的文件：

    art/cat_girl/recipes_all.json          主表（带来源 jar，供审计与 diff）
    art/cat_girl/recipes_summary.md        人看的汇总（按模组 / 类型计数）
    src/main/resources/data/apocalypse_zombies/cat_girl/recipes.json
                                          装机副本（随 mod 打包，运行时读）

数据源（自动发现，不写死实例路径）：
  1. 原版      —— ForgeGradle 缓存里的 client.jar（data/minecraft/recipes/**.json）
  2. 实机模组  —— 自动挑「装了本模组」的游戏实例 mods/（可用 --mods-dir 或环境变量
                  APOCALYPSE_MODS_DIR 指定），每个 jar 的 data/<ns>/recipes/**.json；
                  改成 .jar.disabled 的模组不算
  3. 本模组    —— 开发目录 src/main/resources/data/<ns>/recipes/**.json

只认真正的配方文件：路径必须形如 data/<命名空间>/recipes/*.json。
advancements/recipes/（进度）与 datapacks/bundle/（实验数据包）都会被排除。

**进表的判定**（她只能做「工作台 + 炉子」做得出来的东西，别的都是接不了的单）：
  1. 类型白名单：`crafting_shaped` / `crafting_shapeless` / 四种烧制。切菜板、石切台、
     农夫乐事的锅、研究台、Create 的灌注机这些**机器配方一律不进** —— 要的那台机器
     方块她既造不出来也采不到，留在表里等于让她接做不了的单。
  2. 配方带的 `conditions` 按当前实例判定（`forge:mod_loaded` 查各 jar 的 modId），
     不成立的剔掉 —— 外家模组那些「兼容 Create / 兼容硬核生存」的联动配方就是这么混进来的。
  3. 材料或产物引用了**未安装命名空间**的物品（如 `hcsurvival:short_stick`、`comforts:*`）
     的配方剔掉：生存里永远凑不齐。
  4. 材料里有屏障 / 基岩 / 刷怪笼那类**生存拿不到的技术方块**（外家模组惯用的「假配方」写法）
     的配方剔掉。
  5. 产物不固定（`result` 解析不出来）或材料解析不出来（`?`）的剔掉，别让她猜。

被剔掉的条数与原因写进 `counts.skipped`（汇总 md 里有清单），审计就看它。

用法：
    py tools/cat_girl_recipes_sync.py            # 同步并写文件
    py tools/cat_girl_recipes_sync.py --check    # 只校验「盘上的表是否与游戏一致」，不一致 exit 1
    py tools/cat_girl_recipes_sync.py --quiet
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
import zipfile
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

MASTER = ROOT / 'art' / 'cat_girl' / 'recipes_all.json'
SUMMARY = ROOT / 'art' / 'cat_girl' / 'recipes_summary.md'
SHIPPED = ROOT / 'src' / 'main' / 'resources' / 'data' / 'apocalypse_zombies' / 'cat_girl' / 'recipes.json'
DEV_DATA = ROOT / 'src' / 'main' / 'resources' / 'data'

DEFAULT_CLIENT_JAR = (Path.home() / '.gradle/caches/forge_gradle/minecraft_repo'
                      / 'versions/1.20.1/client.jar')
INSTANCE_ROOTS = (Path('F:/.minecraft/versions'), Path.home() / '.minecraft/versions')


def discover_mods_dir(explicit: str | None = None) -> Path | None:
    """定位当前在用的游戏实例 mods/。

    优先 --mods-dir，其次环境变量 APOCALYPSE_MODS_DIR，否则自动挑「mods/ 里装着本
    模组」的最新实例。以前这里写死 47.4.26 —— 实例一换就一条模组配方都抽不到、
    还把旧表留在盘上（与游戏脱节）；现在找不到实例直接报错，不生成半张表。
    """
    if explicit:
        return Path(explicit)
    env = os.environ.get('APOCALYPSE_MODS_DIR')
    if env:
        return Path(env)
    best = None
    for root in INSTANCE_ROOTS:
        if not root.is_dir():
            continue
        for version in root.iterdir():
            mods = version / 'mods'
            if not mods.is_dir():
                continue
            has_mod = any(mods.glob('apocalypse_zombies-*.jar'))
            key = (has_mod, mods.stat().st_mtime, str(mods))
            if best is None or key > best[0]:
                best = (key, mods)
    return best[1] if best else None

# data/<ns>/recipes/<任意层级>.json，且 <ns> 不能是 advancements/datapacks 这类伪命名空间
RECIPE_RE = re.compile(r'^data/([^/]+)/recipes/(.+)\.json$')
BAD_NS = {'advancements', 'datapacks'}

MAX_INGREDIENTS = 12  # 超过这个数只记前 12 个 + 省略号（防爆表）

# 她做得出来的只有「工作台合成」和「炉子烧制」两类。其余配方要的是机器方块
# （切菜板 / 石切台 / 农夫乐事的锅 / 研究台 / Create 灌注机……），她既造不出
# 那台机器也采不到，留在表里就是让她接一单做不出来的活。
CRAFT_TYPES = {'minecraft:crafting_shaped', 'minecraft:crafting_shapeless'}
COOK_TYPES = {'minecraft:smelting', 'minecraft:blasting',
              'minecraft:smoking', 'minecraft:campfire_cooking'}
KEPT_TYPES = CRAFT_TYPES | COOK_TYPES

# 生存里根本拿不到的技术方块 / 创造物品。外家模组（硬核生存那类）禁用配方时惯用
# 「1 个屏障」当材料，摆上真材料也永远没有产物；这些配方不进她的表。
UNCOLLECTABLE = {
    'minecraft:barrier', 'minecraft:bedrock', 'minecraft:command_block',
    'minecraft:chain_command_block', 'minecraft:repeating_command_block',
    'minecraft:structure_block', 'minecraft:structure_void', 'minecraft:jigsaw',
    'minecraft:light', 'minecraft:spawner', 'minecraft:end_portal',
    'minecraft:end_portal_frame', 'minecraft:fire', 'minecraft:soul_fire',
    'minecraft:lava', 'minecraft:water', 'minecraft:frosted_ice',
    'minecraft:infested_stone', 'minecraft:infested_cobblestone',
    'minecraft:infested_deepslate', 'minecraft:glowing_obsstone',
    'minecraft:budding_amethyst', 'minecraft:creaking_heart',
    'minecraft:debug_stick', 'minecraft:knowledge_book',
}

# jar 里 META-INF/mods.toml 的 modId（conditions 判 mod_loaded 要用真 modid，不是命名空间）
MODID_RE = re.compile(r'modId\s*=\s*"([^"]+)"')


def _entry_refs(entry: dict):
    """把归一化后的材料串与产物拆成 (物品 id, 命名空间) 两个集合。

    只用整串去判会误伤：`minecraft:fire` 是 `minecraft:fire_charge` 的子串，
    一条正常配方会被当成「用了拿不到的方块」。所以先按 xN 后缀与 [A|B] 分支拆开，
    再逐段精确比对。
    """
    items = set()
    ns = set()
    parts = []
    for token in list(entry['in']) + [entry['out']]:
        parts += token.replace('[', ' ').replace(']', ' ').split()
    for part in parts:
        part = part.strip()
        if not part or part == '?':
            continue
        if part.startswith('#'):
            m = re.match(r'^#([a-z0-9_.-]+):', part)
            if m:
                ns.add(m.group(1))
            continue
        if part.startswith('fluid:'):
            m = re.match(r'^fluid:([a-z0-9_.-]+):', part)
            if m:
                ns.add(m.group(1))
            continue
        m = re.match(r'^([a-z0-9_.-]+):([a-z0-9_./-]+?)(?:x([0-9]+))?$', part)
        if not m:
            continue
        items.add('%s:%s' % (m.group(1), m.group(2)))
        ns.add(m.group(1))
    return items, ns


def condition_ok(raw, modids: set) -> bool:
    """按当前实例判定配方的 forge 条件；认不得的条件类型一律放行（看不懂就别剔）。"""
    conds = raw.get('conditions')
    if not isinstance(conds, list):
        return True
    return all(_one_ok(c, modids) for c in conds)


def _one_ok(cond, modids: set) -> bool:
    if not isinstance(cond, dict):
        return True
    ctype = str(cond.get('type', ''))
    if ctype == 'forge:mod_loaded':
        return str(cond.get('modid')) in modids
    if ctype == 'forge:not':
        return not _one_ok(cond.get('value'), modids)
    if ctype == 'forge:and':
        return all(_one_ok(c, modids) for c in cond.get('values', []))
    if ctype == 'forge:or':
        return any(_one_ok(c, modids) for c in cond.get('values', []))
    if ctype in ('forge:always', 'forge:true'):
        return True
    if ctype in ('forge:never', 'forge:false'):
        return False
    # item_exists / tag_empty 之类要真注册表，静态判不了 —— 保守放行，
    # 引用了未安装命名空间的材料会被后面的命名空间判定兜住。
    return True


def harvest(raw, recipe_id: str, source: str, out: list, stats: dict,
            namespaces: set, modids: set) -> bool:
    """一条原始配方 → 要么进表（写进 out，返回 True），要么被记名剔掉。"""
    rtype = str(raw.get('type', '?'))
    if rtype not in KEPT_TYPES:
        stats['type'][rtype] += 1
        return False
    if not condition_ok(raw, modids):
        stats['conditions'][source] += 1
        return False
    entry = normalize(recipe_id, source, raw)
    if entry['out'].startswith('?'):
        stats['no_output'][rtype] += 1
        return False
    items, refs = _entry_refs(entry)
    unknown = {ns for ns in refs if ns not in namespaces}
    if unknown:
        stats['unknown_namespace'][source] += 1
        stats['unknown_items'].update(sorted(unknown))
        return False
    blocked = items & UNCOLLECTABLE
    if blocked:
        stats['uncollectable'][source] += 1
        stats['uncollectable_items'].update(sorted(blocked))
        return False
    if '?' in entry['in']:
        stats['unparsed'][rtype] += 1
        return False
    out.append(entry)
    return True


def _norm_ingredient(node) -> str:
    """把配方里的一个材料写成紧凑字符串：物品 id、#标签 id，或 [A|B] 二选一。"""
    if node is None:
        return '?'
    if isinstance(node, str):
        return node
    if isinstance(node, list):
        inner = [_norm_ingredient(x) for x in node]
        return inner[0] if len(inner) == 1 else '[' + '|'.join(inner) + ']'
    if isinstance(node, dict):
        if 'item' in node:
            return str(node['item'])
        if 'tag' in node:
            return '#' + str(node['tag'])
        if 'items' in node:  # 1.21 风格，顺手兼容
            return '[' + '|'.join(str(x) for x in node['items']) + ']'
        if 'ingredient' in node:
            return _norm_ingredient(node['ingredient'])
        if 'fluidTag' in node:      # Create / 农夫乐事那类机器配方的流体料
            return '#' + str(node['fluidTag'])
        if 'fluid' in node:
            return 'fluid:' + str(node['fluid'])
        return '?'
    return '?'


def _norm_result(node) -> str:
    """结果：'item xN'（原版的 result 可能是字符串、可能是 {item,count}）。"""
    if node is None:
        return '?'
    if isinstance(node, str):
        return node
    if isinstance(node, dict):
        item = node.get('item') or node.get('id') or node.get('result')
        if isinstance(item, dict):
            item = item.get('item') or item.get('id')
        if item is None:
            return '?'
        count = node.get('count', 1)
        try:
            count = int(count)
        except (TypeError, ValueError):
            count = 1
        return '%s x%d' % (item, count) if count > 1 else str(item)
    return '?'


def normalize(recipe_id: str, source: str, raw: dict) -> dict:
    """把一条配方压成 {id, src, type, out, in} —— 足够她判断「做不做得出来、要什么」。"""
    rtype = str(raw.get('type', '?'))
    out = _norm_result(raw.get('result'))

    ing: list[str] = []
    if 'key' in raw and isinstance(raw['key'], dict):
        seen = []
        for k in sorted(raw['key']):
            v = _norm_ingredient(raw['key'][k])
            if v not in seen:
                seen.append(v)
        ing = seen
        # 有 pattern 的话补上数量印象（同样的材料出现几次）
        pattern = raw.get('pattern')
        if isinstance(pattern, list):
            counts = Counter(''.join(str(r) for r in pattern))
            ing = []
            for k in sorted(raw['key']):
                n = counts.get(k, 0)
                ing.append(_norm_ingredient(raw['key'][k]) + ('x%d' % n if n > 1 else ''))
    elif 'ingredients' in raw and isinstance(raw['ingredients'], list):
        ing = [_norm_ingredient(x) for x in raw['ingredients']]
    else:
        for field in ('ingredient', 'template', 'base', 'addition', 'input', 'inputs'):
            if field in raw:
                v = raw[field]
                if isinstance(v, list) and field == 'inputs':
                    ing.extend(_norm_ingredient(x) for x in v)
                else:
                    ing.append(_norm_ingredient(v))

    if len(ing) > MAX_INGREDIENTS:
        ing = ing[:MAX_INGREDIENTS] + ['…']

    return {'id': recipe_id, 'src': source, 'type': rtype, 'out': out, 'in': ing}


def collect_from_zip(path: Path, source: str, out: list, ctx: dict) -> int:
    n = 0
    try:
        with zipfile.ZipFile(path) as z:
            for name in z.namelist():
                m = RECIPE_RE.match(name)
                if not m or m.group(1) in BAD_NS:
                    continue
                try:
                    raw = json.loads(z.read(name).decode('utf-8'))
                except Exception:
                    continue
                if not isinstance(raw, dict):
                    continue
                if harvest(raw, '%s:%s' % (m.group(1), m.group(2)), source, out,
                           ctx['stats'], ctx['namespaces'], ctx['modids']):
                    n += 1
    except zipfile.BadZipFile:
        pass
    return n


def collect_from_dir(base: Path, source: str, out: list, ctx: dict) -> int:
    n = 0
    if not base.is_dir():
        return 0
    for f in sorted(base.rglob('*.json')):
        # base 是 .../resources/data，往上退一层才是 resources —— 这样 rel 形如
        # data/<ns>/recipes/x.json。多退一层会把整条路径判成不匹配（本模组配方全漏）。
        rel = f.relative_to(base.parent).as_posix()  # → data/<ns>/recipes/...
        m = RECIPE_RE.match(rel)
        if not m or m.group(1) in BAD_NS:
            continue
        try:
            raw = json.loads(f.read_text(encoding='utf-8'))
        except Exception:
            continue
        if not isinstance(raw, dict):
            continue
        if harvest(raw, '%s:%s' % (m.group(1), m.group(2)), source, out,
                   ctx['stats'], ctx['namespaces'], ctx['modids']):
            n += 1
    return n


def discover_refs(client_jar: Path, mods_dir: Path, dev_data: Path):
    """当前实例真正装了哪些东西：命名空间（材料引用查它）+ modId（conditions 查它）。

    命名空间取 jar 里 data/ 与 assets/ 下的目录名，modId 取 META-INF/mods.toml。
    两者不完全等价（一个 jar 可能注册多个 modId / 命名空间），各查各的那一份。
    """
    namespaces = {'minecraft', 'forge', 'neoforge', 'c'}
    modids = {'minecraft', 'forge', 'neoforge', 'apocalypse_zombies'}
    jars = [client_jar]
    if mods_dir.is_dir():
        jars += sorted(p for p in mods_dir.glob('*.jar')
                       if not p.name.lower().startswith('apocalypse_zombies-'))
    for jar in jars:
        if not jar.is_file():
            continue
        try:
            with zipfile.ZipFile(jar) as z:
                names = z.namelist()
                for name in names:
                    m = re.match(r'^(?:data|assets)/([^/]+)/', name)
                    if m:
                        namespaces.add(m.group(1))
                for name in names:
                    if name != 'META-INF/mods.toml':
                        continue
                    try:
                        modids.update(MODID_RE.findall(z.read(name).decode('utf-8', 'replace')))
                    except Exception:
                        pass
        except (zipfile.BadZipFile, OSError):
            continue
    if dev_data.is_dir():
        for d in dev_data.iterdir():
            if d.is_dir():
                namespaces.add(d.name)
    return namespaces, modids


def build(client_jar: Path, mods_dir: Path, dev_data: Path):
    namespaces, modids = discover_refs(client_jar, mods_dir, dev_data)
    stats = {k: Counter() for k in ('type', 'conditions', 'unknown_namespace',
                                    'unknown_items', 'uncollectable',
                                    'uncollectable_items', 'no_output', 'unparsed')}
    ctx = {'stats': stats, 'namespaces': namespaces, 'modids': modids}
    recipes: list[dict] = []
    per_source: dict[str, int] = {}

    if client_jar.is_file():
        per_source['minecraft (client.jar)'] = collect_from_zip(client_jar, 'minecraft', recipes, ctx)
    for jar in sorted(mods_dir.glob('*.jar')) if mods_dir.is_dir() else []:
        if jar.name.lower().startswith('apocalypse_zombies-'):
            # 本模组以开发目录为准：实例里那份可能还是旧版本，先到会顶掉新配方
            continue
        c = collect_from_zip(jar, jar.name, recipes, ctx)
        if c:
            per_source[jar.name] = c
    c = collect_from_dir(dev_data, 'apocalypse_zombies (dev)', recipes, ctx)
    if c:
        per_source['apocalypse_zombies (dev)'] = c

    # 同名 id 去重：先到的赢（原版 → 模组按文件名序），并把冲突记下来
    seen: dict[str, dict] = {}
    dupes: list[str] = []
    for r in recipes:
        if r['id'] in seen:
            dupes.append(r['id'])
            continue
        seen[r['id']] = r
    table = [seen[k] for k in sorted(seen)]

    by_ns = Counter(r['id'].split(':')[0] for r in table)
    by_type = Counter(r['type'] for r in table)
    digest = hashlib.sha256(
        '\n'.join('%s|%s|%s|%s' % (r['id'], r['type'], r['out'], ','.join(r['in'])) for r in table)
        .encode('utf-8')).hexdigest()[:16]

    payload = {
        'schema': 1,
        'game_version': '1.20.1',
        'generated_by': 'tools/cat_girl_recipes_sync.py',
        'digest': digest,
        'sources': {
            'vanilla': str(client_jar),
            'instance_mods': str(mods_dir),
            'dev': str(dev_data),
        },
        'counts': {
            'total': len(table),
            'per_source': dict(sorted(per_source.items())),
            'by_namespace': dict(sorted(by_ns.items())),
            'by_type': dict(sorted(by_type.items())),
            'duplicate_ids': sorted(set(dupes)),
            'skipped': {
                'not_workbench_or_furnace': sum(stats['type'].values()),
                'conditions_unsatisfied': sum(stats['conditions'].values()),
                'uninstalled_namespace': sum(stats['unknown_namespace'].values()),
                'uncollectable_ingredient': sum(stats['uncollectable'].values()),
                'no_fixed_output': sum(stats['no_output'].values()),
                'unparsed_ingredient': sum(stats['unparsed'].values()),
                'by_type': dict(stats['type'].most_common(40)),
                'uninstalled_refs': dict(stats['unknown_items'].most_common(40)),
                'uncollectable_refs': dict(stats['uncollectable_items'].most_common(20)),
            },
        },
        'recipes': table,
    }
    return payload


def write_summary(payload: dict) -> None:
    c = payload['counts']
    lines = [
        '# 猫耳娘配方表（自动同步）',
        '',
        '> 由 `py tools/cat_girl_recipes_sync.py` 生成，**不要手改**。',
        '> 数据源：原版 client.jar + 游戏实例 `mods/` 全部 jar + 本模组开发目录。',
        '',
        '- 配方总数：**%d**' % c['total'],
        '- 内容指纹：`%s`（表变了它一定变；`--check` 靠它判「是否需要重新同步」）' % payload['digest'],
        '- 游戏版本：%s' % payload['game_version'],
        '',
        '## 按来源',
        '',
        '| 来源 | 配方数 |',
        '|---|---|',
    ]
    for k, v in c['per_source'].items():
        lines.append('| `%s` | %d |' % (k, v))
    lines += ['', '## 按命名空间（前 30）', '', '| 命名空间 | 配方数 |', '|---|---|']
    for k, v in sorted(c['by_namespace'].items(), key=lambda kv: -kv[1])[:30]:
        lines.append('| `%s` | %d |' % (k, v))
    lines += ['', '## 按配方类型', '', '| 类型 | 数量 |', '|---|---|']
    for k, v in sorted(c['by_type'].items(), key=lambda kv: -kv[1]):
        lines.append('| `%s` | %d |' % (k, v))
    if c['duplicate_ids']:
        lines += ['', '## 重名 id（多个模组抢同一个 id，先到先得）', '']
        lines += ['- `%s`' % x for x in c['duplicate_ids'][:40]]
    s = c.get('skipped', {})
    lines += [
        '',
        '## 剔掉的条目（她做不了，所以不进表）',
        '',
        '| 原因 | 条数 |',
        '|---|---|',
        '| 要机器方块（切菜板 / 石切台 / 锅 / 研究台 / 灌注机…） | %d |' % s.get('not_workbench_or_furnace', 0),
        '| 配方条件在当前实例不成立（`mod_loaded` 未安装） | %d |' % s.get('conditions_unsatisfied', 0),
        '| 材料 / 产物引用未安装模组的物品 | %d |' % s.get('uninstalled_namespace', 0),
        '| 材料是生存拿不到的技术方块（屏障 / 基岩…） | %d |' % s.get('uncollectable_ingredient', 0),
        '| 产物不固定（修复 / 染色 / 复制那类特殊配方） | %d |' % s.get('no_fixed_output', 0),
        '| 材料解析不出来 | %d |' % s.get('unparsed_ingredient', 0),
        '',
    ]
    if s.get('by_type'):
        lines += ['被剔的机器配方类型（前 12）：' + ', '.join(
            '`%s`×%d' % (k, v) for k, v in list(s['by_type'].items())[:12]), '']
    if s.get('uninstalled_refs'):
        lines += ['引用了未安装命名空间（前 12）：' + ', '.join(
            '`%s`×%d' % (k, v) for k, v in list(s['uninstalled_refs'].items())[:12]), '']
        lines.append('')
    if s.get('uncollectable_refs'):
        lines += ['命中生存拿不到的技术方块：' + ', '.join(
            '`%s`×%d' % (k, v) for k, v in s['uncollectable_refs'].items()) , '']
    lines.append('')
    SUMMARY.parent.mkdir(parents=True, exist_ok=True)
    SUMMARY.write_text('\n'.join(lines), encoding='utf-8')


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument('--check', action='store_true', help='只校验盘上的表是否与当前游戏一致')
    ap.add_argument('--quiet', action='store_true')
    ap.add_argument('--client-jar', default=None, help='原版 client.jar（默认 ForgeGradle 缓存）')
    ap.add_argument('--mods-dir', default=None, help='游戏实例 mods/（默认自动发现）')
    a = ap.parse_args()

    client_jar = Path(a.client_jar) if a.client_jar else DEFAULT_CLIENT_JAR
    mods_dir = discover_mods_dir(a.mods_dir)
    if not client_jar.is_file():
        print('找不到原版 client.jar：%s（用 --client-jar 指定）' % client_jar, file=sys.stderr)
        return 1
    if mods_dir is None or not mods_dir.is_dir():
        print('找不到游戏实例 mods/：用 --mods-dir 或环境变量 APOCALYPSE_MODS_DIR 指定',
              file=sys.stderr)
        return 1
    if not a.quiet:
        print('数据源：client.jar = %s' % client_jar)
        print('        mods      = %s' % mods_dir)

    payload = build(client_jar, mods_dir, DEV_DATA)
    text = json.dumps(payload, ensure_ascii=False, indent=1, sort_keys=False) + '\n'

    if a.check:
        if not MASTER.is_file():
            print('配方表不存在，先跑一次同步'); return 1
        old = json.loads(MASTER.read_text(encoding='utf-8'))
        if old.get('digest') == payload['digest']:
            print('配方表已与游戏一致（%d 条，指纹 %s）' % (payload['counts']['total'], payload['digest']))
            return 0
        o = {r['id'] for r in old.get('recipes', [])}
        n = {r['id'] for r in payload['recipes']}
        print('配方表过期：新增 %d，移除 %d（旧指纹 %s → 新指纹 %s）'
              % (len(n - o), len(o - n), old.get('digest'), payload['digest']))
        return 1

    MASTER.parent.mkdir(parents=True, exist_ok=True)
    old_digest = None
    if MASTER.is_file():
        try:
            old_digest = json.loads(MASTER.read_text(encoding='utf-8')).get('digest')
        except Exception:
            old_digest = None
    MASTER.write_text(text, encoding='utf-8')
    SHIPPED.parent.mkdir(parents=True, exist_ok=True)
    SHIPPED.write_text(text, encoding='utf-8')
    write_summary(payload)

    if not a.quiet:
        c = payload['counts']
        print('配方表同步完成：%d 条（原版 %d + 模组 %d + 本模组 %d），指纹 %s %s'
              % (c['total'],
                 c['per_source'].get('minecraft (client.jar)', 0),
                 sum(v for k, v in c['per_source'].items() if k.endswith('.jar')),
                 c['per_source'].get('apocalypse_zombies (dev)', 0),
                 payload['digest'],
                 '(与上次相同，无变化)' if old_digest == payload['digest'] else '(较上次有变化，已更新)'))
        s = c['skipped']
        print('  剔掉 %d 条做不了的：机器配方 %d / 未安装模组物品 %d / 条件不成立 %d / '
              '技术方块 %d / 产物不固定 %d / 解析不出 %d'
              % (s['not_workbench_or_furnace'] + s['uninstalled_namespace'] + s['conditions_unsatisfied']
                 + s['uncollectable_ingredient'] + s['no_fixed_output'] + s['unparsed_ingredient'],
                 s['not_workbench_or_furnace'], s['uninstalled_namespace'], s['conditions_unsatisfied'],
                 s['uncollectable_ingredient'], s['no_fixed_output'], s['unparsed_ingredient']))
        print('  主表   %s' % MASTER.relative_to(ROOT))
        print('  装机表 %s' % SHIPPED.relative_to(ROOT))
        print('  汇总   %s' % SUMMARY.relative_to(ROOT))
        print('  有配方的模组（前 12）：')
        mods = [(k, v) for k, v in c['per_source'].items() if k.endswith('.jar')]
        for k, v in sorted(mods, key=lambda kv: -kv[1])[:12]:
            print('    %-46s %4d' % (k[:46], v))
    return 0


if __name__ == '__main__':
    sys.exit(main())
