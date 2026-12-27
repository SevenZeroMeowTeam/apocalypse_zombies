"""网易 Java 版 API 面自检：开发机编译用的 Forge 版本 vs 网易客户端实际运行的 Forge 版本。

背景（见 docs/wiki/10-网易Java版适配.md）：本仓库用 Forge `47.4.0` 编译，网易中国版 Java 版 1.20
客户端跑的是 **`47.3.0`**，两份 jar 都在本机。MC（1.20.1）与 GeckoLib（4.8.4）两边同版本，
所以唯一的运行时兼容风险 = **我们用到了只在 47.4.x 才有的 Forge API**。

两级判定，全部硬断言：

 1. **类面**：全项目 `net.minecraftforge.*` import 逐个必须在**平台侧 jar 集合**里存在。
    平台侧不止 universal：`eventbus` / `fmlcore` / `javafmllanguage` / `mergetool-api`（`Dist` 注解在这儿）
    都是独立 jar，所以要按整个 `libraries/net/minecraftforge/` 一起找。
 2. **成员面**：只查「自 `--since` 基线以来被改动的源文件」涉及的 Forge 类，
    `javap` 两侧声明的成员做差集；dev-only 成员再回源码 grep 是否真的被引用。
    —— 类在场不代表方法在场（47.3→47.4 之间加过方法），6.13/6.14/6.15 这种
    「纯客户端渲染 + 网络包」改动真正的风险点在这一级。

用法
----
    python tools/check_netease_api.py                 # 类面 + 成员面（基线 9833b19 = 6.11.1，上次装机的网易版）
    python tools/check_netease_api.py --since dd414c7 # 换基线（只核对最近一次发版以来的改动）
    python tools/check_netease_api.py --class-only    # 只跑第 1 级（不启 javap，秒出）

判定不过 = 退出码非 0，与 tools/ 其余门禁一致。
"""
import argparse
import glob
import os
import re
import subprocess
import sys
import zipfile

try:
    sys.stdout.reconfigure(encoding='utf-8', errors='replace')
except Exception:
    pass

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'src', 'main', 'java')

# 平台侧 = 网易客户端自己那套 libraries（真机跑的就是这些）
PLAT_ROOT = r'F:\MCStudioDownload\game\.minecraft\libraries\net\minecraftforge'
# 开发侧 = 编译期用的 47.4.0 那批产物（forge_gradle 缓存 + modules-2 里的 fmlcore/eventbus…）
DEV_GLOBS = [
    os.path.expandvars(r'%USERPROFILE%\.gradle\caches\forge_gradle\maven_downloader\net\minecraftforge')
    + r'\**\*-47.4.0*.jar',
    os.path.expandvars(r'%USERPROFILE%\.gradle\caches\forge_gradle\minecraft_user_repo\net\minecraftforge')
    + r'\**\*.jar',
    os.path.expandvars(r'%USERPROFILE%\.gradle\caches\modules-2\files-2.1\net.minecraftforge')
    + r'\{fmlcore,fmlloader,javafmllanguage,eventbus,forgespi,mergetool,accesstransformers}\**\*.jar',
]
DEFAULT_SINCE = '9833b19'  # 6.11.1 —— 网易线上一次核验并装机的版本

IMPORT_RE = re.compile(r'^\s*import\s+(?:static\s+)?(net\.minecraftforge\.[A-Za-z0-9_.]+)\s*;', re.M)
# 版本号后缀相同的两侧产物才可比（eventbus 6.0.5 == 6.0.5，不必做成员差集）
VER_RE = re.compile(r'-(\d[\w.]*(?:-api)?)\.jar$')

FAILURES = []
CHECKS = 0


def check(ok, label, detail=''):
    global CHECKS
    CHECKS += 1
    print('  [%s] %s%s' % ('OK  ' if ok else 'FAIL', label, ('  —— ' + detail) if detail else ''))
    if not ok:
        FAILURES.append(label)
    return ok


def collect(patterns):
    """side -> {jar 路径: class 条目集合}，顺手把 -sources / -javadoc / 非 47.4.0 的杂包剔掉。"""
    out = {}
    for pat in patterns:
        for jar in glob.glob(pat, recursive=True):
            base = os.path.basename(jar)
            if base.endswith(('-sources.jar', '-javadoc.jar', '-decomp.jar', '-inject_src.jar',
                              '-patches.jar')):
                continue
            try:
                with zipfile.ZipFile(jar) as z:
                    out[jar] = {n for n in z.namelist() if n.endswith('.class')}
            except (OSError, zipfile.BadZipFile):
                continue
    return out


def resolve(fqn, entries):
    """import 的 FQN -> jar 里的 class 条目名（内部类 `Outer.Inner` -> `Outer$I.class`，
    静态成员 import 则逐段丢掉尾部）。"""
    parts = fqn.split('.')
    for cut in range(len(parts), 2, -1):
        cand = '/'.join(parts[:cut])
        if cut < len(parts):
            cand += '$' + '$'.join(parts[cut:])
        if cand + '.class' in entries:
            return cand + '.class'
    return None


def find_side(fqn, side):
    for jar, entries in side.items():
        e = resolve(fqn, entries)
        if e:
            return jar, e
    return None, None


def member_names(fqn, side):
    """javap -p 该类的声明成员名集合（方法名 + 字段名，不带签名）。"""
    cp = ';'.join(side)
    r = subprocess.run(['javap', '-p', '-cp', cp, fqn], capture_output=True, text=True)
    if r.returncode != 0:
        return None
    names = set()
    simple = fqn.rsplit('.', 1)[-1]
    for raw in r.stdout.splitlines():
        line = raw.strip().rstrip('{').strip()
        if not line.endswith(';'):
            continue
        body = line[:-1].strip()
        m = re.search(r'([A-Za-z_$][\w$]*)\s*\(', body)
        if m:
            if m.group(1) != simple:   # 构造器行不算成员（两侧类名本来就一样）
                names.add(m.group(1))
            continue
        m = re.search(r'([A-Za-z_$][\w$]*)$', body)
        if m:
            names.add(m.group(1))
    return names


def git_changed(base):
    tracked = subprocess.run(['git', 'diff', '--name-only', base, 'HEAD', '--', 'src/main/java'],
                             cwd=ROOT, capture_output=True, text=True)
    if tracked.returncode != 0:
        raise SystemExit('git diff 失败：' + tracked.stderr.strip())
    files = [l.strip().strip('"') for l in tracked.stdout.splitlines() if l.strip().endswith('.java')]
    status = subprocess.run(['git', 'status', '--porcelain=v1', '--', 'src/main/java'],
                            cwd=ROOT, capture_output=True, text=True)
    fresh = []
    for line in status.stdout.splitlines():
        p = line[3:].strip().strip('"')
        if p.endswith('.java') and p not in files:
            fresh.append(p)
            files.append(p)
    return files, fresh


def references(files, name):
    """改动过的源码里有没有 `.name(` / `.name.` 这样的引用（宽松匹配，命中再人工看）。"""
    pat = re.compile(r'[^\w$]' + re.escape(name) + r'\s*\(')
    for rel in files:
        p = os.path.join(ROOT, rel.replace('/', os.sep))
        try:
            with open(p, encoding='utf-8', errors='replace') as f:
                if pat.search(f.read()):
                    return os.path.basename(rel)
        except OSError:
            continue
    return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--since', default=DEFAULT_SINCE)
    ap.add_argument('--class-only', action='store_true')
    args = ap.parse_args()

    plat = collect([PLAT_ROOT + r'\**\*.jar'])
    dev = collect(DEV_GLOBS)
    if not check(bool(plat), '网易客户端 Forge jar 在场', PLAT_ROOT):
        return finish()
    if not check(bool(dev), '开发机 Forge 47.4.0 jar 在场', '%d 个 jar' % len(dev)):
        return finish()

    all_java = []
    for dirpath, _, files in os.walk(SRC):
        for fn in files:
            if fn.endswith('.java'):
                all_java.append(os.path.join(dirpath, fn))
    imp_map = {}
    for p in all_java:
        with open(p, encoding='utf-8', errors='replace') as f:
            imp_map[os.path.relpath(p, ROOT).replace(os.sep, '/')] = set(IMPORT_RE.findall(f.read()))
    all_imports = sorted({i for s in imp_map.values() for i in s})
    print('  全项目 forge import：%d 个 · 平台侧 %d 个 jar · 开发侧 %d 个 jar'
          % (len(all_imports), len(plat), len(dev)))

    print('== 1/2 类面：每个 forge import 都要在平台 jar 集合里存在 ==')
    missing = [i for i in all_imports if find_side(i, plat)[0] is None]
    check(not missing, '平台 47.3.0 缺类',
          ', '.join(missing[:6]) if missing else '零缺失（%d 个类全部命中）' % len(all_imports))

    files, fresh = git_changed(args.since)
    delta = sorted({i for rel in files for i in imp_map.get(rel, set())})
    print('== 2/2 成员面：自 %s 起改动的 %d 个源文件、涉及 %d 个 forge 类 ==' % (args.since, len(files), len(delta)))
    if fresh:
        print('  含未提交的工作区新增：%s' % ', '.join(os.path.basename(p) for p in fresh))
    if args.class_only:
        print('  （--class-only，跳过 javap）')
        return finish()

    risky, skipped, compared = [], 0, 0
    for fqn in delta:
        pj, pe = find_side(fqn, plat)
        dj, de = find_side(fqn, dev)
        if not pj or not dj:
            skipped += 1
            continue
        pv, dv = VER_RE.search(os.path.basename(pj)), VER_RE.search(os.path.basename(dj))
        if pv and dv and pv.group(1) == dv.group(1):
            continue  # 两侧同一个上游构件（eventbus 6.0.5 等），成员面不可能有差
        mp, md = member_names(fqn, plat), member_names(fqn, dev)
        if mp is None or md is None:
            check(False, 'javap 读取失败', fqn)
            continue
        compared += 1
        only_dev = sorted(md - mp)
        hits = [(n, references(files, n)) for n in only_dev]
        used = [(n, f) for n, f in hits if f]
        if used:
            risky.append((fqn, used))
            print('  !! %s：dev-only 成员被引用 -> %s'
                  % (fqn, ', '.join('%s (%s)' % (n, f) for n, f in used)))
        elif only_dev:
            print('  . %s：dev-only 成员 %s（本项目未引用）' % (fqn, ', '.join(only_dev[:5])))
    print('  实际做了成员差集：%d 个类 · 同版本构件跳过：%d' % (compared, skipped))
    check(not risky, '引用了 47.4.0 才有、平台 47.3.0 没有的 Forge 成员',
          '%d 个类命中' % len(risky) if risky else '零命中（成员面与平台一致）')
    return finish()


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
