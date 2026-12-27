"""网易 Java 版**字节码链接**自检：出货 jar 里对原版（`net/minecraft/…`）的每一个成员引用，
能否在网易客户端运行时那套 SRG jar 上解析到。

为什么还要这个（`check_netease_api.py` 已经管住 Forge API 面了）
--------------------------------------------------------------
`reobfJar` 之后，出货包里对所有原版方法的引用都是 SRG 名（`m_135820_` 这种）。
网易端跑的是 MC 1.20.1 + Forge 47.3.0 的 **SRG 中间态** jar，理论上名字应该一一对得上，
但 2026-12-24 那次真机翻车留下的结论是「网易端运行时的原版代码缺 ResourceLocation 在 1.19.3
才加入的那批便捷静态，一链接到就 NoSuchMethodError」（见 docs/wiki/10）。这条说法与
`javap` 直接看平台 jar 的结果冲突 —— 所以不要靠猜，把整张引用表逐条解析一遍，
剩下的风险由数据说话。

判定内容
--------
 1. 从 jar 里抽出所有 `com/apocalypse` 的 class，`javap -v -p` 读常量池的
    Methodref / InterfaceMethodref / Fieldref，只保留 owner 落在原版/`com/mojang` 命名空间的。
 2. 平台侧建索引：`client-1.20.1-*-srg.jar`（7103 个 `net/minecraft` class）+
    `libraries/net/minecraftforge/**` + `libraries/com/mojang/**` + 平台 `mods/geckolib-*.jar`，
    `javap -p -s` **批量**解析（一次 40 个类；逐类调用在 176 个 jar 的 classpath 上慢到跑不完）。
 3. 逐条按「owner 的继承链」查 (成员名, 描述符)。查不到的列出来 —— 每一条都是一个
    真机 `NoSuchMethodError` / `NoSuchFieldError` 候选，要么改源码绕开（如 `util/RLs`），
    要么确认平台侧另有同名签名。

用法
----
    python tools/check_netease_link.py                      # 自动取 build/netease/*-netease.jar
    python tools/check_netease_link.py --jar build/libs/apocalypse_zombies-6.15.0.jar
    python tools/check_netease_link.py --verbose            # 连解析成功的统计一起打

退出码非 0 = 有解析不到的引用（与 tools/ 其余门禁一致）。
"""
import argparse
import glob
import os
import re
import subprocess
import sys
import zipfile
from collections import defaultdict

try:
    sys.stdout.reconfigure(encoding='utf-8', errors='replace')
except Exception:
    pass

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
NET_GAME = r'F:\MCStudioDownload\game\.minecraft'
NET_LIBS = os.path.join(NET_GAME, 'libraries')
NET_MODS = os.path.join(NET_GAME, 'mods')
# 平台侧唯一带原版 class 的那份；-extra 只有资源，-slim 是官方名且只有 25 个类
MC_SRG = sorted(glob.glob(os.path.join(NET_LIBS, 'net', 'minecraft', 'client', '1.20.1-*',
                                       'client-*-srg.jar')))
# 我们自己的代码里 owner 前缀 -> 只有这些命名空间归「平台原版」管；
# net/minecraftforge 由 check_netease_api.py 负责（注意 net/minecraft 是 net/minecraftforge 的前缀）
OWNER_PREFIXES = ('net/minecraft/', 'com/mojang/')

REF_RE = re.compile(r'^\s*#\d+ = (Methodref|InterfaceMethodref|Fieldref)\s+#\d+\.#\d+\s+// (.+)$')
CLASS_RE = re.compile(r'^\s*#\d+ = Class\s+#\d+\s+// (\S+)$')
THIS_RE = re.compile(r'^\s*this_class:\s*#\d+\s+// (\S+)$')
DECL_KW_RE = re.compile(r'\b(?:class|interface|enum|record)\s+([\w.$]+)')
EXTENDS_RE = re.compile(r'\bextends\s+([\w.$]+)')
IMPLEMENTS_RE = re.compile(r'\bimplements\s+(.+)$')
MEMBER_RE = re.compile(r'^  (\S.*?);\s*$')
DESC_RE = re.compile(r'^    descriptor:\s*(\S+)\s*$')
GENERIC_RE = re.compile(r'<[^<>]*>')

JAR_RE = re.compile(r'apocalypse_zombies-[\d.]+-netease\.jar$')
MOD_CLASS = re.compile(r'^com/apocalypse/.*\.class$')


def javap(args):
    """跑 javap 拿 stdout；非 0 退出（类找不到等）返回 None，stderr 只在 --verbose 时打。"""
    r = subprocess.run(['javap'] + args, capture_output=True, text=True, errors='replace')
    if r.returncode != 0:
        return None
    return r.stdout


def strip_generics(text):
    prev = None
    while prev != text:
        prev = text
        text = GENERIC_RE.sub('', text)
    return text


class Platform:
    """网易运行时那套 jar 的「类 -> 声明成员」索引，按继承链解析，批量 javap + 增量缓存。"""

    def __init__(self, cp):
        self.cp = cp
        self.declared = {}     # owner -> {(name, desc)}
        self.parents = {}      # owner -> (superclass, interfaces...)
        self.missing = set()   # javap 读不到的 owner（可能是纯资源类 / 平台没有）

    def _parse(self, txt):
        """一段 `javap -p -s` 多类输出 -> {class: (members, parents)}。"""
        blocks = {}
        cur = None
        pending = None         # 刚读到的成员名，等它下一行的 descriptor
        for line in txt.splitlines():
            if not line.strip():
                continue  # javap 在成员之间空一行；顶格分支会把它误判成「类结束了」
            if not line.startswith(' '):
                pending = None
                head = line.rstrip()
                if not head.endswith('{') and head not in ('}',):
                    if not DECL_KW_RE.search(head):
                        cur = None
                    # 有些行是 `  public static final class ...`（嵌套类声明带缩进）——缩进行已排除
                m = DECL_KW_RE.search(head)
                if not m:
                    cur = None
                    continue
                cur = m.group(1).replace('.', '/')
                body = strip_generics(head)
                parents = []
                # 注意：interface 的父接口也是走 `extends A,B,C`（javap 不写 implements），
                # 所以两边都要按逗号全收 —— 只取第一个名字会把 LevelReader / BlockGetter /
                # LevelWriter 整条接口链丢掉，成片误报「成员签名不存在」
                names = []
                me = re.search(r'\bextends\s+(.+?)(?=\bimplements\b|$)', body)
                if me:
                    names += me.group(1).split(',')
                mi = IMPLEMENTS_RE.search(body)
                if mi:
                    names += mi.group(1).split(',')
                for part in names:
                    part = part.strip().rstrip('{').strip()
                    if part and re.fullmatch(r'[\w.$]+', part):
                        parents.append(part.replace('.', '/'))
                blocks.setdefault(cur, (set(), parents))
                continue
            if cur is None:
                continue
            d = DESC_RE.match(line)
            if d:
                if pending is not None:
                    blocks[cur][0].add((pending, d.group(1)))
                pending = None
                continue
            mm = MEMBER_RE.match(line)
            if not mm:
                continue
            body = mm.group(1)
            m2 = re.search(r'([A-Za-z_$][\w$]*)\s*\(', body)
            if m2:
                name = m2.group(1)
                simple = cur.rsplit('/', 1)[-1].rsplit('$', 1)[-1]
                if name.rsplit('$', 1)[-1] == simple:
                    # javap 把构造器印成 `public net.minecraft...Screen(Component);`（全限定类名 +
                    # 紧跟左括号），常量池里它却是 `"<init>"` —— 不改名，所有 new 都会误判成缺成员
                    head = strip_generics(re.sub(
                        r'^(?:public|private|protected|static|final|abstract|synchronized'
                        r'|native|default|strictfp)\s+', '', body))
                    fqn = cur.replace('/', '.')
                    if head.startswith(fqn) and (len(head) == len(fqn) or head[len(fqn)] == '('):
                        name = '<init>'
                pending = name
                continue
            m2 = re.search(r'([A-Za-z_$][\w$]*)\s*(?:=.*)?$', body)
            pending = m2.group(1) if m2 else None
        return blocks

    def preload(self, owners):
        """javap 这一批类，父类/接口发现后继续迭代，直到闭包。"""
        todo = {o for o in owners if o not in self.declared and o not in self.missing}
        while todo:
            chunk = sorted(todo)[:1200]
            found = {}
            step = 40
            for i in range(0, len(chunk), step):
                batch = chunk[i:i + step]
                txt = javap(['-p', '-s', '-cp', self.cp] + [b.replace('/', '.') for b in batch])
                if txt is None:
                    # 整批失败（多半是批次里有一个类平台侧真没有）：退化成逐个试
                    for b in batch:
                        txt = javap(['-p', '-s', '-cp', self.cp, b.replace('/', '.')])
                        if txt is None:
                            self.missing.add(b)
                        else:
                            found.update(self._parse(txt))
                    continue
                parsed = self._parse(txt)
                found.update(parsed)
                for b in batch:
                    if b not in parsed:
                        self.missing.add(b)
            nxt = set()
            for cls, (members, parents) in found.items():
                self.declared[cls] = members
                self.parents[cls] = parents
                nxt.update(parents)
            todo = {o for o in nxt if o not in self.declared and o not in self.missing}

    def chain(self, owner):
        seen, stack, out = set(), [owner], []
        while stack:
            cur = stack.pop()
            if cur in seen:
                continue
            seen.add(cur)
            out.append(cur)
            stack.extend(self.parents.get(cur, ()))
        return out

    def resolves(self, owner, name, desc):
        for cls in self.chain(owner):
            if (name, desc) in self.declared.get(cls, set()):
                return True
        return False


def refs_from_jar(jar, verbose=False):
    """出货 jar -> (引用表, 被点名的原版类集合, 我们的 class 数)。

    `javap -v` 的常量池注释就是最好读的形态：
        #31 = Methodref  #4.#30  // java/lang/Object."<init>":()V
        #63 = Fieldref   #59.#62 // net/minecraft/world/level/Level.f_46428_:Lnet/...;
    构造器名带引号，去掉后即可与 `javap -p -s` 的 `descriptor:` 行同口径比对。
    """
    with zipfile.ZipFile(jar) as z:
        classes = [n[:-6] for n in z.namelist() if MOD_CLASS.match(n)]
    refs = []
    class_refs = set()
    step = 40
    for i in range(0, len(classes), step):
        batch = classes[i:i + step]
        txt = javap(['-v', '-p', '-cp', jar] + [b.replace('/', '.') for b in batch])
        if txt is None:
            raise SystemExit('javap 读不动 %s（batch %d）' % (jar, i // step))
        cur_cls = None
        for line in txt.splitlines():
            # 归属哪个 class 只能信 this_class（`Constant pool:` / `{` 也是顶格行，
            # 拿顶格行判定会把整段常量池跳掉 —— 实测过，结果是全 0 的假通过）
            if line.startswith('Classfile'):
                cur_cls = None
                continue
            t = THIS_RE.match(line)
            if t:
                cur_cls = t.group(1)
                continue
            if cur_cls is None:
                continue
            r = REF_RE.match(line)
            if r:
                kind, ref = r.group(1), r.group(2).strip()
                # 常量池注释形如 owner.name:(Ljava/lang/String;)V 或 owner.name:Lnet/...;
                try:
                    left, desc = ref.rsplit(':', 1)
                    owner, name = left.rsplit('.', 1)
                except ValueError:
                    continue
                name = name.strip('"')
                if not owner.startswith(OWNER_PREFIXES):
                    continue
                refs.append((owner, name, 'F:' + desc if kind == 'Fieldref' else desc,
                             kind, cur_cls))
                continue
            c = CLASS_RE.match(line)
            if c and c.group(1).startswith(OWNER_PREFIXES):
                class_refs.add(c.group(1))
    if verbose:
        print('  抽引用：%d 个 class -> %d 条原版成员引用 · 点名 %d 个原版类'
              % (len(classes), len(refs), len(class_refs)))
    # 365 个类一条原版引用都抽不到 = 解析器失效，绝不能当成「全过」
    if not refs or not class_refs:
        raise SystemExit('抽到 %d 条成员引用 / %d 个类引用 —— 解析失效，请勿采信' % (len(refs), len(class_refs)))
    dedup = {}
    for owner, name, desc, kind, cls in refs:
        dedup.setdefault((owner, name, desc, kind), set()).add(cls)
    return dedup, class_refs, len(classes)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--jar', default=None)
    ap.add_argument('--verbose', action='store_true')
    args = ap.parse_args()

    jar = args.jar
    if jar:
        jar = jar if os.path.isabs(jar) else os.path.join(ROOT, jar)
    else:
        cands = [p for p in glob.glob(os.path.join(ROOT, 'build', 'netease', '*.jar'))
                 if JAR_RE.search(os.path.basename(p))]
        cands += [p for p in glob.glob(os.path.join(ROOT, 'build', 'libs', 'apocalypse_zombies-*.jar'))
                  if '-clean' not in p]
        if not cands:
            raise SystemExit('找不到待检 jar，先跑 ./gradlew jar neteaseJar，或用 --jar 指定')
        jar = max(cands, key=os.path.getmtime)
    # 顺序 = javap 的类解析优先级，照抄真机：`forge-*-client.jar` 里是**打过补丁的**原版类
    # （`getPersistentData` / `BlockTags.create` / `Explosion.getPosition` 这些 Forge 加的成员只在它里面），
    # 必须排在未打补丁的 srg jar 前面，否则会把 Forge 补丁方法误报成「平台侧不存在」
    mf_glob = os.path.join(NET_LIBS, 'net', 'minecraftforge', '**', '*.jar')
    patched = [p for p in glob.glob(mf_glob, recursive=True)
               if re.search(r'forge-[\d.]+-\d[\w.]*-client\.jar$', os.path.basename(p))]
    plat_jars = patched + list(MC_SRG)
    plat_jars += [p for p in glob.glob(mf_glob, recursive=True) if p not in patched]
    plat_jars += glob.glob(os.path.join(NET_LIBS, 'com', 'mojang', '**', '*.jar'), recursive=True)
    plat_jars += glob.glob(os.path.join(NET_MODS, 'geckolib-*.jar'))
    plat_jars = [p for p in plat_jars if not p.endswith('-sources.jar')]
    if not MC_SRG:
        raise SystemExit('平台侧原版 SRG jar 不在场：%s' % os.path.join(NET_LIBS, 'net', 'minecraft'))
    print('待检 jar：%s（%.1f MiB）' % (os.path.relpath(jar, ROOT), os.path.getsize(jar) / 1048576.0))
    print('平台侧：%d 个 jar（打补丁的原版类 = %s · 未补丁 srg 原版 = %s）'
          % (len(plat_jars), ', '.join(os.path.basename(p) for p in patched) or '缺！',
             os.path.basename(MC_SRG[0])))

    refs, class_refs, nclass = refs_from_jar(jar, args.verbose)
    print('去重后：%d 条成员引用 · 出自 %d 个类 · 点名 %d 个原版类' % (len(refs), nclass, len(class_refs)))
    owners = defaultdict(int)
    for (owner, name, desc, kind), clss in refs.items():
        owners[owner] += 1
    print('涉及 %d 个原版类，引用最多的：%s'
          % (len(owners), ', '.join('%s(%d)' % (o.rsplit('/', 1)[-1], n)
                                    for o, n in sorted(owners.items(), key=lambda kv: -kv[1])[:8])))

    # 类面（zip 名录，不启 javap）：先确认「类本身在不在」，缺类 = NoClassDefFoundError，
    # 比缺成员更致命，也解释了随后成批出现的成员解析失败
    have = set()
    for p in plat_jars:
        try:
            with zipfile.ZipFile(p) as z:
                have |= {n[:-6] for n in z.namelist() if n.endswith('.class')}
        except (OSError, zipfile.BadZipFile):
            continue
    absent = sorted(c for c in class_refs if c not in have)
    print('== 1/2 类面：%d 个被点名的原版类，平台侧缺 %d 个 ==' % (len(class_refs), len(absent)))
    for c in absent[:20]:
        print('  !! 类不在场：%s' % c)
    if len(absent) > 20:
        print('  ... 还有 %d 个' % (len(absent) - 20))

    plat = Platform(';'.join(plat_jars))
    print('== 2/2 成员面：建平台成员索引（批量 javap）==')
    plat.preload(sorted(owners))
    print('  已索引 %d 个类 · javap 读不到 %d 个' % (len(plat.declared), len(plat.missing)))

    bad = []
    for (owner, name, desc, kind), clss in sorted(refs.items()):
        real = desc[2:] if desc.startswith('F:') else desc
        if owner in plat.missing:
            bad.append((owner, name, desc, kind, clss, '平台侧没有这个类'))
        elif not plat.resolves(owner, name, real):
            bad.append((owner, name, desc, kind, clss, '成员签名在平台侧不存在'))

    print('== 成员判定：%d 条引用中 %d 条解析不到（另有 %d 个类整体缺场）=='
          % (len(refs), len(bad), len(absent)))
    by_owner = defaultdict(list)
    for item in bad:
        by_owner[item[0]].append(item)
    for owner in sorted(by_owner):
        print('  !! %s' % owner)
        for _, name, desc, kind, clss, why in sorted(by_owner[owner], key=lambda x: x[1])[:12]:
            src = ', '.join(sorted(c.rsplit('.', 1)[-1] for c in clss))[:78]
            shown = desc[2:] if desc.startswith('F:') else desc
            print('     - %s %s %s' % (kind[:-3].lower(), name, shown))
            print('       %s | 出自 %s' % (why, src))
        if len(by_owner[owner]) > 12:
            print('     ... 同类还有 %d 条' % (len(by_owner[owner]) - 12))
    if not bad:
        print('  ✓ 全部原版引用都能在网易端 SRG jar 上解析（含继承链）')
    print('-' * 68)
    if bad:
        print('结果：%d 条引用需处理 —— 绕开（如 util/RLs）或确认可用' % len(bad))
        sys.exit(1)
    print('结果：0 条未解析引用 ✓')


if __name__ == '__main__':
    main()
