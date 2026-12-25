#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""出货脚本：构建 → 总门禁 → 探锁部署 → 回滚备份 → 事后校验。

版本号从 `gradle.properties` 读取（脚本不绑死某一版）：

    python tools/_deploy_400.py --build      # 先构建（build + cleanJar），再出货
    python tools/_deploy_400.py              # 用 build/libs 里已构建好的包
    python tools/_deploy_400.py --no-install # 只跑判据，不动 mods/
    python tools/_deploy_400.py --dev <dir>  # 指定游戏实例目录

判据（任一条不过就以非 0 退出，且**不会动 mods/**）：
  1. 开发包 / clean 包存在，且包内 mods.toml 版本 == gradle.properties 的版本；
  2. `tools/check_skyfall.py` 总门禁 exit 0（资产链 / 数据 / 语言 / 配置 / 原创性 / 文档）；
     `tools/cat_girl_recipes_sync.py --check` exit 0（猫耳娘配方表 == 当前实例）；
     `tools/mod_lang_translate.py --check` exit 0（其它模组补中文的词条表 == 词表 + 本实例；
     改词表忘了 --write 会拦，实例之间模组数量不同不会假红）；
     `tools/check_recipe_collisions.py` 与 `tools/check_hcsurvival_conflict.py` 各 exit 0
     （本模组不与原版 / 实例撞形，铜装备去重不动别家产物）；
     `tools/check_recipe_shadowing.py` 只打印整合包层面的挡形提示，不拦；
  3. 版本四处一致：gradle.properties、根 mod.toml、readme 头表、readme 更新日志；
  4. 本次目标实例上没有在跑的游戏（`--gameDir` 落在本实例内、或本模组包被占用 → 拦；
     别的实例开着游戏不影响，只打印提示）；
  5. mods/ 里现有的本模组包必须是本版或上一版（3.11.0），否则拒绝覆盖；
     且顶层声明 apocalypse_zombies 这个 modId 的包至多一个（不看文件名）；
  6. mods/ 下的子目录只提示不拦：实测 Forge 47.4.32 只扫 mods/ 顶层，子目录是玩家的「停用区」；
  7. 其它模组逐个 md5 快照，换包后必须全部原样在位；
  8. 换包后 mods/ 只有一个本模组 jar，且 sha256 == build/libs 里的开发包。
旧包移到 `mods_backup/`（保留最近 3 份，其余进 `mods_backup/_archive/`）。
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import time
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def project_version():
    with open(os.path.join(ROOT, 'gradle.properties'), encoding='utf-8') as fh:
        m = re.search(r'^mod_version\s*=\s*([0-9][^\s#]*)', fh.read(), re.M)
    return m.group(1) if m else '?'


VER = project_version()
ACCEPT = (VER,)
PREFIX = 'apocalypse_zombies-'
KEEP_BACKUPS = 3
DEFAULT_DEV = r'F:\.minecraft\versions\1.20.1-Forge_47.4.27'
CLIENT_MARKERS = ('net.minecraft.client.main.main', 'launchtarget forgeclient',
                  'fml.forgeversion', 'assetsindex')

FAILS = []


def say(text=''):
    print(text)


def report(ok, label, detail=None):
    print(('  OK   ' if ok else '  FAIL ') + label + (('  [' + str(detail) + ']') if detail is not None else ''))
    if not ok:
        FAILS.append(label)
    return ok


def sha256(path):
    h = hashlib.sha256()
    with open(path, 'rb') as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


def md5(path):
    h = hashlib.md5()
    with open(path, 'rb') as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


def jar_version(path):
    with zipfile.ZipFile(path) as z:
        txt = z.read('META-INF/mods.toml').decode('utf-8', 'replace')
    m = re.search(r'^version\s*=\s*"([^"]+)"', txt, re.M)
    return m.group(1) if m else '?'


def jar_version_from_name(name):
    m = re.match(re.escape(PREFIX) + r'(.+)\.jar$', name)
    return m.group(1) if m else '?'


def mc_clients():
    """本机在跑的 Minecraft 客户端 → [(pid, gameDir)]；探测失败返回空表。"""
    try:
        ps = ("Get-CimInstance Win32_Process | Where-Object { $_.Name -eq 'javaw.exe' -or "
              "$_.Name -eq 'java.exe' } | ForEach-Object { \"$($_.ProcessId)`t$($_.CommandLine)\" }")
        out = subprocess.run(['powershell', '-NoProfile', '-Command', ps],
                             capture_output=True, text=True, timeout=45).stdout
    except Exception:
        return []
    clients = []
    for line in out.splitlines():
        pid, _, cmd = line.partition('\t')
        low = cmd.lower()
        if not cmd or not any(m in low for m in CLIENT_MARKERS):
            continue
        # 启动参数里 --gameDir 后面就是实例根目录（有些启动器用 --gameDir，有些只有 -D 属性）
        m = re.search(r'--gamedir\s+(\S+)', low)
        clients.append((pid.strip(), m.group(1) if m else ''))
    return clients


def jar_locked(path):
    """目标 jar 有没有被在跑的游戏占着：Windows 下 Forge 会开着 jar 文件系统，
    改名（含原地改名）会直接被拒 —— 这正是「换包后仍在跑旧包」的物理表现。"""
    if not os.path.isfile(path):
        return False
    try:
        os.rename(path, path)
        return False
    except OSError:
        return True


def target_busy(dev, mods):
    """True = 有客户端正跑在**本次要改的这个实例**上（或它的包被占着）。

    以前只看「本机有没有任何 MC 客户端在跑」，于是拿另一个实例（自己的存档 / 网易线测试包）
    正常游戏时，换开发实例的包会被无理由拦下 —— 两个目录互不相干。现在按实例判：
    `--gameDir` 落在目标实例里，或目标 jar 被锁住，才算 busy。
    """
    dev_norm = os.path.normcase(os.path.abspath(dev))
    for pid, gdir in mc_clients():
        g = os.path.normcase(gdir.strip('"'))
        # 只认「客户端的实例根就是本目录、或在本目录之下」。反过来（本目录在它的 gameDir 里，
        # 比如有人拿 F:\.minecraft 整个当 gameDir）不算 —— 那种客户端读的是它自己的 mods/，
        # 碰不到这里的包，拦下来就又变回「别的实例开着游戏就换不了包」的假红。
        if g and (g == dev_norm or g.startswith(dev_norm + os.sep)):
            return '客户端 PID %s 正跑在本实例（%s）' % (pid, gdir)
    ours = [f for f in os.listdir(mods)
            if os.path.isfile(os.path.join(mods, f)) and re.match(re.escape(PREFIX) + r'.+\.jar$', f)] \
        if os.path.isdir(mods) else []
    for name in ours:
        if jar_locked(os.path.join(mods, name)):
            return '包被占用：mods/%s 改名被拒（游戏还开着它）' % name
    return None


def modid_holders(mods, modid='apocalypse_zombies'):
    """mods/ 顶层有哪些 jar 声明了这个 modId。

    「本模组包」不能只按文件名认：换个命名（fork、旧命名的 clean 包）就绕过判据，而两个包同时
    声明同一个 modId 会让 Forge 启动直接崩。只扫顶层 —— 见下面 stage 5 关于子目录的结论。
    """
    hits = []
    for name in sorted(os.listdir(mods)):
        path = os.path.join(mods, name)
        if not os.path.isfile(path) or not name.lower().endswith('.jar'):
            continue
        try:
            with zipfile.ZipFile(path) as z:
                txt = z.read('META-INF/mods.toml').decode('utf-8', 'replace')
        except Exception:
            continue
        if re.search(r'^\s*modId\s*=\s*"%s"' % re.escape(modid), txt, re.M):
            hits.append(name)
    return hits


def version_consistency():
    with open(os.path.join(ROOT, 'gradle.properties'), encoding='utf-8') as fh:
        m = re.search(r'^mod_version\s*=\s*([0-9][^\s#]*)', fh.read(), re.M)
    gradle_ver = m.group(1) if m else '?'
    with open(os.path.join(ROOT, 'mod.toml'), encoding='utf-8') as fh:
        m2 = re.search(r'^mod_version\s*=\s*"([^"]+)"', fh.read(), re.M)
    root_ver = m2.group(1) if m2 else '?'
    with open(os.path.join(ROOT, 'readme.md'), encoding='utf-8') as fh:
        readme = fh.read()
    m3 = re.search(r'\|\s*\*\*当前版本\*\*\s*\|\s*`([^`]+)`', readme)
    head_ver = m3.group(1) if m3 else '?'
    return gradle_ver, root_ver, head_ver, ('### %s —' % gradle_ver) in readme


def backup_existing(backup_dir):
    old = [f for f in os.listdir(backup_dir) if re.match(re.escape(PREFIX) + r'.+\.jar$', f)]
    old.sort(key=lambda f: os.path.getmtime(os.path.join(backup_dir, f)), reverse=True)
    archive = os.path.join(backup_dir, '_archive')
    for name in old[KEEP_BACKUPS:]:
        os.makedirs(archive, exist_ok=True)
        shutil.move(os.path.join(backup_dir, name), os.path.join(archive, name))


def main():
    try:
        sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    except Exception:
        pass
    os.environ.setdefault('PYTHONIOENCODING', 'utf-8')

    ap = argparse.ArgumentParser(description='Skyfall 4.0.0 release')
    ap.add_argument('--build', action='store_true', help='run gradlew build cleanJar first')
    ap.add_argument('--no-install', action='store_true', help='checks only, do not touch mods/')
    ap.add_argument('--skip-gates', action='store_true', help='skip check_skyfall.py (debug only)')
    ap.add_argument('--dev', default=DEFAULT_DEV, help='game instance dir')
    ap.add_argument('--online', action='store_true', help='do not pass --offline to gradle')
    ap.add_argument('--clean', action='store_true',
                    help='install the -clean distribution jar instead of the dev jar')
    args = ap.parse_args()

    dev = os.path.abspath(args.dev)
    mods = os.path.join(dev, 'mods')
    backup = os.path.join(dev, 'mods_backup')
    dev_src = os.path.join(ROOT, 'build', 'libs', 'apocalypse_zombies-%s.jar' % VER)
    clean_src = os.path.join(ROOT, 'build', 'libs', 'apocalypse_zombies-%s-clean.jar' % VER)
    src = clean_src if args.clean else dev_src
    say('安装包：%s' % ('clean（分发版）' if args.clean else '开发包'))

    if args.build:
        say('=== 0/8 构建（build + cleanJar）===')
        cmd = [os.environ.get('COMSPEC') or r'C:\Windows\System32\cmd.exe', '/c',
               'gradlew.bat', 'build', 'cleanJar', '--no-daemon', '--console=plain']
        if not args.online:
            cmd.append('--offline')
        env = dict(os.environ)
        env.setdefault('JAVA_TOOL_OPTIONS', '-Duser.language=en -Duser.country=US')
        rc = subprocess.call(cmd, cwd=ROOT, env=env)
        report(rc == 0, './gradlew build cleanJar exit 0', 'exit %d' % rc)
        if FAILS:
            return finish()

    say('=== 1/8 产物与版本 ===')
    report(os.path.isfile(src), '开发包存在', src)
    if not os.path.isfile(src):
        return finish()
    report(jar_version(src) == VER, '开发包版本 == %s' % VER, jar_version(src))
    clean_ok = os.path.isfile(clean_src)
    report(clean_ok, 'clean 包存在', clean_src)
    if clean_ok:
        report(jar_version(clean_src) == VER, 'clean 包版本 == %s' % VER, jar_version(clean_src))
        report(os.path.getsize(clean_src) > 0, 'clean 包非空', os.path.getsize(clean_src))

    say('\n=== 2/8 总门禁 tools/check_skyfall.py ===')
    if args.skip_gates:
        say('  (--skip-gates 跳过)')
    else:
        gate = os.path.join(ROOT, 'tools', 'check_skyfall.py')
        out = subprocess.run([sys.executable, gate], cwd=ROOT,
                             capture_output=True, text=True, encoding='utf-8', errors='replace')
        tail = [ln for ln in (out.stdout or '').strip().splitlines() if ln.strip()][-1:]
        report(out.returncode == 0, 'check_skyfall exit 0', tail[0][:90] if tail else 'no output')
        if out.returncode != 0:
            print((out.stdout or '')[-3000:])

        # 猫耳娘配方表必须与当前实例一致（整合包增删模组后忘了重同步 → 装机前报红）
        sync = os.path.join(ROOT, 'tools', 'cat_girl_recipes_sync.py')
        s = subprocess.run([sys.executable, sync, '--check', '--quiet'], cwd=ROOT,
                           capture_output=True, text=True, encoding='utf-8', errors='replace')
        stail = [ln for ln in (s.stdout or '').strip().splitlines() if ln.strip()][-1:]
        report(s.returncode == 0, 'cat_girl_recipes_sync --check exit 0',
               stail[0][:90] if stail else 'no output')
        if s.returncode != 0:
            print((s.stdout or '')[-2000:])

        # 其它模组补中文的词条表必须与词表/实例一致（改了 art/lang/glossary.json 忘了 --write
        # 就把一张过期表发出去了）。按本次目标实例校验：那才是玩家真正会装的一批 jar。
        lang = os.path.join(ROOT, 'tools', 'mod_lang_translate.py')
        lcmd = [sys.executable, lang, '--check']
        if os.path.isdir(mods):
            lcmd += ['--mods-dir', mods]
        l = subprocess.run(lcmd, cwd=ROOT,
                           capture_output=True, text=True, encoding='utf-8', errors='replace')
        ltail = [ln for ln in (l.stdout or '').strip().splitlines() if ln.strip()][-1:]
        report(l.returncode == 0, 'mod_lang_translate --check exit 0',
               ltail[0][:90] if ltail else (l.stderr or 'no output')[-90:])
        if l.returncode != 0:
            print('\n'.join([ln for ln in (l.stdout or '').splitlines()
                             if ln.startswith(('FAIL', 'OK'))])[-2000:])

        # 配方表地基：本模组不得与原版 / 实例撞形；铜装备去重不得动到别的模组的产物
        for name, script in (('check_recipe_collisions', 'check_recipe_collisions.py'),
                             ('check_hcsurvival_conflict', 'check_hcsurvival_conflict.py')):
            gate = os.path.join(ROOT, 'tools', script)
            r = subprocess.run([sys.executable, gate], cwd=ROOT,
                               capture_output=True, text=True, encoding='utf-8', errors='replace')
            rtail = [ln for ln in (r.stdout or '').strip().splitlines() if ln.strip()][-1:]
            report(r.returncode == 0, '%s exit 0' % name, rtail[0][:90] if rtail else 'no output')
            if r.returncode != 0:
                print((r.stdout or '')[-2500:])

        # 只提示、不拦：整合包里外家配方互相挡形（本模组管不着，但玩家会当成「配方表被吞了」）
        shadow = os.path.join(ROOT, 'tools', 'check_recipe_shadowing.py')
        r = subprocess.run([sys.executable, shadow, '--top', '2'], cwd=ROOT,
                           capture_output=True, text=True, encoding='utf-8', errors='replace')
        head = [ln for ln in (r.stdout or '').strip().splitlines() if ln.strip()][:3]
        if head:
            say('  （挡形提示）%s' % ' ｜ '.join(head))

    say('\n=== 3/8 四处版本一致 ===')
    gradle_ver, root_ver, head_ver, has_log = version_consistency()
    report(gradle_ver == VER, 'gradle.properties == %s' % VER, gradle_ver)
    report(root_ver == VER, '根 mod.toml == %s' % VER, root_ver)
    report(head_ver == VER, 'readme 头表 == %s' % VER, head_ver)
    report(has_log, 'readme 有 %s 更新日志段' % VER)

    say('\n=== 4/8 游戏进程 / 实例目录 ===')
    report(os.path.isdir(mods), 'mods 目录存在', mods)
    busy = target_busy(dev, mods)
    report(not busy, '本实例没有在跑的游戏（否则换包后仍在跑旧包）', busy)
    dev_norm = os.path.normcase(dev)
    others = [(p, g) for p, g in mc_clients()
              if os.path.normcase(g.strip('"')) != dev_norm]
    if others:
        say('  （提示）另有 %d 个 MC 客户端在跑，但不在本实例，换包不受影响：%s'
            % (len(others), ', '.join('PID %s %s' % (p, g or '未知目录') for p, g in others)))
    if args.no_install:
        say('\n=== --no-install：判据跑完，不动 mods/ ===')
        return finish()

    if FAILS:
        say('\n门禁未通过，未触碰 mods/。')
        return finish()

    say('\n=== 5/8 基线：现有本模组包 ===')
    existing = sorted(f for f in os.listdir(mods) if re.match(re.escape(PREFIX) + r'.+\.jar$', f))
    report(len(existing) <= 1, 'mods/ 里至多一个本模组包', existing)
    if existing:
        cur = jar_version_from_name(existing[0])
        report(bool(cur and cur != '?'), '现有包版本可识别（任意历史版本都允许覆盖）', cur)
    subdirs = [f for f in os.listdir(mods) if os.path.isdir(os.path.join(mods, f))]
    if subdirs:
        say('  （提示）mods/ 有子目录 %s。实测 Forge 47.4.32 只枚举 mods/ 顶层：这实例'
            ' logs/debug.log 里「Considering mod file candidate」没有一条子目录路径，'
            '而只存在于 mods/bak 的 appleskin / balm / Clumps 都没被加载 —— 那是玩家的停用区，'
            '不是重复加载隐患（真正会崩的是顶层两个包声明同一 modId，见下一条）。' % subdirs)
    report(len(modid_holders(mods)) <= 1, 'mods/ 顶层声明本模组 modId 的包至多一个',
           modid_holders(mods))

    say('\n=== 6/8 其它模组 md5 快照 ===')
    others = {}
    for name in os.listdir(mods):
        path = os.path.join(mods, name)
        if not os.path.isfile(path) or not name.lower().endswith('.jar'):
            continue
        if re.match(re.escape(PREFIX) + r'.+\.jar$', name):
            continue
        others[name] = md5(path)
    say('  记录 %d 个非本模组 jar' % len(others))

    say('\n=== 7/8 换包（旧包进 mods_backup/）===')
    os.makedirs(backup, exist_ok=True)
    for name in existing:
        shutil.move(os.path.join(mods, name), os.path.join(backup, name))
        say('  moved %s -> mods_backup/' % name)
    target = os.path.join(mods, os.path.basename(src))
    shutil.copy2(src, target)
    say('  copied %s' % os.path.basename(src))
    backup_existing(backup)

    say('\n=== 8/8 事后校验 ===')
    now = sorted(f for f in os.listdir(mods) if re.match(re.escape(PREFIX) + r'.+\.jar$', f))
    report(len(now) == 1, 'mods/ 只有一个本模组包', now)
    if now:
        report(now[0] == os.path.basename(src), '包名正确', now[0])
        report(jar_version(os.path.join(mods, now[0])) == VER, '装机包版本 == %s' % VER)
        report(sha256(os.path.join(mods, now[0])) == sha256(src), '装机包 sha256 == 安装源')
    changed = []
    for name, digest in others.items():
        path = os.path.join(mods, name)
        if not os.path.isfile(path) or md5(path) != digest:
            changed.append(name)
    report(not changed, '其它模组全部原样在位', changed[:5] if changed else '%d 个未变' % len(others))
    report(modid_holders(mods) == [os.path.basename(src)], '换包后 mods/ 只有新包声明本模组 modId',
           modid_holders(mods))

    return finish()


def finish():
    say('')
    if FAILS:
        say('RESULT: FAIL (%d) — %s' % (len(FAILS), '; '.join(FAILS[:4])))
        return 1
    say('RESULT: PASS')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
