#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""P5 总门禁：天陨武库 4.0.0 的 jar / 资源 / 数据 / 文档一致性一次查完。

用法：
    python tools/check_skyfall.py                 # 查 build/libs 里当前版本的 jar
    python tools/check_skyfall.py --jar <path>    # 查指定 jar
    python tools/check_skyfall.py --skip-art      # 跳过两张贴图门禁（仅调试用）
    python tools/check_skyfall.py --no-glsl       # 跳过 [9] GLSL 真编译（CI 容器无 GL 上下文）

退出码：0 = 全部通过；1 = 有失败。
不启游戏、不写工作区（只读 jar 与源码/文档）。
"""
import argparse
import hashlib
import json
import os
import re
import struct
import subprocess
import sys
import zipfile
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
VER_RE = re.compile(r'^mod_version\s*=\s*([0-9][^\s#]*)', re.M)

A = 'assets/apocalypse_zombies/'
D = 'data/apocalypse_zombies/'

CORES = ['cinder', 'fault', 'quarantine', 'swarm', 'dawn', 'black_rain']
STRIKE_PROTOCOLS = ['cinder', 'fault', 'quarantine', 'swarm', 'dawn', 'black_rain']
CARRIERS = ['carrier_cannon', 'carrier_lance', 'carrier_singularity',
            'carrier_plasma', 'carrier_asteroid']
SPACE = ['earth', 'nebula', 'sat_body', 'sat_panel', 'sat_dish']
# 用本模组自己的 orbit_sky 着色器离线烘焙的两张贴图（tools/space_bake.py）。
# 它们不参与 jar 校验（要等 jar 重建），直接查源码资源目录。
BAKED = {'space_panorama': (2048, 1024, 'RGB'), 'planet_albedo': (1024, 1024, 'RGBA'),
         # v6.0：由离线预览渲染转成的游戏贴图（tools/preview_to_texture.py）
         'gun_cannon_plate': (1408, 768, 'RGBA'),
         'gun_cannon_plate_fired': (1408, 768, 'RGBA'),
         'beam_column': (256, 1024, 'RGB'),
         'impact_frame': (1024, 1024, 'RGB'),
         'hud_shapes': (960, 420, 'RGBA')}
JAVA_CLASSES = [
    'com/apocalypse/zombies/block/SkyfallTerminalBlock.class',
    'com/apocalypse/zombies/block/SkyfallTerminalBlockEntity.class',
    'com/apocalypse/zombies/orbital/terminal/SkyfallTerminalManager.class',
    'com/apocalypse/zombies/orbital/terminal/ProtocolCoreItem.class',
    'com/apocalypse/zombies/network/TerminalSyncPacket.class',
    'com/apocalypse/zombies/network/TerminalActionPacket.class',
    'com/apocalypse/zombies/network/StrikePhasePacket.class',
    'com/apocalypse/zombies/network/StrikeCancelPacket.class',
    'com/apocalypse/zombies/client/gui/SkyfallTerminalScreen.class',
]
LANG_KEYS = [
    'block.apocalypse_zombies.skyfall_terminal',
    'item.apocalypse_zombies.skyfall_core_cinder',
    'skyfall.terminal.quick_charge',
    'skyfall.gui.title',
    'skyfall.strike.busy',
]

# v6.16.0：外部导入包（AutoMods）的两只女僵尸。台账在 art/autopacks/<mob>/fx.json，
# 与 Java 侧 SkillFxSpec 的表由 tools/autopack_import.py --check 逐条对账（下面 stage [14] 调它）。
AUTOPACK_MOBS = [('pale_lily', '苍白百合'), ('midnight_braid', '午夜辫')]
AUTOPACK_CLIPS = {
    'pale_lily': ['idle', 'walk', 'run', 'swing_hand', 'double_rake', 'lunging_bite', 'overhead_slam'],
    # 6.17.0 起不含 'Portrait'：那是段立绘，结网改用 FrontKick（见 autopack_import.NEED_CLIPS 的说明）
    'midnight_braid': ['idle', 'walk', 'run', 'swing_hand', 'JabCross', 'FrontKick'],
}

EXPECTED_CONFIGS = 308   # 6.19.0：银铃接上干活大脑 9 条（295→304，[silver_bell] 整段：worker/follow/auto_job/pickup/auto_equip/no_durability/auto_craft/smelt/give_back）；上一笔：6.17.0 精英持续光环 2 条（293→295，[specials] 的 elite_aura_*）
FAILS = []


def report(ok, label, detail=None):
    print(('  OK   ' if ok else '  FAIL ') + label + (('  [' + str(detail) + ']') if detail is not None else ''))
    if not ok:
        FAILS.append(label)
    return ok


def project_version():
    with open(os.path.join(ROOT, 'gradle.properties'), encoding='utf-8') as fh:
        m = VER_RE.search(fh.read())
    return m.group(1) if m else '?'


def png_size(blob):
    if blob[:8] != b'\x89PNG\r\n\x1a\n':
        return None, None, None
    width, height = struct.unpack('>II', blob[16:24])
    bit_depth, color_type = blob[24], blob[25]
    mode = {(8, 2): 'RGB', (8, 6): 'RGBA', (8, 0): 'L'}.get((bit_depth, color_type), 'CT%d' % color_type)
    return width, height, mode


def jar_version(path):
    with zipfile.ZipFile(path) as z:
        txt = z.read('META-INF/mods.toml').decode('utf-8', 'replace')
    m = re.search(r'^version\s*=\s*"([^"]+)"', txt, re.M)
    return m.group(1) if m else '?'


def check_event_buses():
    """静态核对 @Mod.EventBusSubscriber 的总线 ↔ @SubscribeEvent 的事件类型是否配错。

    **为什么需要它**：MOD 总线那个 EventBus 带事件类型过滤，只收
    `net.minecraftforge.fml.event.IModBusEvent`。往 `bus = Bus.MOD` 的类里塞一个游戏事件
    （`TickEvent.ClientTickEvent` 之类），Forge 不是忽略它，而是在「register automatic
    subscribers」阶段直接抛 `IllegalArgumentException` —— 模组进 ERROR 状态，**游戏启动即崩**。
    本机开不了图形客户端，这类错编译期一点征兆都没有（6.13.0 就是这么翻的车）。
    反方向同样致命但不报错：mod-bus 事件挂到 FORGE 总线上，永远不触发，特效静默失效。

    做法：把「哪个事件类属于哪条总线」显式登记成两张表（按事件外层类名，嵌套事件逐级剥尾段查），
    表里没有的一律 FAIL —— 逼着以后每加一个新事件订阅都先做一次总线判断，而不是等玩家那边崩。
    """
    mod_bus_events = {
        'net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent',
        'net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent',
        'net.minecraftforge.fml.event.lifecycle.FMLDedicatedServerSetupEvent',
        'net.minecraftforge.fml.event.lifecycle.FMLLoadCompleteEvent',
        'net.minecraftforge.fml.event.config.ModConfigEvent',
        'net.minecraftforge.client.event.RegisterClientReloadListenersEvent',
        'net.minecraftforge.client.event.RegisterColorHandlersEvent',
        'net.minecraftforge.client.event.RegisterGuiLayersEvent',
        'net.minecraftforge.client.event.RegisterKeyMappingsEvent',
        'net.minecraftforge.client.event.RegisterMenuScreensEvent',
        'net.minecraftforge.client.event.RegisterParticleProvidersEvent',
        'net.minecraftforge.client.event.RegisterShadersEvent',
        'net.minecraftforge.client.event.EntityRenderersEvent',
        'net.minecraftforge.client.event.TextureAtlasSpriteRegistryEvent',
    }
    forge_bus_events = {
        'net.minecraftforge.event.TickEvent',
        'net.minecraftforge.event.entity.EntityJoinLevelEvent',
        'net.minecraftforge.event.entity.living.LivingAttackEvent',
        'net.minecraftforge.event.entity.living.LivingDropsEvent',
        'net.minecraftforge.event.entity.living.LivingHurtEvent',
        'net.minecraftforge.event.entity.living.LivingEvent',
        'net.minecraftforge.event.entity.living.MobSpawnEvent',
        'net.minecraftforge.event.entity.player.PlayerEvent',
        'net.minecraftforge.event.entity.player.PlayerInteractEvent',
        'net.minecraftforge.event.level.BlockEvent',
        'net.minecraftforge.event.level.ExplosionEvent',
        'net.minecraftforge.client.event.ClientTickEvent',
        'net.minecraftforge.client.event.ClientPlayerNetworkEvent',
        'net.minecraftforge.client.event.InputEvent',
        'net.minecraftforge.client.event.RegisterClientCommandsEvent',
        'net.minecraftforge.client.event.RenderGuiEvent',
        'net.minecraftforge.client.event.RenderGuiOverlayEvent',
        'net.minecraftforge.client.event.RenderHandEvent',
        'net.minecraftforge.client.event.RenderLevelStageEvent',
        'net.minecraftforge.client.event.RenderLivingEvent',
        'net.minecraftforge.client.event.ScreenEvent',
        'net.minecraftforge.client.event.ViewportEvent',
        'software.bernie.geckolib.event.GeoRenderEvent',
    }
    both = sorted(mod_bus_events & forge_bus_events)
    report(not both, '总线登记表自相矛盾（同一事件两边都登记）', both[:3])

    src_root = os.path.join(ROOT, 'src', 'main', 'java')
    scanned = 0
    unknown = []
    mismatched = []
    for base, _dirs, names in os.walk(src_root):
        for name in names:
            if not name.endswith('.java'):
                continue
            path = os.path.join(base, name)
            with open(path, encoding='utf-8') as fh:
                source = fh.read()
            if '@Mod.EventBusSubscriber' not in source:
                continue
            rel = os.path.relpath(path, ROOT).replace('\\', '/')
            imports = {}
            for m in re.finditer(r'^import\s+(?:static\s+)?([\w.$]+)\s*;', source, re.M):
                imports[m.group(1).rsplit('.', 1)[-1]] = m.group(1)
            for ann in re.finditer(r'@Mod\.EventBusSubscriber\(([^)]*)\)', source, re.S):
                bus = 'MOD' if re.search(r'Bus\.MOD\b', ann.group(1)) else 'FORGE'
                tail = source[ann.end():]
                decl = re.search(r'\bclass\s+(\w+)', tail, re.S)
                if not decl:
                    continue
                start = tail.find('{', decl.end())
                depth = 0
                end = len(tail)
                for i in range(start, len(tail)):
                    if tail[i] == '{':
                        depth += 1
                    elif tail[i] == '}':
                        depth -= 1
                        if depth == 0:
                            end = i
                            break
                for sub in re.finditer(r'@SubscribeEvent\b[^{;]*?\b\w+\s*\(\s*'
                                       r'([A-Za-z_$][\w.$]*)', tail[start:end], re.S):
                    scanned += 1
                    raw = sub.group(1)
                    if raw.split('.')[0] in imports:
                        fqn = imports[raw.split('.')[0]] + raw[len(raw.split('.')[0]):]
                    elif '.' in raw and raw.split('.')[0].islower():
                        fqn = raw            # 签名里直接写了全限定名
                    else:
                        unknown.append('%s: %s 订阅未导入的类型 %s' % (rel, decl.group(1), raw))
                        continue
                    owner = fqn
                    bus_of = None
                    while owner:
                        if owner in mod_bus_events:
                            bus_of = 'MOD'
                            break
                        if owner in forge_bus_events:
                            bus_of = 'FORGE'
                            break
                        owner = owner.rsplit('.', 1)[0] if '.' in owner else ''
                    if bus_of is None:
                        unknown.append('%s: %s(%s 总线) 订阅未登记的 %s'
                                       % (rel, decl.group(1), bus, fqn))
                    elif bus_of != bus:
                        mismatched.append('%s: %s 挂在 %s 总线，却订阅 %s'
                                          % (rel, decl.group(1), bus, fqn))
    report(scanned > 0, '扫到事件订阅可核对', '%d 处' % scanned)
    report(not unknown, '每个 @SubscribeEvent 的事件都已登记总线归属',
           unknown[:4] if unknown else '%d 处已核对' % scanned)
    report(not mismatched, 'MOD / FORGE 总线与事件类型全部匹配',
           mismatched[:4] if mismatched else 'ok')


def main():
    try:
        sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    except Exception:
        pass
    os.environ.setdefault('PYTHONIOENCODING', 'utf-8')

    ap = argparse.ArgumentParser()
    ap.add_argument('--jar', default=None)
    ap.add_argument('--skip-art', action='store_true')
    ap.add_argument('--no-glsl', action='store_true',
                    help='跳过 [9] 的 GLSL 真编译（云端容器无 OpenGL 上下文时用）')
    args = ap.parse_args()

    ver = project_version()
    jar = args.jar or os.path.join(ROOT, 'build', 'libs', 'apocalypse_zombies-%s.jar' % ver)
    print('== skyfall gate: %s ==' % ver)
    print('jar: %s' % jar)
    if not report(os.path.isfile(jar), 'jar 存在'):
        return 1

    names = set()
    blobs = {}
    with zipfile.ZipFile(jar) as z:
        names = set(z.namelist())
        blobs['mods.toml'] = z.read('META-INF/mods.toml')

        def read(name):
            try:
                return z.read(name)
            except KeyError:
                return None

        blobs['zh'] = read(A + 'lang/zh_cn.json')
        blobs['en'] = read(A + 'lang/en_us.json')

    print('\n[1] 版本与元数据')
    report(jar_version(jar) == ver, 'jar 内 mods.toml 版本 == %s' % ver, jar_version(jar))
    template = os.path.join(ROOT, 'src', 'main', 'resources', 'META-INF', 'mods.toml')
    if os.path.isfile(template):
        with open(template, encoding='utf-8') as fh:
            tmpl = fh.read()
        report('${mod_version}' in tmpl, 'mods.toml 模板使用 ${mod_version} 占位')
        report('geckolib' in tmpl.lower(), 'mods.toml 声明 GeckoLib 依赖')

    print('\n[2] 终端与六核心资产链')
    blockstates = A + 'blockstates/skyfall_terminal.json'
    block_model = A + 'models/block/skyfall_terminal.json'
    block_tex = A + 'textures/block/skyfall_terminal.png'
    for name in (blockstates, block_model, block_tex, A + 'models/item/skyfall_terminal.json'):
        report(name in names, '存在 ' + name)
    if block_model in names:
        with zipfile.ZipFile(jar) as z:
            model = json.loads(z.read(block_model))
        texture_ref = model.get('textures', {}).get('all', '')
        report(texture_ref == 'apocalypse_zombies:block/skyfall_terminal',
               'block model 指向 skyfall_terminal 贴图', texture_ref)
    for core in CORES:
        item_model = A + 'models/item/skyfall_core_%s.json' % core
        core_tex = A + 'textures/item/skyfall_core_%s.png' % core
        report(item_model in names and core_tex in names, '核心 %s 模型+贴图齐全' % core)

    print('\n[3] 数据（配方 / 掉落 / 协议）')
    recipes = [D + 'recipes/skyfall_terminal.json', D + 'recipes/skyfall_core_cinder.json']
    for r in recipes:
        ok = r in names
        if ok:
            with zipfile.ZipFile(jar) as z:
                json.loads(z.read(r))
        report(ok, '配方存在且 JSON 合法 ' + r)
    loot = D + 'loot_tables/blocks/skyfall_terminal.json'
    report(loot in names, '终端掉落表存在')
    for proto in STRIKE_PROTOCOLS:
        path = A + 'strike/%s.xml' % proto
        ok = path in names
        if ok:
            with zipfile.ZipFile(jar) as z:
                ET.fromstring(z.read(path))
        report(ok, '协议 XML 存在且可解析 %s' % proto)

    print('\n[4] 语言键（zh/en 对齐）')
    try:
        zh = json.loads(blobs['zh'].decode('utf-8')) if blobs['zh'] else {}
        en = json.loads(blobs['en'].decode('utf-8')) if blobs['en'] else {}
    except Exception as exc:
        zh, en = {}, {}
        report(False, '语言文件 JSON 解析', exc)
    report(len(zh) > 0 and len(en) > 0, 'zh/en 均非空', '%d / %d' % (len(zh), len(en)))
    only_zh = sorted(set(zh) - set(en))
    only_en = sorted(set(en) - set(zh))
    report(not only_zh and not only_en, 'zh/en 键集合一致',
           ('zh-only=%s en-only=%s' % (only_zh[:3], only_en[:3])) if (only_zh or only_en) else '%d keys' % len(zh))
    missing = [k for k in LANG_KEYS if k not in zh or k not in en]
    report(not missing, '关键 skyfall 键齐全', missing[:5] if missing else 'ok')

    print('\n[5] 代码与配置')
    for cls in JAVA_CLASSES:
        report(cls in names, '类在包内 ' + cls.split('/')[-1])
    for shader in ('orbital.json', 'orbital.vsh', 'orbital.fsh',
                   'orbital_blit.json', 'orbital_blit.vsh', 'orbital_blit.fsh'):
        path = A + 'shaders/program/' + shader
        report(path in names, '后处理程序文件存在 ' + shader)
    for shader in ('orbit_sky.json', 'orbit_sky.vsh', 'orbit_sky.fsh'):
        report(A + 'shaders/core/' + shader in names, '天幕 shader 存在 ' + shader)
    # v5.2.0：共享代码改为内联进 orbital.fsh（program 着色器不支持 import），
    # 所以这里**不再**需要 orbit_grade.glsl 这个独立文件。
    report(A + 'shaders/program/orbit_grade.glsl' not in names,
           '合成器共享代码已内联（不再有独立 include 文件）')
    for beam in ('orbit_beam.json', 'orbit_beam.vsh', 'orbit_beam.fsh'):
        report(A + 'shaders/core/' + beam in names, '实体光柱 shader 存在 ' + beam)
    beam_json_path = A + 'shaders/core/orbit_beam.json'
    if beam_json_path in names:
        with zipfile.ZipFile(jar) as z:
            beam_json = json.loads(z.read(beam_json_path))
        beam_uniforms = {u.get('name') for u in beam_json.get('uniforms', [])}
        beam_required = {'ModelViewMat', 'ProjMat', 'ColorModulator', 'GameTime', 'Radius',
                         'Strength', 'Energy', 'Haze', 'Core', 'Body', 'Deep', 'Scanline',
                         'MinPix', 'TopFade'}
        missing_beam = sorted(beam_required - beam_uniforms)
        report(not missing_beam, '光柱声明全部 uniform', missing_beam[:4] if missing_beam else 'ok')
        report('Position' in (beam_json.get('attributes') or []), '光柱声明 Position 属性')
        report('UV0' in (beam_json.get('attributes') or []), '光柱声明 UV0 属性（径向坐标来源）')
    # 6.13.0：像素尺光斑（落点热斑 + 天空那颗星）
    for flare in ('orbit_flare.json', 'orbit_flare.vsh', 'orbit_flare.fsh'):
        report(A + 'shaders/core/' + flare in names, '光斑 shader 存在 ' + flare)
    flare_json_path = A + 'shaders/core/orbit_flare.json'
    if flare_json_path in names:
        with zipfile.ZipFile(jar) as z:
            flare_json = json.loads(z.read(flare_json_path))
        flare_uniforms = {u.get('name') for u in flare_json.get('uniforms', [])}
        flare_required = {'ModelViewMat', 'ProjMat', 'ColorModulator', 'Half', 'Pix', 'Core',
                          'Tint', 'Strength', 'CorePx', 'ArmPx', 'ThinPx', 'HaloPx',
                          'Diagonal', 'GameTime'}
        missing_flare = sorted(flare_required - flare_uniforms)
        report(not missing_flare, '光斑声明全部 uniform（少一个就静默拿默认值）',
               missing_flare[:4] if missing_flare else 'ok')
        report(flare_json.get('attributes') == ['Position', 'UV0', 'Color'],
               '光斑声明 Position/UV0/Color 属性')
    sky_json_path = A + 'shaders/core/orbit_sky.json'
    if sky_json_path in names:
        with zipfile.ZipFile(jar) as z:
            sky = json.loads(z.read(sky_json_path))
        sky_uniforms = {u.get('name') for u in sky.get('uniforms', [])}
        sky_required = {'CamForward', 'CamRight', 'CamUp', 'TanHalf', 'Aspect', 'Alpha', 'GameTime'}
        missing_sky = sorted(sky_required - sky_uniforms)
        report(not missing_sky, '天幕声明全部 uniform（含 GameTime 动画驱动）',
               missing_sky if missing_sky else 'ok')
    # v5.2.0：轨道炮特写（移植 star_gun）+ HUD 图形层（移植 white_space 的形状光栅器）
    for core_name, core_desc in (('orbit_gun', '轨道炮特写'), ('orbit_hud', 'HUD 图形层')):
        for ext in ('json', 'vsh', 'fsh'):
            report(A + 'shaders/core/%s.%s' % (core_name, ext) in names,
                   '%s shader 存在 %s.%s' % (core_desc, core_name, ext))
    if A + 'shaders/core/orbit_gun.json' in names:
        with zipfile.ZipFile(jar) as z:
            gun_json = json.loads(z.read(A + 'shaders/core/orbit_gun.json'))
        gun_declared = {u.get('name') for u in gun_json.get('uniforms', [])}
        gun_required = {'CamPos', 'CamForward', 'CamRight', 'CamUp', 'TanHalf', 'Aspect',
                        'PixelSize', 'Charge', 'Fired', 'GameTime', 'Alpha'}
        missing_gun = sorted(gun_required - gun_declared)
        report(not missing_gun, '轨道炮声明全部 uniform', missing_gun[:4] if missing_gun else 'ok')
    if A + 'shaders/core/orbit_hud.json' in names:
        with zipfile.ZipFile(jar) as z:
            hud_json = json.loads(z.read(A + 'shaders/core/orbit_hud.json'))
        hud_declared = {u.get('name') for u in hud_json.get('uniforms', [])}
        hud_required = {'ModelViewMat', 'ProjMat', 'ColorModulator', 'ScreenSize'}
        missing_hud = sorted(hud_required - hud_declared)
        report(not missing_hud, 'HUD 图形层声明全部 uniform', missing_hud[:4] if missing_hud else 'ok')
        report(hud_json.get('attributes') == ['Position', 'UV0', 'Color'],
               'HUD 图形层声明 Position/UV0/Color 属性')
    # v5.2.0：并行算形引擎（服务端）
    report(os.path.isfile(os.path.join(ROOT, 'src', 'main', 'java', 'com', 'apocalypse',
                                       'zombies', 'event', 'OrbitalCarveEngine.java')),
           '并行算形引擎存在 OrbitalCarveEngine.java')
    report(os.path.isfile(os.path.join(ROOT, 'src', 'main', 'java', 'com', 'apocalypse',
                                       'zombies', 'client', 'renderer', 'OrbitalGunStage.java')),
           '轨道炮特写渲染器存在 OrbitalGunStage.java')
    report(os.path.isfile(os.path.join(ROOT, 'src', 'main', 'java', 'com', 'apocalypse',
                                       'zombies', 'client', 'gui', 'OrbitHudShapes.java')),
           'HUD 图形层 Java API 存在 OrbitHudShapes.java')
    # v5.2.0：离线 GLSL 校验器 + 预览渲染器
    report(os.path.isfile(os.path.join(ROOT, 'tools', 'glsl_check.py')),
           'GLSL 真编译校验器存在 tools/glsl_check.py')
    report(os.path.isfile(os.path.join(ROOT, 'tools', 'shader_preview.py')),
           '着色器离线预览器存在 tools/shader_preview.py')
    # v4.1.0：轨道卫星 GeckoLib 模型（生成器 tools/facility_model.py）
    report(A + 'geo/satellite.geo.json' in names, '卫星 geo 存在')
    report(A + 'textures/entity/facility/satellite.png' in names, '卫星贴图存在')
    report(A + 'animations/satellite.animation.json' in names, '卫星动画存在')
    if A + 'geo/satellite.geo.json' in names:
        with zipfile.ZipFile(jar) as z:
            sat = json.loads(z.read(A + 'geo/satellite.geo.json'))
        d0 = sat['minecraft:geometry'][0]['description']
        report(d0.get('texture_width') == 512 and d0.get('texture_height') == 512,
               '卫星贴图尺寸声明 512²', f"{d0.get('texture_width')}x{d0.get('texture_height')}")
        bones = sat['minecraft:geometry'][0]['bones']
        report(len(bones) <= 40, '卫星骨骼数 ≤ 40', len(bones))
        cubes = sum(len(b.get('cubes', [])) for b in bones)
        report(cubes <= 600, '卫星方块数 ≤ 600', cubes)
    for facility in ('facility_hull', 'facility_gold', 'facility_panel', 'facility_solar',
                     'facility_dish', 'facility_glow_cyan', 'facility_glow_orange', 'facility_dark'):
        report(A + 'textures/block/' + facility + '.png' in names, '设施贴图存在 ' + facility)
        report(A + 'blockstates/' + facility + '.json' in names, '设施 blockstate 存在 ' + facility)
        report(A + 'models/block/' + facility + '.json' in names, '设施模型存在 ' + facility)
    program = A + 'shaders/program/orbital.json'
    if program in names:
        with zipfile.ZipFile(jar) as z:
            shader_json = json.loads(z.read(program))
        declared = {u.get('name') for u in shader_json.get('uniforms', [])}
        required = {'Strength', 'Radial', 'Chroma', 'Impact', 'Flash', 'Vignette', 'Grade',
                    'ProjMat', 'InSize', 'OutSize', 'Time',
                    'ZoomBlur', 'Bloom', 'Desaturate', 'Contrast', 'Grain',
                    'ImpactMode', 'ImpactStrength', 'ImpactCenter', 'Exposure', 'Accent',
                    'ShaftPos', 'ShaftStrength'}
        missing_u = sorted(required - declared)
        report(not missing_u, 'orbital 程序声明全部 uniform', missing_u[:4] if missing_u else 'ok')
        report(shader_json.get('attributes') == ['Position'], 'orbital 程序声明 Position 属性')
        fsh_path = A + 'shaders/program/orbital.fsh'
        if fsh_path in names:
            with zipfile.ZipFile(jar) as z:
                fsh = z.read(fsh_path).decode('utf-8', 'replace')
            # Minecraft 的 program 着色器**不支持 import**（EffectProgram 会报
            # "#error Import statement not supported"），共享代码必须内联。
            # 只看真正的指令行，注释里提到 #include 不算。
            code = re.sub(r'//[^\n]*', '', fsh)
            code = re.sub(r'/\*.*?\*/', '', code, flags=re.S)
            report('#include' not in code and '#moj_import' not in code,
                   'orbital.fsh 不用 import（program 着色器不支持 import）')
            report('impactFrame' in fsh, 'orbital.fsh 调用冲击帧')
            # 三目配平：'?' 多于 ':' 会让整个 program 编译失败（MC 静默不画）
            q = code.count('?')
            c = code.count(':')
            report(q <= c, 'orbital.fsh 三目 ?/: 配平', '%d vs %d' % (q, c))
    config_java = os.path.join(ROOT, 'src', 'main', 'java', 'com', 'apocalypse', 'zombies', 'Config.java')
    with open(config_java, encoding='utf-8') as fh:
        source = fh.read()
    count = len(re.findall(r'public static final ForgeConfigSpec\.(?:BooleanValue|IntValue|LongValue|DoubleValue|ConfigValue)', source))
    report(count == EXPECTED_CONFIGS, '配置项数量 == %d' % EXPECTED_CONFIGS, count)

    print('\n[6] P4 资产原创性')
    for name in CARRIERS:
        path = A + 'textures/environment/%s.png' % name
        if path not in names:
            report(False, '载体板存在 ' + name)
            continue
        with zipfile.ZipFile(jar) as z:
            w, h, mode = png_size(z.read(path))
        report((w, h, mode) == (1408, 768, 'RGB'), '载体板 %s 1408x768 RGB' % name, '%sx%s %s' % (w, h, mode))
    cut = A + 'textures/environment/carrier_asteroid_cutout.png'
    if cut in names:
        with zipfile.ZipFile(jar) as z:
            w, h, mode = png_size(z.read(cut))
        report((w, h, mode) == (600, 600, 'RGBA'), '小行星抠图 600x600 RGBA', '%sx%s %s' % (w, h, mode))
    else:
        report(False, '小行星抠图存在')
    for name in SPACE:
        path = A + 'textures/environment/%s.png' % name
        report(path in names, '太空舞台贴图存在 ' + name)
    for name, (bw, bh, bmode) in sorted(BAKED.items()):
        path = os.path.join(ROOT, 'src', 'main', 'resources', A,
                            'textures/environment/%s.png' % name)
        if not os.path.isfile(path):
            report(False, '烘焙贴图存在 ' + name)
            continue
        with open(path, 'rb') as fh:
            blob = fh.read()
        gw, gh, gmode = png_size(blob)
        report((gw, gh, gmode) == (bw, bh, bmode),
               '烘焙贴图 %s %dx%d %s' % (name, bw, bh, bmode),
               '%sx%s %s' % (gw, gh, gmode))

    if args.skip_art:
        print('\n[7] 贴图门禁（--skip-art 跳过）')
    else:
        print('\n[7] 贴图门禁')
        for script in ('tools/check_orbital_art.py', 'tools/check_carrier_art.py'):
            path = os.path.join(ROOT, script)
            if not os.path.isfile(path):
                report(False, '门禁脚本存在 ' + script)
                continue
            out = subprocess.run([sys.executable, script], cwd=ROOT,
                                 capture_output=True, text=True, encoding='utf-8', errors='replace')
            tail = (out.stdout or '').strip().splitlines()[-1:] or ['(no output)']
            report(out.returncode == 0, '门禁通过 ' + script, tail[0][:80])

    print('\n[8] 文档 / 四处版本')
    with open(os.path.join(ROOT, 'readme.md'), encoding='utf-8') as fh:
        readme = fh.read()
    m = re.search(r'\|\s*\*\*当前版本\*\*\s*\|\s*`([^`]+)`', readme)
    report(bool(m) and m.group(1) == ver, 'readme 头表版本 == %s' % ver, m.group(1) if m else 'missing')
    report(('### %s —' % ver) in readme, 'readme 有 %s 更新日志段' % ver)
    with open(os.path.join(ROOT, 'mod.toml'), encoding='utf-8') as fh:
        root_toml = fh.read()
    m2 = re.search(r'^mod_version\s*=\s*"([^"]+)"', root_toml, re.M)
    report(bool(m2) and m2.group(1) == ver, '根 mod.toml 版本 == %s' % ver, m2.group(1) if m2 else 'missing')
    probe = os.path.join(ROOT, 'tools', 'skyfall_probe.py')
    report(os.path.isfile(probe), '专服探针脚本存在 tools/skyfall_probe.py')

    print('\n[9] GLSL 真编译（用本机 OpenGL 3.3 上下文）')
    # 这一关卡是 5.2.0 加的：v5.0.0/v5.1.0 的三个 shader 从来没在玩家机器上
    # 编译成功过（orbit_sky.fsh 有一个三目不配平），但因为没有任何离线编译手段，
    # 本地构建、专服冒烟、门禁全绿就出货了，玩家那边只是「特效没出现」。
    # 现在每个出货包都必须在本机真编译一遍，且 uniform 必须在链接后的 program 上查得到。
    glsl = os.path.join(ROOT, 'tools', 'glsl_check.py')
    report(os.path.isfile(glsl), 'GLSL 校验器存在 tools/glsl_check.py')
    if args.no_glsl:
        # Gitee Go 的云端容器没有 OpenGL 上下文（也没有显卡驱动），这一段必挂。
        # 云端只跳过真编译，静态检查（uniform 名单 + 语法目检）仍在 [9] 之外的段落里跑；
        # 出货包的 GLSL 真编译由本机门禁负责，两边合起来才是完整的门禁。
        print('  skip  GLSL 真编译（--no-glsl：容器无 GL 上下文，出货前必须在本机跑一次不带该参数的门禁）')
    elif os.path.isfile(glsl):
        env = dict(os.environ)
        env['PYTHONIOENCODING'] = 'utf-8'
        try:
            proc = subprocess.run([sys.executable, glsl], capture_output=True, text=True,
                                  env=env, timeout=300)
        except Exception as exc:
            report(False, 'GLSL 真编译', str(exc)[:120])
        else:
            out = (proc.stdout or '') + (proc.stderr or '')
            for line in out.splitlines():
                if line.startswith(('compiled ', 'all shaders', 'FAILURES', 'STATIC')):
                    print('  ' + line)
            report(proc.returncode == 0, 'GLSL 全部编译通过（链接后 uniform 可查）',
                   out.strip().splitlines()[-1][:120] if out.strip() else 'no output')

    print('\n[10] 包体指纹')
    with open(jar, 'rb') as fh:
        digest = hashlib.sha256(fh.read()).hexdigest()
    print('  sha256 %s  (%d bytes)' % (digest, os.path.getsize(jar)))

    print('\n[11] 包体洁净（工具状态文件不许混进出货包）')
    # 教训：某 AI 工具的 .dsh-ops-update-*.lock 从 10-20 起一直躺在 lang/ 与 shaders/core/ 里，
    # 每个出货包都带着它走；这次又在 data/ 下发现 .mimosa/ 的会话状态（里面是 session id）。
    # 资源树里的点文件对 Forge 全是噪音，还会把本机路径 / 会话号发进公网包，所以一并拦掉。
    stray = sorted(n for n in names if os.path.basename(n.rstrip('/')).startswith('.'))
    report(not stray, 'jar 内无点号杂项', stray[:3] if stray else '干净')
    src_stray = []
    for base, dirs, files in os.walk(os.path.join(ROOT, 'src', 'main', 'resources')):
        for x in dirs + files:
            if x.startswith('.'):
                src_stray.append(os.path.relpath(os.path.join(base, x), ROOT).replace('\\', '/'))
        dirs[:] = [d for d in dirs if not d.startswith('.')]
    report(not src_stray, '资源树 src/main/resources 无工具状态目录 / 锁文件',
           src_stray[:3] if src_stray else '干净')

    print('\n[12] 其它模组自动补中文的补丁表（v6.12.0）')
    # 这张表由 tools/mod_lang_translate.py 离线生成（词表在 art/lang/glossary.json）。
    # 门禁只判结构性红线：表在不在、能不能解析、指纹与内容对不对得上、有没有越界去改
    # 本模组与原版的键。「表是否还和当前实例一致」这里判不了（要扫机器上的 mods/），
    # 那条由 tools/_deploy_670.py 段 2 跑 `mod_lang_translate.py --check --mods-dir <实例>`。
    tool = os.path.join(ROOT, 'tools', 'mod_lang_translate.py')
    glossary = os.path.join(ROOT, 'art', 'lang', 'glossary.json')
    report(os.path.isfile(tool), '生成器存在 tools/mod_lang_translate.py')
    report(os.path.isfile(glossary), '词表存在 art/lang/glossary.json')
    entry_path = 'data/apocalypse_zombies/auto_lang/entries.json'
    if entry_path not in names:
        report(False, '补丁表打进 jar')
    else:
        with zipfile.ZipFile(jar) as z:
            payload = json.loads(z.read(entry_path).decode('utf-8'))
        flat = {k: v for ns in payload.get('namespaces', {}).values() for k, v in ns.items()}
        report(payload.get('version') == 1 and re.fullmatch(r'[0-9a-f]{16}',
               str(payload.get('digest', ''))) is not None, '补丁表头字段合法',
               'version=%s digest=%s' % (payload.get('version'), payload.get('digest')))
        report(len(flat) >= 2200, '补丁表条目数 >= 2200', len(flat))
        body = json.dumps(payload.get('namespaces', {}), ensure_ascii=False, sort_keys=True)
        report(payload.get('digest') == hashlib.sha1(body.encode('utf-8')).hexdigest()[:16],
               '补丁表指纹与内容一致（没被人手改过）', payload.get('digest'))
        report(len(flat) == sum(len(v) for v in payload['namespaces'].values()),
               '补丁表无重复键（命名空间与键总数一致）')
        mine_keys = [k for k in flat if k.startswith('minecraft.')
                     or k.startswith('apocalypse_zombies.')]
        report(not mine_keys, '补丁表不碰本模组与原版的键', mine_keys[:3])
        bad = [k for k, v in flat.items() if not re.search('[\u4e00-\u9fff]', str(v))]
        report(not bad, '每条译文都含汉字', bad[:3])
        # 物品/方块名 24 字够用；创造标签页要带上没译的模组品牌名（Pam's HarvestCraft 2 - 作物），
        # 这类条目本来就该长，卡在 32 字防的是「整句话塞进标签」那种失控。
        over = [(k, v) for k, v in flat.items()
                if len(str(v)) > (32 if k.startswith('itemGroup.') else 24)]
        report(not over, '每条译文长度合规（普通 24 字 / 标签页 32 字）',
               ['%s(%d)' % (k, len(v)) for k, v in over[:3]])

    print('\n[14] AutoMods 导入包（v6.16.0 苍白百合 / 午夜辫）')
    # 这两只的模型、动画、贴图与特效表都来自外部压缩包，唯一能证明「Java 侧确实照搬了源包」的
    # 是 art/autopacks/<mob>/fx.json 这份台账 —— 所以这里跑生成器自己的 --check，而不是抄几条断言。
    for mob, cn in AUTOPACK_MOBS:
        for suffix, label in (('geo.json', '几何'), ('animation.json', '动画')):
            name = 'animations/%s.animation.json' % mob if label == '动画' \
                else 'geo/%s.geo.json' % mob
            path = A + name
            ok = path in names
            if ok:
                with zipfile.ZipFile(jar) as z:
                    doc = json.loads(z.read(path))
                if label == '几何':
                    ident = doc['minecraft:geometry'][0]['description']['identifier']
                    # 两份源导出都叫 geometry.v2；没改名就会和另一个撞，GeckoLib 只认第一个
                    report(ident == 'geometry.%s' % mob, '%s 几何 identifier 已改名' % cn, ident)
                else:
                    clips = set(doc.get('animations', {}))
                    miss = [c for c in AUTOPACK_CLIPS[mob] if c not in clips]
                    report(not miss, '%s 动画剪辑齐全' % cn, miss[:4] if miss else '%d 段' % len(clips))
            else:
                report(False, '%s %s 在包内' % (cn, label), path)
        tex = A + 'textures/entity/%s.png' % mob
        report(tex in names, '%s 贴图在包内' % cn, tex)
        egg = A + 'models/item/%s_spawn_egg.json' % mob
        if egg in names:
            with zipfile.ZipFile(jar) as z:
                model = json.loads(z.read(egg))
            # 刷怪蛋不写模型 = 物品栏一个紫黑 missing 方块（Forge 只自动注册染色，不注册模型）
            report(model.get('parent') == 'minecraft:item/template_spawn_egg',
                   '%s 刷怪蛋模型继承 template_spawn_egg' % cn, model.get('parent'))
        else:
            report(False, '%s 刷怪蛋模型在包内' % cn, egg)
        for cls in ('entity/%sZombie.class' % ''.join(w.capitalize() for w in mob.split('_')),):
            report('com/apocalypse/zombies/' + cls in names,
                   '%s 实体类在包内' % cn, cls.split('/')[-1])
        keys = ['entity.apocalypse_zombies.%s' % mob,
                'item.apocalypse_zombies.%s_spawn_egg' % mob]
        miss = [k for k in keys if k not in zh or k not in en]
        report(not miss, '%s 中英文条目齐全' % cn, miss[:3] if miss else 'ok')
        ledger = os.path.join(ROOT, 'art', 'autopacks', mob, 'fx.json')
        report(os.path.isfile(ledger), '%s 特效台账留档 art/' % cn,
               os.path.relpath(ledger, ROOT) if os.path.isfile(ledger) else ledger)
    for cls in ('client/renderer/SkillFxSpec', 'client/renderer/SkillFxLayer',
                'client/renderer/FxShapes', 'client/renderer/MobSkillFx',
                'client/renderer/FxMobGeoRenderer', 'client/model/FxMobGeoModel',
                'entity/FxEliteZombie'):
        report('com/apocalypse/zombies/%s.class' % cls in names,
               '特效管线类在包内 ' + cls.split('/')[-1])
    checker = os.path.join(ROOT, 'tools', 'autopack_import.py')
    if os.path.isfile(checker):
        proc = subprocess.run([sys.executable, '-I', checker, '--check'],
                              cwd=ROOT, capture_output=True)
        out = (proc.stdout or b'').decode('utf-8', 'replace')
        report(proc.returncode == 0, '特效表与源包台账逐条对账（78 层）',
               [ln.strip() for ln in out.splitlines() if 'FAIL' in ln][:3]
               if proc.returncode else 'ok')
    else:
        report(False, '对账脚本存在 tools/autopack_import.py')

    print('\n[13] Forge 事件总线归属（防「启动即崩」）')
    check_event_buses()

    print()
    if FAILS:
        print('RESULT: FAIL (%d) — %s' % (len(FAILS), '; '.join(FAILS[:3])))
        return 1
    print('RESULT: PASS')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
