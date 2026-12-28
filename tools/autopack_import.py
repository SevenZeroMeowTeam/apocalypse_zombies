#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
autopack_import.py —— 把 AutoMods 出的「GeckoLib 生物包 + 特效包」导进本模组，并把
特效包里的图层表抽成可核对的台账（art/autopacks/<mob>/fx.json）。

来源（2026-12-27 的四份压缩包，解到 <src> 下的四个子目录）：
  <src>/zombie_girl_v2/    geo/v2.geo.json + animations/v2.animation.json + textures/entity/v2.png
  <src>/pale_lily_fx/      特效.vfx.json + 模型和特效怎么对上.json + 模型.bbmodel + 说明.txt
  <src>/pic_person_v2/     同上结构
  <src>/midnight_braid_fx/ 同上结构

做三件事：
  1. 资源改名入库：两份导出的几何体都叫 geometry.v2、文件都叫 v2.geo.json，直接拷进去会撞名。
     这里统一改成 <mob>，并把 description.identifier 重写掉。
  2. 抽特效台账：vfx.json 的 compiled.layers 是 AutoMods 自己预览运行时（field-r4.3.1 /
     prism-field-1，target=java-26.4-fabric）的编译产物，每层的 code 是那条运行时的算子流，
     1.20.1 里没有任何东西能读它。所以只抽「能对应到游戏里」的字段：id / kind / count /
     colors / step / ground / 中文名 / 挂在哪根骨骼 / 用哪段动画。
  3. --check：把台账和 Java 侧的 SkillFxSpec 表逐条对账（图层 id、数量、两个颜色、拍号），
     对不上就 FAIL —— 这样「特效照搬了源包」是可验证的，而不是注释里的口头承诺。

用法：
  python -I tools/autopack_import.py --src F:/mcmod/_autopacks          # 导入
  python -I tools/autopack_import.py --check                            # 只对账
"""

import argparse
import hashlib
import io
import json
import os
import re
import shutil
import sys

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(REPO, 'src', 'main', 'resources', 'assets', 'apocalypse_zombies')
ART = os.path.join(REPO, 'art', 'autopacks')
SPEC_JAVA = os.path.join(REPO, 'src', 'main', 'java', 'com', 'apocalypse', 'zombies',
                         'client', 'renderer', 'SkillFxSpec.java')

# 源包目录名 → 模组内的生物名。两份几何体都是 geometry.v2，必须按生物改名。
MOBS = {
    'pale_lily': {'geo_src': 'zombie_girl_v2', 'fx_src': 'pale_lily_fx',
                  'cn': '苍白百合', 'zip_md5': '98ee6b3854d73ae4418a378e74fd4bec',
                  'fx_zip_md5': '6e0312f9870bb5f6e76976b5427c284a'},
    'midnight_braid': {'geo_src': 'pic_person_v2', 'fx_src': 'midnight_braid_fx',
                       'cn': '午夜辫', 'zip_md5': '43a4315aa677a421e69de0cf0ec0a33f',
                       'fx_zip_md5': '94362ce5392c0ae8c7bace62d7d8a9a6'},
}

# 动画剪辑 → 技能里承担的那一段。Java 侧按名字播，名字必须与 animation.json 完全一致。
# 6.17.0：midnight_braid 的 'Portrait' 从表里删了 —— 它是段立绘姿势（全片累计动作量 18，
# JabCross 是 514），挂在「绯丝结网」上等于施法时站着不动，所以换成 FrontKick。剪辑本身仍
# 留在 animation.json 里（源包的东西，留着以后做入场/展示），只是不再当技能动作。
NEED_CLIPS = {
    'pale_lily': ['idle', 'walk', 'run', 'swing_hand', 'double_rake', 'lunging_bite', 'overhead_slam'],
    'midnight_braid': ['idle', 'walk', 'run', 'swing_hand', 'JabCross', 'FrontKick'],
}
# 特效挂点：vfx 的 attach 表只认这几根骨骼，缺一根就意味着源包和本包模型不同步。
NEED_BONES = ['Root', 'AllBody', 'UpBody', 'RightArm', 'RightForeArm', 'RightHandLocator',
              'LeftArm', 'LeftForeArm', 'LeftHandLocator']
# Java 侧的 SkillFxSpec.Anchor → 模型骨骼。源包 attach 表里写了骨骼的层，翻译过去必须落到
# 同一根骨骼上；没写骨骼的层可以走世界锚点（FEET / FORWARD / TARGET）或身体（CHEST）。
ANCHOR_BONE = {'HAND_R': 'RightHandLocator', 'HAND_L': 'LeftHandLocator', 'CHEST': 'UpBody'}

# 招式 → 生物（SkillFxSpec.beats() 里的键；新增招式要同步这里，否则时间轴不打印）
ABILITY_MOB = {'LILY_RAKE': 'pale_lily', 'LILY_BLADES': 'pale_lily', 'LILY_NOVA': 'pale_lily',
               'BRAID_JAB': 'midnight_braid', 'BRAID_WEB': 'midnight_braid',
               'BRAID_LANCES': 'midnight_braid'}
# 亮度包络族（SkillFxSpec 里的 E_* 常量，下标 == 常量值）
ENV_OK = ('E_FLASH', 'E_SWELL', 'E_HOLD', 'E_TAPER', 'E_WINDOW')

fails = []


def fail(msg, detail=None):
    fails.append(msg)
    print('  FAIL  %s%s' % (msg, '' if detail is None else '  <- %s' % (detail,)))


def ok(msg, detail=None):
    print('  ok    %s%s' % (msg, '' if detail is None else '  (%s)' % (detail,)))


def md5(path):
    h = hashlib.md5()
    with open(path, 'rb') as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


def read_json(path):
    with io.open(path, encoding='utf-8') as fh:
        return json.load(fh)


def write_json(path, payload):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with io.open(path, 'w', encoding='utf-8', newline='\n') as fh:
        json.dump(payload, fh, ensure_ascii=False, indent=1, sort_keys=False)
        fh.write('\n')


def geometry(doc):
    return doc['minecraft:geometry'][0]


def bone_names(doc):
    return [b['name'] for b in geometry(doc)['bones']]


def cube_count(doc):
    return sum(len(b.get('cubes') or []) for b in geometry(doc)['bones'])


def extract_layers(vfx, attach):
    """compiled.layers → 台账行。step 是源包自己分的拍号，attach 决定挂骨骼还是挂世界。"""
    rows = []
    for lay in vfx['compiled']['layers']:
        rows.append({
            'id': lay['id'],
            'kind': lay['kind'],
            'mode': lay['mode'],
            'count': lay['count'],
            'colors': lay['colors'],
            'step': lay['step'],
            'ground': bool(lay['ground']),
            'moving': bool(lay['moving']),
            'name': lay['name'],
            'bone': attach.get('attach', {}).get(lay['id']),
            'ops': len(lay['code']),
        })
    return rows


def import_mob(mob, meta, src):
    geo_dir = os.path.join(src, meta['geo_src'])
    fx_dir = os.path.join(src, meta['fx_src'])
    print('== %s（%s）' % (mob, meta['cn']))

    geo = read_json(os.path.join(geo_dir, 'geo', 'v2.geo.json'))
    anim = read_json(os.path.join(geo_dir, 'animations', 'v2.animation.json'))
    tex_src = os.path.join(geo_dir, 'textures', 'entity', 'v2.png')
    vfx = read_json(os.path.join(fx_dir, '特效.vfx.json'))
    attach = read_json(os.path.join(fx_dir, '模型和特效怎么对上.json'))

    # —— 源包自检：宁可在这里 FAIL，也不要让撞名的几何体进 jar
    g = geometry(geo)
    ident = (g.get('description') or {}).get('identifier')
    if ident != 'geometry.v2':
        fail('%s 源几何名不是 geometry.v2' % mob, ident)
    bones = bone_names(geo)
    missing = [b for b in NEED_BONES if b not in bones]
    if missing:
        fail('%s 模型缺挂点骨骼' % mob, ','.join(missing))
    clips = list((anim.get('animations') or {}).keys())
    missing = [c for c in NEED_CLIPS[mob] if c not in clips]
    if missing:
        fail('%s 动画缺剪辑' % mob, ','.join(missing))
    if attach.get('model') not in ('pale_lily', 'Midnight_Braid'):
        fail('%s 特效包对应的模型名不认识' % mob, attach.get('model'))
    layers = extract_layers(vfx, attach)
    if not layers:
        fail('%s 特效台账为空' % mob)
    orphans = [r['id'] for r in layers if r['bone'] and r['bone'] not in bones]
    if orphans:
        fail('%s 特效挂在模型没有的骨骼上' % mob, ','.join(orphans))
    ok('模型 %d 骨 %d 块；动画 %d 段；特效 %d 层 / %d 拍'
       % (len(bones), cube_count(geo), len(clips), len(layers),
          len({r['step'] for r in layers})),
       'tex %sx%s' % ((g['description'].get('texture_width'), g['description'].get('texture_height'))))

    # —— 入库：改 identifier、改文件名
    g['description']['identifier'] = 'geometry.%s' % mob
    dst_geo = os.path.join(ASSETS, 'geo', '%s.geo.json' % mob)
    dst_anim = os.path.join(ASSETS, 'animations', '%s.animation.json' % mob)
    dst_tex = os.path.join(ASSETS, 'textures', 'entity', '%s.png' % mob)
    os.makedirs(os.path.dirname(dst_geo), exist_ok=True)
    with io.open(dst_geo, 'w', encoding='utf-8', newline='\n') as fh:
        json.dump(geo, fh, ensure_ascii=False, indent=1)
        fh.write('\n')
    shutil.copyfile(os.path.join(geo_dir, 'animations', 'v2.animation.json'), dst_anim)
    shutil.copyfile(tex_src, dst_tex)
    ok('写入 geo/animations/textures', '%s · %s · %s' % (
        os.path.relpath(dst_geo, REPO).replace('\\', '/'),
        os.path.relpath(dst_anim, REPO).replace('\\', '/'),
        os.path.relpath(dst_tex, REPO).replace('\\', '/')))

    # —— 台账 + 源文件留档（bbmodel 是可再编辑的唯一源，按 art/ 惯例一起留）
    art_dir = os.path.join(ART, mob)
    os.makedirs(art_dir, exist_ok=True)
    write_json(os.path.join(art_dir, 'fx.json'), {
        'mob': mob,
        'cn_name': meta['cn'],
        'source': {
            'model_zip_md5': meta['zip_md5'],
            'fx_zip_md5': meta['fx_zip_md5'],
            'vfx_id': vfx['compiled']['id'],
            'vfx_seed': vfx['compiled']['seed'],
            'runtime': vfx.get('runtime'),
            'format': vfx.get('format'),
            'target': vfx.get('target'),
            'anchor': vfx['compiled']['anchor'],
            'duration': vfx['compiled']['duration'],
            'title': vfx['compiled']['title'],
            'binding': vfx['compiled']['binding'],
            'ceiling': vfx['compiled']['ceiling'],
        },
        'attach': attach,
        'layers': layers,
    })
    for name in ('说明.txt', '模型和特效怎么对上.json'):
        shutil.copyfile(os.path.join(fx_dir, name), os.path.join(art_dir, name))
    shutil.copyfile(os.path.join(fx_dir, '模型.bbmodel'),
                    os.path.join(art_dir, '%s.bbmodel' % mob))
    ok('台账 art/autopacks/%s/fx.json' % mob, '%d 层' % len(layers))


def java_tables():
    """
    从 SkillFxSpec.java 里按生物分段抠出 L("id", SHAPE, ANCHOR, step, count, 0xA, 0xB, …) 表。

    分段靠 Java 里的 `// ==== <mob> ====` 标记：两张表放在同一个文件里，不分段的话
    对账时会把另一只生物的图层当成「凭空多出」。
    """
    if not os.path.isfile(SPEC_JAVA):
        return None
    with io.open(SPEC_JAVA, encoding='utf-8') as fh:
        src = fh.read()
    row = re.compile(r'L\("([A-Za-z0-9_]+)",\s*([A-Z_]+),\s*([A-Z_]+),\s*(\d+),\s*(\d+),'
                     r'\s*(0x[0-9A-Fa-f]{6}),\s*(0x[0-9A-Fa-f]{6})'
                     # 台账只管前七个字段；后面是表现参数（size/reach/flags/中文名），
                     # 再接本包自己量的时间轴窗口 win0/win1/env。缺窗口不影响对账，只影响时间轴。
                     r'(?:,\s*[0-9.]+F,\s*-?[0-9.]+F,\s*[A-Z0-9_ |]+,\s*"([^"]*)",'
                     r'\s*([0-9.]+)F,\s*([0-9.]+)F,\s*([A-Z_]+))?')
    marks = [(m.group(1), m.start()) for m in re.finditer(r'// ==== ([a-z_]+) ====', src)]
    tables = {}
    for index, (name, start) in enumerate(marks):
        end = marks[index + 1][1] if index + 1 < len(marks) else len(src)
        rows = {}
        for m in row.finditer(src[start:end]):
            entry = {'shape': m.group(2), 'anchor': m.group(3), 'step': int(m.group(4)),
                     'count': int(m.group(5)),
                     'colors': [int(m.group(6), 16), int(m.group(7), 16)]}
            if m.group(9):
                entry['cn'] = m.group(8)
                entry['win'] = (float(m.group(9)), float(m.group(10)))
                entry['env'] = m.group(11)
            rows[m.group(1)] = entry
        tables[name] = rows
    return tables


def java_beats():
    """SkillFxSpec.beats() 里的「哪一招覆盖哪几拍」：{招名: (起, 止)}。"""
    if not os.path.isfile(SPEC_JAVA):
        return {}
    with io.open(SPEC_JAVA, encoding='utf-8') as fh:
        src = fh.read()
    return {m.group(1): (int(m.group(2)), int(m.group(3)))
            for m in re.finditer(r'map\.put\(EliteAbility\.([A-Z_]+),\s*new int\[\]\s*\{\s*(\d+),\s*(\d+)\}',
                                 src)}


def timeline(mob, rows):
    """
    按招打印每层的可视窗口。这些数字不是手填的 —— 是把源包每层 value.alpha 的表达式
    在时间轴上真跑一遍量出来的，所以「拍与拍重叠」这件事能直接看见（法阵还亮着晶花就开了）。
    """
    print('   时间轴（窗口 = 该招 0..1 进度里的可见段）')
    for ability, (lo, hi) in sorted((k, v) for k, v in java_beats().items()
                                    if ABILITY_MOB.get(k) == mob):
        picked = [(lid, r) for lid, r in rows.items() if lo <= r['step'] <= hi]
        if not picked:
            fail('%s 的 %s 覆盖拍 %d-%d，表里没有对应层' % (mob, ability, lo, hi))
            continue
        wins = [r['win'] for _, r in picked if r.get('win')]
        if not wins:
            fail('%s 的 %s 一层窗口参数都没有' % (mob, ability))
            continue
        print('   %-14s 拍 %d-%d  %d 层  整招占 %.2f-%.2f'
              % (ability, lo, hi, len(picked), min(w[0] for w in wins), max(w[1] for w in wins)))
        for lid, r in sorted(picked, key=lambda kv: (kv[1]['win'][0], kv[0])):
            if not r.get('win'):
                fail('%s/%s 缺时间轴窗口参数' % (mob, lid))
                continue
            if r['env'] not in ENV_OK:
                fail('%s/%s 包络族 %s 不认识（应为 %s）' % (mob, lid, r['env'], '/'.join(ENV_OK)))
            a, b = r['win']
            if not 0.0 <= a < b <= 1.0:
                fail('%s/%s 窗口 %.3f-%.3f 不在 0..1 且起点在终点之前' % (mob, lid, a, b))
            print('      %-18s %.3f-%.3f  %-8s %s'
                  % (lid, a, b, r['env'], r.get('cn', '')))


def check_mob(mob):
    ledger = os.path.join(ART, mob, 'fx.json')
    print('== %s 对账' % mob)
    if not os.path.isfile(ledger):
        fail('%s 台账缺失' % mob, ledger)
        return
    data = read_json(ledger)
    tables = java_tables()
    if tables is None:
        fail('SkillFxSpec.java 不存在，无法对账')
        return
    rows = tables.get(mob)
    if rows is None:
        fail('%s 在 SkillFxSpec.java 里没有 // ==== %s ==== 分段' % (mob, mob))
        return
    want = {r['id']: r for r in data['layers']}
    missing = sorted(set(want) - set(rows))
    extra = sorted(set(rows) - set(want))
    if missing:
        fail('%s 源包有、Java 表没有的图层' % mob, ','.join(missing[:8]))
    if extra:
        fail('%s Java 表凭空多出的图层' % mob, ','.join(extra[:8]))
    drift = []
    for lid, src in want.items():
        got = rows.get(lid)
        if not got:
            continue
        if got['count'] != src['count'] or got['colors'] != src['colors'] or got['step'] != src['step']:
            drift.append('%s(%s/%s vs %s/%s step %s/%s)' % (lid, got['count'],
                         ','.join('%06X' % c for c in got['colors']),
                         src['count'], ','.join('%06X' % c for c in src['colors']),
                         got['step'], src['step']))
    if drift:
        fail('%s 图层参数与源包不符' % mob, '; '.join(drift[:4]))
    # 挂点：源包的 attach 表指定骨骼的层，Java 侧必须挂到对应的那根骨骼；
    # 没指定骨骼的层可以走世界锚点或身体（CHEST），但不能凭空挂到手上去。
    geo = read_json(os.path.join(ASSETS, 'geo', '%s.geo.json' % mob))
    bones = bone_names(geo)
    anchor_drift = []
    for lid, src in want.items():
        got = rows.get(lid)
        if not got:
            continue
        expect = ANCHOR_BONE.get(got['anchor'])
        if src['bone'] and expect != src['bone']:
            anchor_drift.append('%s(源包 %s → Java %s)' % (lid, src['bone'], got['anchor']))
        if not src['bone'] and got['anchor'] in ('HAND_R', 'HAND_L'):
            anchor_drift.append('%s(源包没挂骨骼，Java 挂到 %s)' % (lid, got['anchor']))
    if anchor_drift:
        fail('%s 挂点与源包 attach 表不符' % mob, '; '.join(anchor_drift[:4]))
    for anchor, bone in ANCHOR_BONE.items():
        if any(r['anchor'] == anchor for r in rows.values()) and bone not in bones:
            fail('%s 表里用了 %s，但模型没有 %s 这根骨骼' % (mob, anchor, bone))
    timeline(mob, rows)
    # 资源在不在、名字对不对得上
    for path, label in ((os.path.join(ASSETS, 'geo', '%s.geo.json' % mob), 'geo'),
                        (os.path.join(ASSETS, 'animations', '%s.animation.json' % mob), 'animations'),
                        (os.path.join(ASSETS, 'textures', 'entity', '%s.png' % mob), 'textures')):
        if not os.path.isfile(path):
            fail('%s %s 资源缺失' % (mob, label), path)
    if (g := geometry(geo))['description'].get('identifier') != 'geometry.%s' % mob:
        fail('%s 入库几何名不对' % mob, g['description'].get('identifier'))
    missing = [b for b in NEED_BONES if b not in bones]
    if missing:
        fail('%s 入库模型缺挂点骨骼' % mob, ','.join(missing))
    anim = read_json(os.path.join(ASSETS, 'animations', '%s.animation.json' % mob))
    for clip in NEED_CLIPS[mob]:
        if clip not in (anim.get('animations') or {}):
            fail('%s 动画剪辑缺失' % mob, clip)
    # 剪辑必须在 Java 侧被点名播过（表里的 shape/anchor 之外，实体自己 switch 出剪辑名）
    entity = os.path.join(REPO, 'src', 'main', 'java', 'com', 'apocalypse', 'zombies', 'entity',
                          ''.join(w.capitalize() for w in mob.split('_')) + 'Zombie.java')
    if not os.path.isfile(entity):
        fail('%s 实体类缺失' % mob, os.path.relpath(entity, REPO))
    else:
        with io.open(entity, encoding='utf-8') as fh:
            java = fh.read()
        for clip in NEED_CLIPS[mob]:
            if '"%s"' % clip not in java and ('= "%s"' % clip) not in java:
                fail('%s 剪辑 %s 没被实体播放' % (mob, clip))
    if not fails:
        ok('%s：Java 表 %d 行 == 源包 %d 层，颜色/数量/拍号/挂点全对'
           % (mob, len(rows), len(want)))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--src', help='四个源包解出来的目录')
    ap.add_argument('--check', action='store_true', help='只和 Java 侧特效表对账')
    args = ap.parse_args()
    if args.check:
        for mob in MOBS:
            check_mob(mob)
    else:
        if not args.src:
            print('需要 --src（导入模式）')
            return 2
        for mob, meta in MOBS.items():
            import_mob(mob, meta, args.src)
    if fails:
        print('\n%d 项失败' % len(fails))
        for f in fails:
            print('  - %s' % f)
        return 1
    print('\n全部通过')
    return 0


if __name__ == '__main__':
    sys.exit(main())
