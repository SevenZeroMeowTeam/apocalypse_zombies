"""网易 Java 版（中国版）出货：构建 → 包内自检 → 把「模组 jar + 依赖 jar」并列装进网易客户端 mods/。

⚠ 为什么依赖必须**并列装**、而不能内嵌（jar-in-jar）
------------------------------------------------------
网易中国版 Java 版 1.20 = **MC 1.20.1 + Forge 47.3.0**，ModLauncher 是魔改的
`MinecraftChina_10.1.40fc820b`；它的 mods/ 由平台分发，**没有 GeckoLib，玩家也装不了第三方库**。
mods.toml 里那条 `mandatory=true` 的 geckolib 依赖因此必须先解决，两条路的真机结果：

  ✗ 把 GeckoLib 打进 `META-INF/jarjar/`（jar-in-jar）→ 客户端**静默退出**：
    日志停在 oshi/JNA 初始化，**无异常栈 / 无 hs_err_pid / 无 Windows 崩溃事件**；
    把包移走即恢复正常（对照实验，见 docs/wiki/10-网易Java版适配.md）。
  ✓ mods/ 里并列一个顶层 `geckolib-forge-1.20.1-x.y.z.jar` → 正常加载并游玩。

而且顶层 jar 在的时候，Forge 的 JarSelector 会优先用它，连包里的内嵌副本都不碰：

    JarSelector: Attempted to select a dependency jar for JarJar which was passed in as source:
                 geckolib. Using Mod File: ...\\mods\\geckolib-forge-1.20.1-4.8.4.jar

所以本脚本同时装两个 jar，并把「本模组 jar 内不得含 jarjar」当作硬断言。

验收项（全部为硬断言，任一不过就退出码非 0）
--------------------------------------------
 1. 两个产物都存在：`apocalypse_zombies-<ver>-netease.jar`（`neteaseJar` 出的网易产物）
    与 `geckolib-forge-1.20.1-<glver>.jar`（`neteaseLibs` 导出的依赖），都在 build/netease/。
    **版本串带 `-netease`**：网易包用 `-Pmod_version=<ver>-netease` 构建，所以包内 `mods.toml` 的
    version 与 manifest 的 Implementation-Version 也是 `<ver>-netease` —— 客户端模组列表、DEBUG 日志
    (`… mods - versions {6.19.0-netease}`)、崩溃报告里都能一眼分出是哪家包（6.19.0 之前只改文件名，
    包内与 main 的包完全同相）。同源核对因此不能整包比 md5，改成硬断言：
    **除 `META-INF/mods.toml` 外逐条目 CRC 全同**，且那份 mods.toml **只差 version 那一行**。
 2. 本模组 jar **不含** `META-INF/jarjar/`（含了就会静默退出）；其 `mods.toml` 仍声明
    `geckolib` 且 `mandatory=true` —— 这正是依赖必须并列装的理由。
 3. 依赖 jar 身份自洽：modId 是 `geckolib`、版本等于 `gradle.properties` 的 `geckolib_version`、
    抽样含 SRG 符号（证明拿的是线上生产版而不是开发编译版）、自带 `LICENSE`（MIT 随包义务）。
 4. 部署：网易 mods/ 里旧的 `apocalypse_zombies-*` / `geckolib-*` 全部挪到 **mods/ 同级**
    的 `mods_backup/`（保 3 份；**备份绝不放进 mods/** —— Forge 递归扫描会加载重复模组），
    拷入两个新包后逐字节复核 md5，最后断言只剩这一个模组 + 一个依赖。

用法
----
    python tools/deploy_netease.py              # 构建 + 自检 + 部署
    python tools/deploy_netease.py --no-build   # 只做出货与部署（复用已有产物）
    python tools/deploy_netease.py --no-deploy  # 构建 + 包内自检（第 1-3 组），不装机
                                                # 网易实例不在本机 / 只想出货产物时用

装完由 MCStudio 启动一次 Java 版 1.20 客户端，再回读 **DEBUG 级**日志验收
（`logs/latest.log` 是 INFO 级，**永远没有**模组发现段 —— 拿它判断会误判成「模组没加载」）：

    logs/debug-N.log.gz      # 最新一份（客户端完全退出后才会写完整）

**通过标准（两条）**：`Found valid mod file apocalypse_zombies-<ver>-netease.jar`
+ `Found 0 mod requirements missing (0 mandatory, 0 optional)`；
反例是 `Missing or unsupported mandatory dependencies: ... 'geckolib'`。
"""
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import zipfile

try:
    sys.stdout.reconfigure(encoding='utf-8', errors='replace')
except Exception:
    pass

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LIBS = os.path.join(ROOT, 'build', 'libs')          # 开发包（jar / reobfJar 产出，用来核对同源）
LIBS_DEP = os.path.join(ROOT, 'build', 'netease')   # 网易产物目录（neteaseJar + neteaseLibs 产出）

# 网易中国版 Java 版客户端（MCStudio 下载目录）；换机器只改这两行
NET_MC = 'F:/MCStudioDownload/game/.minecraft'
NET_MODS = NET_MC + '/mods'
LOG = NET_MC + '/logs/latest.log'

PREFIX = 'apocalypse_zombies-'
MOD_ID = 'apocalypse_zombies'
REQUIRED_DEP = 'geckolib'
SRG_RE = re.compile(r'[mfy]_\d{3,}_')

FAILURES = []
CHECKS = 0


def check(ok, label, detail=''):
    """记一次判定。判据是"全过"，所以失败只记账、最后统一汇总。"""
    global CHECKS
    CHECKS += 1
    mark = 'OK  ' if ok else 'FAIL'
    print('  [%s] %s%s' % (mark, label, ('  —— ' + detail) if detail else ''))
    if not ok:
        FAILURES.append(label)
    return ok


def md5(path, chunk=1 << 20):
    h = hashlib.md5()
    with open(path, 'rb') as f:
        while True:
            b = f.read(chunk)
            if not b:
                break
            h.update(b)
    return h.hexdigest()


def read_version():
    """版号只认 gradle.properties —— 与 jar 名同源，避免两处手写漂移。"""
    with open(os.path.join(ROOT, 'gradle.properties'), encoding='utf-8') as f:
        for line in f:
            m = re.match(r'\s*mod_version\s*=\s*(\S+)', line)
            if m:
                return m.group(1)
    raise SystemExit('gradle.properties 里找不到 mod_version')


def read_geckolib_version():
    with open(os.path.join(ROOT, 'gradle.properties'), encoding='utf-8') as f:
        for line in f:
            m = re.match(r'\s*geckolib_version\s*=\s*(\S+)', line)
            if m:
                return m.group(1)
    raise SystemExit('gradle.properties 里找不到 geckolib_version')


def build(version):
    print('== 1/4 构建 ==')
    gradlew = os.path.join(ROOT, 'gradlew.bat' if os.name == 'nt' else 'gradlew')
    # 两轮同一个工作树：
    #   1) 不带后缀的开发包 —— 网易包要跟它逐条目比 CRC，证明「同一份源码，只换了版本串」
    #   2) 带 -Pmod_version=<ver>-netease 的 neteaseJar + neteaseLibs（GeckoLib 的**生产版**导出）
    # 先带 --offline：生产版一般已在 Gradle 缓存里。实测联网解析会挂在上游 CDN 的 443 上
    # （4 分钟零进展），缓存命中时只要 23 秒。离线失败（缓存里没有）才退回联网。
    steps = [
        [gradlew, 'jar', '--console=plain', '--offline'],
        [gradlew, 'neteaseJar', 'neteaseLibs', '--console=plain', '--offline',
         '-Pmod_version=%s-netease' % version],
    ]
    for cmd in steps:
        print('  $ ' + ' '.join(cmd))
        r = subprocess.run(cmd, cwd=ROOT)
        if r.returncode != 0:
            print('  !! 离线构建失败（多半是缓存里没有 GeckoLib 生产版）→ 退回联网重试，可能长时间卡在网络上')
            cmd = [c for c in cmd if c != '--offline']
            print('  $ ' + ' '.join(cmd))
            r = subprocess.run(cmd, cwd=ROOT)
        if r.returncode != 0:
            raise SystemExit('构建失败（退出码 %d）：%s' % (r.returncode, ' '.join(cmd[1:3])))


def zip_crcs(path):
    with zipfile.ZipFile(path) as z:
        return {i.filename: i.CRC for i in z.infolist()}


def mod_version_in(jar_path, mod_id):
    """取包内 mods.toml 里指定 modId 的 version（dependencies 段也有 version 行，不能盲取第一条）。"""
    with zipfile.ZipFile(jar_path) as z:
        raw = z.read('META-INF/mods.toml').decode('utf-8', 'replace')
    for block in re.split(r'(?m)^\s*\[\[(?:mods|dependencies[^\]]*)\]\]\s*$', raw):
        if re.search(r'modId\s*=\s*"%s"' % re.escape(mod_id), block):
            m = re.search(r'(?m)^\s*version\s*=\s*"([^"]+)"', block)
            if m:
                return m.group(1), raw
    return None, raw


def inspect(jar_path, dev_jar_path, dep_path, geckolib_version, version):
    """包内自检：本模组 jar 必须干净（无 jar-in-jar）、版本串带 -netease，依赖 jar 身份正确。"""
    print('== 2/4 包内自检 ==')
    net_ver, net_toml = mod_version_in(jar_path, MOD_ID)
    check(net_ver == '%s-netease' % version, '包内 mods.toml 的 version == <ver>-netease',
          '读到 %s（客户端模组列表与 DEBUG 日志显示的就是它）' % net_ver)
    if os.path.isfile(dev_jar_path):
        dev_ver, dev_toml = mod_version_in(dev_jar_path, MOD_ID)
        n_crc, d_crc = zip_crcs(jar_path), zip_crcs(dev_jar_path)
        only_net = sorted(set(n_crc) - set(d_crc))
        only_dev = sorted(set(d_crc) - set(n_crc))
        check(not only_net and not only_dev, '条目名集合与开发包相同',
              ('网易多 %s / 少 %s' % (only_net[:2], only_dev[:2])) if (only_net or only_dev)
              else '%d 条目全同' % len(n_crc))
        # 版本戳只可能落在这两份文件里：mods.toml（expand）与 MANIFEST.MF
        # （build.gradle 给 Implementation-Version 用的是 project.jar.archiveVersion）
        STAMP = {'META-INF/mods.toml', 'META-INF/MANIFEST.MF'}
        diff = sorted(n for n in set(n_crc) & set(d_crc) if n_crc[n] != d_crc[n])
        check(set(diff) <= STAMP, '除版本戳两份文件外逐条目 CRC 全同（同一份源码、同一次编译）',
              'CRC 不同的条目：%s' % (', '.join(diff[:4]) or '无')
              + '（只允许 %s）' % '/'.join(sorted(x.split('/')[-1] for x in STAMP)))

        def mf(path):
            with zipfile.ZipFile(path) as z:
                # manifest 是 CRLF，(.*)$ 会把 \r 留在值上 —— 不 strip 就比不出相等
                return {k: v.strip() for k, v in re.findall(
                    r'(?m)^([A-Za-z][A-Za-z-]+):\s*(.*?)\s*$',
                    z.read('META-INF/MANIFEST.MF').decode('utf-8', 'replace'))}
        nm, dm = mf(jar_path), mf(dev_jar_path)
        mfdiff = sorted(k for k in set(nm) | set(dm) if nm.get(k) != dm.get(k))
        check(nm.get('Implementation-Version') == '%s-netease' % version
              and set(mfdiff) <= {'Implementation-Version', 'Implementation-Timestamp'},
              'manifest 里只有版本与时间戳变（其余字段两份一致）',
              'Implementation-Version %s → %s；不同的键 %s'
              % (dm.get('Implementation-Version'), nm.get('Implementation-Version'), mfdiff or '无'))
        strip = lambda s: '\n'.join(l for l in s.splitlines() if not re.match(r'^\s*version\s*=', l))
        check(strip(net_toml) == strip(dev_toml), '两份 mods.toml 只差 version 那一行',
              '开发包 %s / 网易包 %s' % (dev_ver, net_ver))
    else:
        check(False, '开发包在场（用来做逐条目 CRC 的同源核对）', dev_jar_path)
    with zipfile.ZipFile(jar_path) as z:
        names = set(z.namelist())
        # 硬断言：网易客户端一旦真的去用包内 jarjar 就会静默退出
        jarjar = sorted(n for n in names if n.startswith('META-INF/jarjar/'))
        check(not jarjar, '本模组 jar 不含 jar-in-jar（网易客户端会静默退出）',
              ', '.join(jarjar[:3]) if jarjar else '干净')
        toml_out = z.read('META-INF/mods.toml').decode('utf-8', 'replace').replace(' ', '')
        check('modId="%s"' % MOD_ID in toml_out, '包内 mods.toml 的 modId == %s' % MOD_ID)
        check('modId="%s"' % REQUIRED_DEP in toml_out,
              'mods.toml 仍声明 %s 依赖（所以要并列装它）' % REQUIRED_DEP)
        check(re.search(r'modId="%s"\s*\n\s*mandatory=true' % REQUIRED_DEP, toml_out) is not None,
              '%s 依赖仍是 mandatory=true' % REQUIRED_DEP)

    if not check(os.path.isfile(dep_path), '依赖 jar 存在', dep_path):
        return
    with zipfile.ZipFile(dep_path) as z:
        names = set(z.namelist())
        has_toml = 'META-INF/mods.toml' in names
        check(has_toml, '依赖 jar 是有效 mod 包（含 mods.toml）', os.path.basename(dep_path))
        toml = z.read('META-INF/mods.toml').decode('utf-8', 'replace') if has_toml else ''
        mod_id = re.search(r'(?m)^\s*modId\s*=\s*"([^"]+)"', toml)
        ver_id = re.search(r'(?m)^\s*version\s*=\s*"([^"]+)"', toml)
        check(bool(mod_id) and mod_id.group(1) == REQUIRED_DEP,
              '依赖 jar 的 modId == %s' % REQUIRED_DEP, mod_id.group(1) if mod_id else '读不到')
        check(bool(ver_id) and ver_id.group(1) == geckolib_version,
              '依赖 jar 版本 == gradle.properties 的 geckolib_version', geckolib_version)
        hits = 0
        for n in [x for x in names if x.endswith('.class')][:40]:
            if SRG_RE.search(z.read(n).decode('latin-1')):
                hits += 1
        check(hits > 0, '依赖 jar 是线上生产版（抽样含 SRG 符号）',
              '40 个 class 中 %d 个含 m_/f_/y_ 编号符号' % hits)
        check('LICENSE' in names, '依赖 jar 自带 LICENSE（MIT 随包义务随之满足）')
        # 依赖包的身份：**md5 不是稳定指纹** —— 上游 4.8.4 存在两个构建（443 条目逐字节相同，
        # 只有 manifest 的 Implementation-Timestamp 相差 47 秒）。核验认「条目数 + 时间戳 + modId/版本」。
        mf = z.read('META-INF/MANIFEST.MF').decode('utf-8', 'replace') if 'META-INF/MANIFEST.MF' in names else ''
        ts = re.search(r'Implementation-Timestamp:\s*(\S+)', mf)
        print('  依赖包身份：%d 条目 · %s · md5 %s'
              % (len(names), ts.group(1) if ts else '(无 Implementation-Timestamp)', md5(dep_path)))


def deploy(jar_paths):
    """装载到网易客户端：同名的旧包先挪到 **mods/ 同级** 的 mods_backup/（保 3 份）。
    备份绝不放进 mods/ —— Forge 会递归扫描该目录，重复模组直接崩。
    两个包必须**同时**在场：本模组是 mandatory 依赖 geckolib，缺一个就加载失败。"""
    print('== 3/4 部署到网易客户端 ==')
    if not os.path.isdir(NET_MODS):
        raise SystemExit('找不到网易客户端 mods/：%s' % NET_MODS)

    backup_dir = os.path.join(os.path.dirname(os.path.abspath(NET_MODS)), 'mods_backup')
    expected = {os.path.basename(p) for p in jar_paths}
    moved = []
    for name in sorted(os.listdir(NET_MODS)):
        if name.endswith('.jar') and (name.startswith(PREFIX) or name.startswith('geckolib-')):
            src = os.path.join(NET_MODS, name)
            if not os.path.isdir(backup_dir):
                os.makedirs(backup_dir)
            dst = os.path.join(backup_dir, name)
            if os.path.exists(dst):
                os.remove(dst)
            try:
                shutil.move(src, dst)
            except PermissionError:
                # 游戏没退出时 jar 被进程持久持有（禁删/改名，但允许写入）——
                # 此时绝不能继续拷新包：新旧同 modId 并存会让客户端重复 mod 直接崩
                check(False, '旧包挪不动（游戏可能还在运行）', name + ' —— 请完全退出客户端后重跑')
                return
            moved.append(name)
    # mods_backup/ 只保 3 份（按修改时间留最新）
    if os.path.isdir(backup_dir):
        olds = sorted((os.path.join(backup_dir, f) for f in os.listdir(backup_dir) if f.endswith('.jar')),
                      key=lambda p: os.path.getmtime(p), reverse=True)
        for p in olds[3:]:
            os.remove(p)
    print('  挪走旧包：%s%s' % (', '.join(moved) if moved else '（无）',
                            '   →  备份在 %s' % backup_dir if moved else ''))

    for p in jar_paths:
        dst = os.path.join(NET_MODS, os.path.basename(p))
        shutil.copy2(p, dst)
        check(md5(p) == md5(dst), '部署后 md5 一致', os.path.basename(dst))
        print('  装入：%s' % os.path.basename(dst))

    present = {n for n in os.listdir(NET_MODS)
               if n.endswith('.jar') and (n.startswith(PREFIX) or n.startswith('geckolib-'))}
    check(present == expected, 'mods/ 里恰好是这一个模组 + 一个依赖 jar',
          ', '.join(sorted(present)) or '（无）')


def main():
    print('网易 Java 版出货（中国版 1.20 = MC 1.20.1 + Forge 47.3.0）')
    no_deploy = '--no-deploy' in sys.argv
    version = read_version()
    geckolib_version = read_geckolib_version()
    jar_name = '%s%s-netease.jar' % (PREFIX, version)
    dev_jar = os.path.join(LIBS, '%s%s.jar' % (PREFIX, version))
    dep_name = 'geckolib-forge-1.20.1-%s.jar' % geckolib_version
    jar_path = os.path.join(LIBS_DEP, jar_name)
    dep_path = os.path.join(LIBS_DEP, dep_name)
    print('  两个产物：%s  +  %s' % (jar_name, dep_name))

    if '--no-build' not in sys.argv:
        build(version)
    else:
        print('== 1/4 构建 ==  （--no-build，跳过）')

    if not check(os.path.isfile(jar_path), '模组产物存在', jar_path):
        finish()
        return
    inspect(jar_path, dev_jar, dep_path, geckolib_version, version)
    if not os.path.isfile(dep_path):
        finish()
        return
    if no_deploy:
        print('== 3/4 部署 ==  （--no-deploy，跳过装机；两个产物就在 %s）' % LIBS_DEP.replace('\\', '/'))
        print('== 4/4 验收指引 ==  （未装机，无日志可读；装机后按常规标准验收）')
        finish()
        return
    deploy([jar_path, dep_path])

    print('== 4/4 验收指引 ==')
    print('  1) MCStudio 里启动一次 Java 版 1.20 客户端（Forge 没有热重载，必须完全退出再开）')
    print('  2) 回读 **DEBUG 级**日志（latest.log 是 INFO 级，永远没有模组发现段）：')
    print('     %s/debug-N.log.gz（按修改时间取最新一份）' % os.path.dirname(LOG).replace('\\', '/'))
    print('     通过标准(两条)：Found valid mod file %s  +  Found 0 mod requirements missing' % jar_name)
    print('     反例 = Missing or unsupported mandatory dependencies ... \'geckolib\'')
    finish()


def finish():
    print('-' * 68)
    if FAILURES:
        print('结果：%d 项判定中 %d 项失败' % (CHECKS, len(FAILURES)))
        for f in FAILURES:
            print('  ✗ ' + f)
        sys.exit(1)
    print('结果：%d 项判定全过 ✓' % CHECKS)


if __name__ == '__main__':
    main()
