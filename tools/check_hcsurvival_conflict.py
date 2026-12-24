# -*- coding: utf-8 -*-
"""铜装备「同形配方」冲突门禁 —— 验证 CopperGearRecipeCompat 的判定规则真的拦得住硬核生存那套。

为什么需要它：`[硬核生存] hcsurvival` 用**同一套原版图案 + 同一材料（minecraft:copper_ingot）**
注册了同名的九件铜装备。1.20.1 的 `RecipeManager.getRecipeFor` 是 findFirst（HashMap 顺序），
两条会命中同一批网格的配方里只有一条能被合成台用到，另一条等于不存在 —— 玩家摆对图案可能拿到
硬核生存那件，也可能什么都拿不到。本模组的修法是运行期把「与本模组铜装备配方**抢同一批网格**、
产物却不是本模组」的配方剔掉（`com/apocalypse_zombies/compat/CopperGearRecipeCompat.java`）。

这个门禁做的是**同一套判定规则的离线复刻**：
  * 逐格材料集合：`{"item": …}` / `{"tag": …}` / 数组简写都归一成「这一格能接受的物品 id 集合」；
    1.2.2 起另有一组「短木棍版」条件配方（`copper_*_short_stick.json`，图案相同、手柄换成
    `hcsurvival:short_stick`、挂 `forge:mod_loaded:hcsurvival`），本门禁会一并核对它们的图案与条件；
  * 两条配方「抢同一批网格」⟺ 类型 / 尺寸相同、逐格材料集合**两两有交集**；shaped 源版 matches
    对同一个图案会同时试正摆与镜像摆，所以连镜像摆法也要比一遍；
  * **只有产物同名的才剔**：外家配方的产物物品注册名 `path` 必须落在那九件里（`<某mod>:copper_helmet`
    这种），同形但产物不同的一律保留 —— 删了就等于替整合包做主，把别人的东西变成做不出来。

六条断言：
  1. 本模组 11 张铜装备配方（9 件 + 斧/锄镜像）都读得出来，其中 7 张带手柄槽；另有 5 张
     `copper_*_short_stick` 条件配方 —— 断言 5 / 6 的指纹表把这 16 张一起算；
  2. hcsurvival 的 11 张铜装备配方**每一条**都与本模组某条配方抢同一批网格（= 运行期会被剔除）；
  3. 本模组的 canonical 与镜像变体互为竞争者（说明判定不是退化的空集）；
  4. 判定**有边界**：抽 hcsurvival 的非铜装备配方（晾肉架 / 绷带 / 粗制火把…）验证它们一条都不抢；
  5. **全实例扫描**（原版 + 实例里每个 jar 的全部 shaped/shapeless 配方）：当前实例（hcsurvival 禁用中）
     运行期剔 0 条，且没有任何外家配方与本模组铜装备「同形但产物不同」；
  6. 把 `*.jar.disabled` 也算进来（= hcsurvival 重新启用）：剔的必须**正好**是它那 11 条同名铜装备，
     别家一条都不许动。

判定规则改动而这里没跟着改 → 至少一条断言会红。

用法：
    python tools/check_hcsurvival_conflict.py            # 默认去开发机实例里找 hcsurvival 的 jar
    python tools/check_hcsurvival_conflict.py --jar <path>
    （jar 找不到时退回内置兜底表 —— 该表 2026-10-16 从 hcsurvival-0.19.2 逐条读出，仅供离线兜底）
"""
import argparse
import json
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MOD_RECIPES = ROOT / 'src' / 'main' / 'resources' / 'data' / 'apocalypse_zombies' / 'recipes'
DEV_MODS = Path('F:/.minecraft/versions/1.20.1-Forge_47.4.27/mods')

#: 本模组的铜装备（canonical + 镜像变体），与 CopperGearRecipeCompat.COPPER_GEAR 同名
OURS = ['copper_sword', 'copper_pickaxe', 'copper_axe', 'copper_hoe', 'copper_shovel',
        'copper_helmet', 'copper_chestplate', 'copper_leggings', 'copper_boots',
        'copper_axe_mirror', 'copper_hoe_mirror']

#: hcsurvival 的铜装备配方（11 张：9 件 + 斧/锄的 _1/_2 两摆）
HCS_RECIPES = ['copper_axe_1', 'copper_axe_2', 'copper_boots', 'copper_chestplate',
               'copper_helmet', 'copper_hoe_1', 'copper_hoe_2', 'copper_leggings',
               'copper_pickaxe', 'copper_shovel', 'copper_sword']

#: 不该被规则碰到的外家配方（抽样；任意一张判为竞争者都说明判定越界了）
HCS_UNTOUCHED = ['drying_rack', 'bandage_1', 'crude_torch', 'fiber_string_1']

MATERIAL = 'minecraft:copper_ingot'
STICK = 'minecraft:stick'

#: 离线兜底：2026-10-16 从 hcsurvival-0.19.2 的 data/hcsurvival/recipes/*.json 读出（X=铜锭 S=木棍）
FALLBACK_HCS = {
    'copper_axe_1': ['XX', 'XS', ' S'],
    'copper_axe_2': ['XX', 'SX', 'S '],
    'copper_boots': ['X X', 'X X'],
    'copper_chestplate': ['X X', 'XXX', 'XXX'],
    'copper_helmet': ['XXX', 'X X'],
    'copper_hoe_1': ['XX', ' S', ' S'],
    'copper_hoe_2': ['XX', 'S ', 'S '],
    'copper_leggings': ['XXX', 'X X', 'X X'],
    'copper_pickaxe': ['XXX', ' S ', ' S '],
    'copper_shovel': ['X', 'S', 'S'],
    'copper_sword': ['X', 'X', 'S'],
}

problems = []
notes = []


def ok(msg):
    notes.append(msg)


def bad(msg):
    problems.append(msg)


def cell_items(val, handle_values):
    """一个 key 值 → 这一格能接受的物品 id 集合；认不出来返回 None。

    `handle_values` 保留为空参数位（早前的手柄标签方案已废弃：1.20.1 的原版 TagLoader 遇到标签里
    引用不存在的物品会把整条标签丢掉，没装硬核生存的玩家会连带丢掉全部铜工具配方 —— 现在改用
    `copper_*_short_stick.json` 那组「短木棍版」条件配方）。
    """
    if isinstance(val, dict):
        if 'item' in val and isinstance(val['item'], str):
            return [val['item']]
        return None                                       # tag / 别的写法：判定不覆盖，返回 None 让人肉看
    if isinstance(val, list) and all(isinstance(v, str) for v in val):
        return list(val)                                  # 数组简写
    return None


def cells_of(recipe, handle_values):
    """shaped 配方 → (高, 宽, [逐格物品集合])；不是 shaped / 材料认不出来返回 None。"""
    if not isinstance(recipe, dict) or recipe.get('type') != 'minecraft:crafting_shaped':
        return None
    role = {}
    for sym, val in (recipe.get('key') or {}).items():
        items = cell_items(val, handle_values)
        if items is None:
            return None
        role[sym] = frozenset(items)
    rows = [r for r in (recipe.get('pattern') or [])]
    if not rows:
        return None
    width = max(len(r) for r in rows)
    cells = []
    for r in rows:
        for ch in r.ljust(width):
            cells.append(frozenset() if ch == ' ' else role.get(ch, frozenset({'?'})))
    return (len(rows), width, cells)


def rows_of_symbols(rows, handle_values):
    """兜底表（X=铜锭 S=木棍）→ 同一套 (高, 宽, cells) 结构。"""
    width = max(len(r) for r in rows)
    cells = []
    for r in rows:
        for ch in r.ljust(width):
            if ch == ' ':
                cells.append(frozenset())
            elif ch == 'X':
                cells.append(frozenset({MATERIAL}))
            elif ch == 'S':
                cells.append(frozenset({STICK}))
            else:
                return None
    return (len(rows), width, cells)


def overlap(a, b, mirror):
    """逐格（可选镜像）比集合：两边都空 = 一致；一边空一边有 = 不一致；都有则要求有交集。

    注意 `frozenset().isdisjoint(frozenset())` 是 True（空集与任何集合都"不相交"），
    所以空槽必须单独判 —— 否则头盔 / 胸甲这类带空格的图案会被整条判成"不抢同一批网格"。
    """
    height, width, ca = a
    _, _, cb = b
    for row in range(height):
        for col in range(width):
            # 镜像只作用在 a 一侧：拿 a 的镜像摆法去对 b 的正摆法
            i = row * width + (width - 1 - col if mirror else col)
            j = row * width + col
            x, y = ca[i], cb[j]
            if len(x) == 0 or len(y) == 0:
                if len(x) != len(y):
                    return False
                continue
            if x.isdisjoint(y):
                return False
    return True


def competes(a, b):
    """两条配方是否抢同一批网格：尺寸相同 + 逐格有交集（正摆或镜像摆）。"""
    if a is None or b is None or a[0] != b[0] or a[1] != b[1]:
        return False
    if a[0] == 0:
        # 无序配方：`overlap` 的行循环根本不会跑（height=0），空转一圈就返回 True —— 全实例扫描
        # 会把每一条无序配方都算成竞争者。这里单独逐位比（两边都已按集合排序）。
        for x, y in zip(a[2], b[2]):
            if not x or not y:
                if bool(x) != bool(y):
                    return False
            elif x.isdisjoint(y):
                return False
        return True
    return overlap(a, b, False) or overlap(a, b, True)


# ------------------------------------------------- 全实例扫描（复刻运行期的剔除集合）

GEAR_PATHS = set(OURS) - {'copper_axe_mirror', 'copper_hoe_mirror'}


def jar_cells(raw, ing):
    """配方 JSON → Java `competes` 用的 (高, 宽, [逐格物品集合])；判不了的返回 None。

    空格与「展开不了的标签」在 1.20.1 运行期都是 `Ingredient.EMPTY`（`getItems()` 空数组）
    → Java 侧当空集合，这里一并给空集合，并把这条记进 `uncertain`。
    """
    from check_recipe_collisions import classify, normalize_cells
    try:
        item = classify(raw, ing)
    except Exception:                                       # noqa: BLE001 —— 外家怪写法：判不了就不碰
        return None
    if item is None:
        return None
    out = {'uncertain': False}
    if item['shaped']:
        pairs = normalize_cells(list(item['cells'][0]))     # 只取正摆，镜像交给 overlap
        if not pairs:
            return None
        height = max(p[0] for p in pairs) + 1
        width = max(p[1] for p in pairs) + 1
        cells = [set() for _ in range(height * width)]
        for r, c, i in pairs:
            if i[2] is None:
                out['uncertain'] = True
            else:
                cells[r * width + c] = set(i[2])
        out['grid'] = (height, width, cells)
    else:
        cells = []
        for i in item['needs']:
            if i[2] is None:
                out['uncertain'] = True
                cells.append(set())
            else:
                cells.append(set(i[2]))
        cells.sort(key=lambda s: sorted(s))                 # shapeless 与顺序无关
        out['grid'] = (0, len(cells), cells)
    return out


def shape_of(path, ing):
    """本模组开发目录里的配方 JSON → 同一个结构（铜装备都是 shaped，这里不认别的）。"""
    raw = json.loads(path.read_text(encoding='utf-8'))
    got = jar_cells(raw, ing)
    return None if got is None else (got['grid'], raw)


def load_pool(jars, ing):
    """把一批 jar 的 shaped/shapeless 配方铺成 [(id, 产物 id, grid, uncertain)]。"""
    from check_recipe_collisions import RECIPE_RE, result_key
    out = []
    for jar in jars:
        try:
            zf = zipfile.ZipFile(jar)
        except (OSError, zipfile.BadZipFile):
            continue
        with zf:
            for name in zf.namelist():
                m = RECIPE_RE.match(name)
                if not m:
                    continue
                try:
                    raw = json.loads(zf.read(name).decode('utf-8'))
                except Exception:                           # noqa: BLE001
                    continue
                got = jar_cells(raw, ing)
                if got is None:
                    continue
                out.append(('%s:%s' % (m.group(1), m.group(2)), result_key(raw)[0],
                            got['grid'], got['uncertain']))
    return out


def instance_scan(mods_dir, client_jar, dev_recipes, include_disabled=False):
    """离线复刻 `CopperGearRecipeCompat` 的判定，扫全实例：返回 (剔同名, 撞不同名, 指纹数, 扫描总数)。"""
    from check_recipe_collisions import (DEFAULT_FORGE_JARS, Ingredients, read_tag_entries)
    jars = ([DEFAULT_FORGE_JARS[-1]] if DEFAULT_FORGE_JARS else [])
    if client_jar and client_jar.is_file():
        jars.append(client_jar)
    active = sorted(p for p in mods_dir.glob('*.jar')) if mods_dir.is_dir() else []
    jars += [p for p in active if not p.name.lower().startswith('apocalypse_zombies-')]
    if include_disabled:
        jars += sorted(p for p in mods_dir.glob('*.jar.disabled'))
    tags = {}
    for jar in jars:
        try:
            with zipfile.ZipFile(jar) as zf:
                read_tag_entries(zf, tags)
        except (OSError, zipfile.BadZipFile):
            continue
    ing = Ingredients(tags)

    ours = []
    for path in sorted(dev_recipes.glob('*.json')):
        got = shape_of(path, ing)
        if got is None:
            continue
        item = str((got[1].get('result') or {}).get('item', '?'))
        if item.split(':')[-1] not in GEAR_PATHS:
            continue
        ours.append(('apocalypse_zombies:%s' % path.stem, item, got[0]))

    dropped, collide, pool = [], [], load_pool(jars, ing)
    for rid, out, grid, unc in pool:
        path = out.split(':')[-1]
        if rid.startswith('apocalypse_zombies:') and path in GEAR_PATHS:
            continue                                    # 自己的配方永远留着
        same_name = [g for (r, o, g) in ours if o.split(':')[-1] == path]
        if same_name and any(competes(grid, g) for g in same_name):
            dropped.append((rid, out, unc))
        elif any(competes(grid, g) for (_, _, g) in ours):
            collide.append((rid, out, unc))
    return dropped, collide, len(ours), len(pool)


def load_hcs(jar, handle_values):
    """从 hcsurvival 的 jar 里读铜装备与抽样配方；读不到返回 None（调用方退回内置表）。"""
    try:
        with zipfile.ZipFile(jar) as zf:
            def read(name):
                return json.loads(zf.read('data/hcsurvival/recipes/%s.json' % name))
            gear = {name: cells_of(read(name), handle_values) for name in HCS_RECIPES}
            other = {name: cells_of(read(name), handle_values) for name in HCS_UNTOUCHED}
            return gear, other
    except Exception as e:                                    # noqa: BLE001
        print('（读不到 hcsurvival jar：%s —— 退回内置表）' % e)
        return None


def main():
    ap = argparse.ArgumentParser(description='铜装备同形配方冲突门禁')
    ap.add_argument('--jar', default=None, help='hcsurvival 的 jar 路径（默认自动找开发机实例）')
    args = ap.parse_args()

    handle_values = []          # 手柄标签方案已废弃，见 cell_items 的说明

    jar = Path(args.jar) if args.jar else None
    if jar is None:
        cands = sorted(DEV_MODS.glob('*hcsurvival*.jar')) if DEV_MODS.is_dir() else []
        jar = cands[0] if cands else None

    loaded = load_hcs(jar, handle_values) if jar and jar.exists() else None
    if loaded:
        print('对照来源：%s' % jar.name)
        hcs_gear, hcs_other = loaded
    else:
        print('对照来源：内置兜底表（2026-10-16 从 hcsurvival-0.19.2 读出）')
        if jar is None:
            print('（实例 mods/ 里没找到 hcsurvival 的 jar）')
        hcs_gear = {n: rows_of_symbols(r, handle_values) for n, r in FALLBACK_HCS.items()}
        hcs_other = {}

    ours = {}
    for name in OURS:
        path = MOD_RECIPES / ('%s.json' % name)
        if not path.exists():
            bad('缺本模组配方 %s.json' % name)
            continue
        cells = cells_of(json.loads(path.read_text(encoding='utf-8')), handle_values)
        if cells is None:
            bad('本模组 %s.json 不是可判定的 shaped 配方（铜锭 / 手柄标签）' % name)
            continue
        ours[name] = cells

    # 断言 1：本模组 11 张都读得出来，其中 7 张带手柄槽
    handled = [n for n in ours if any(len(c) and 'minecraft:copper_ingot' not in c for c in ours[n][2])]
    if len(ours) == len(OURS) and len(handled) == 7:
        ok('本模组 %d 张铜装备配方全部可判定，其中 %d 张带手柄槽' % (len(ours), len(handled)))
    else:
        bad('本模组配方数不对：可判定 %d / %d，带手柄 %d（应为 7）'
            % (len(ours), len(OURS), len(handled)))

    # 断言 2：hcsurvival 每一条都与本模组某条抢同一批网格
    caught, miss = [], []
    for name, cells in sorted(hcs_gear.items()):
        if cells is None:
            bad('hcsurvival %s 不是可判定的 shaped 配方 —— 判定规则不覆盖它' % name)
            continue
        (caught if any(competes(cells, mine) for mine in ours.values()) else miss).append(name)
    if len(caught) == len(HCS_RECIPES) and not miss:
        ok('hcsurvival %d 张铜装备配方全部与本模组抢同一批网格（运行期会被剔除）' % len(caught))
    else:
        bad('漏判 hcsurvival 配方：%s' % (miss or '（张数对不上）'))

    # 断言 2b：「短木棍版」条件配方 —— 图案与 canonical 相同、手柄是短木棍、挂 hcsurvival 条件
    for tool in ('copper_axe', 'copper_hoe', 'copper_pickaxe', 'copper_shovel', 'copper_sword'):
        path = MOD_RECIPES / ('%s_short_stick.json' % tool)
        if not path.exists():
            bad('缺短木棍版条件配方 %s_short_stick.json' % tool)
            continue
        rec = json.loads(path.read_text(encoding='utf-8'))
        cells = cells_of(rec, handle_values)
        canon = ours.get(tool)
        cond_ok = {'type': 'forge:mod_loaded', 'modid': 'hcsurvival'} in (rec.get('conditions') or [])
        hint_ok = cells is not None and any('hcsurvival:short_stick' in c for c in cells[2])
        diffs = [] if (cells is None or canon is None) else [
            (a, b) for a, b in zip(cells[2], canon[2]) if set(a) != set(b)]
        if cells is None or canon is None or cells[:2] != canon[:2]:
            bad('%s_short_stick：尺寸与 canonical 不一致' % tool)
        elif not diffs:
            bad('%s_short_stick：与 canonical 完全一样（手柄槽没换成短木棍）' % tool)
        elif any(not (set(a) == {'hcsurvival:short_stick'} and set(b) == {STICK}) for a, b in diffs):
            bad('%s_short_stick：除「木棍 → 短木棍」之外的格子也动了' % tool)
        elif not cond_ok:
            bad('%s_short_stick：缺 forge:mod_loaded:hcsurvival 条件' % tool)
        elif not hint_ok:
            bad('%s_short_stick：手柄槽不是 hcsurvival:short_stick' % tool)
        else:
            ok('%s_short_stick：图案同 canonical，手柄 = 短木棍，挂 hcsurvival 条件' % tool)

    # 断言 3：canonical 与镜像变体互为竞争者（判定不是退化的）
    for base in ('copper_axe', 'copper_hoe'):
        mirror = base + '_mirror'
        if base in ours and mirror in ours and competes(ours[base], ours[mirror]):
            ok('%s 与 %s 互为竞争者（镜像摆法判得出来）' % (base, mirror))
        else:
            bad('%s 与 %s 没有被判为竞争者 —— 镜像口径失效' % (base, mirror))

    # 断言 4：规则有边界 —— 抽样的非铜装备配方一条都不抢
    if hcs_other:
        leaked = [n for n, cells in hcs_other.items()
                  if cells is not None and any(competes(cells, mine) for mine in ours.values())]
        if leaked:
            bad('规则越界：hcsurvival 的非铜装备配方被判为竞争者 → %s' % leaked)
        else:
            ok('抽样 %d 张 hcsurvival 非铜装备配方全部不受影响' % len(hcs_other))
    else:
        print('（无 jar，跳过「规则有边界」的抽样断言）')

    # 断言 5：把判定跑在开发机实例的**全量**配方上 —— 看运行期到底会删谁、会不会误删
    from check_recipe_collisions import DEFAULT_CLIENT_JAR
    client = Path(DEFAULT_CLIENT_JAR)
    disabled = sorted(DEV_MODS.glob('*.jar.disabled')) if DEV_MODS.is_dir() else []
    if not DEV_MODS.is_dir() or not client.is_file():
        print('（找不到开发机实例 mods/ 或原版 client.jar，跳过全实例扫描）')
    else:
        try:
            dropped, collide, nfp, total = instance_scan(DEV_MODS, client, MOD_RECIPES)
        except Exception as exc:                            # noqa: BLE001
            bad('全实例扫描失败：%r' % (exc,))
        else:
            if collide:
                bad('本模组铜装备图案撞上了 %d 条产物不同的外家配方（运行期只提示不删，'
                    '但它们与本模组的铜装备只有其一能被合成台命中）：%s'
                    % (len(collide), [c[0] for c in collide[:8]]))
            else:
                ok('全实例扫描（%d 条配方 / %d 张指纹）：与本模组铜装备同形、产物却是别的东西的外家配方 0 条'
                   % (total, nfp))
            if dropped:
                bad('当前实例没装 hcsurvival，运行期本不该剔任何配方，实际会剔：%s'
                    % [d[0] for d in dropped[:8]])
            else:
                ok('当前实例（hcsurvival 处于 .disabled）：运行期剔除 0 条，原版与各模组配方表原样')

        # 断言 6：把 .disabled 的 jar 也算进来 —— hcsurvival 重新启用后只该动它自己的同名铜装备
        if disabled:
            try:
                d2, c2, _n2, t2 = instance_scan(DEV_MODS, client, MOD_RECIPES, include_disabled=True)
            except Exception as exc:                        # noqa: BLE001
                bad('含 .disabled 的全实例扫描失败：%r' % (exc,))
            else:
                stray = [x[0] for x in d2 if x[1].split(':')[-1] not in GEAR_PATHS]
                hcs = [x[0] for x in d2 if x[0].startswith('hcsurvival:')]
                other = [x[0] for x in d2 if not x[0].startswith('hcsurvival:')]
                if stray:
                    bad('判定越界：hcsurvival 启用后会剔掉产物不是同名铜装备的配方 → %s' % stray[:8])
                elif len(hcs) != len(HCS_RECIPES):
                    bad('hcsurvival 启用后剔了 %d 条它的铜装备（应为 %d 条），漏：%s'
                        % (len(hcs), len(HCS_RECIPES),
                           sorted(set(HCS_RECIPES) - {h.split(':')[-1] for h in hcs})))
                elif other:
                    bad('hcsurvival 启用后还剔了别家的同名铜装备（确认是否真同名）：%s' % other[:8])
                else:
                    ok('hcsurvival 重新启用后（共扫 %d 条）：只剔它自己那 %d 条同名铜装备，'
                       '其余配方一律保留（另有 %d 条同形但产物不同，只提示）' % (t2, len(hcs), len(c2)))

    print()
    for line in notes:
        print('  ✓ %s' % line)
    if problems:
        print()
        for line in problems:
            print('  ✗ %s' % line)
        print('\nFAIL：铜装备同形配方门禁未过（%d 条）' % len(problems))
        return 1
    print('\nOK：铜装备同形配方门禁全绿。')
    return 0


if __name__ == '__main__':
    try:
        sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    except Exception:
        pass
    sys.exit(main())
