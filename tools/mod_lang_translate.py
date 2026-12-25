#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把整合包里其它模组的英文词条补成中文，产出运行时用的词条补丁表。

    python tools/mod_lang_translate.py --report          # 只看覆盖率与漏网词
    python tools/mod_lang_translate.py --write           # 生成补丁表 + 审阅报告
    python tools/mod_lang_translate.py --check           # 门禁：本实例算得出的每一条是否仍与表一致
    python tools/mod_lang_translate.py --write --dump-unknown

「精准」靠这几条硬规矩，宁可显示英文也不编中文：
  1. 只补「这个实例里没有任何 jar 给过 zh_cn」的键 —— 模组自带的官方中文优先，玩家资源包
     的中文也优先（运行时再 putIfAbsent 兜一层）；
  2. 只处理会显示给玩家的键（物品 / 方块 / 实体 / 创造标签页 / 标签 / 进度标题），
     跳过提示框、按钮、进度描述那种整句文案（KEY_BLOCK）；
  3. 逐词匹配词表，**每个英文词都必须被认出**才产出；词表查不到、又带 the/of/with/consume
     这类虚词或动词痕迹的（reject_words），整条放弃 —— 词序重组不是翻译，是猜；
  4. 确实是名字的拉丁词才原样保留：全大写缩写（RPM）、驼峰（HarvestCraft）与 proper_nouns
     里登记的造材 / 菜名（Distolium、Battenberg）。句子开头的普通词（Got / Beware）不算专名，
     否则 "Got Wood?" 会被拼成「Got 木质」这种半英半中的垃圾；
  5. 有歧义的词（lime=酸橙 / 黄绿色）用 namespace_terms 按该模组的用法覆盖，
     entity.chicken 是「鸡」而 item 里是「鸡肉」，用 key_terms 按键前缀覆盖。

产物 entries.json 由客户端 AutoLangPatch 在每次资源重载后写进 Language 的词条表。
覆盖率与漏网词见 art/lang/auto_lang_report.md（--report 重写它）。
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
sys.path.insert(0, str(ROOT / 'tools'))

from cat_girl_recipes_sync import discover_mods_dir  # noqa: E402  复用同一套实例判据

GLOSSARY = ROOT / 'art' / 'lang' / 'glossary.json'
SHIPPED = (ROOT / 'src' / 'main' / 'resources' / 'data' / 'apocalypse_zombies'
           / 'auto_lang' / 'entries.json')
REPORT = ROOT / 'art' / 'lang' / 'auto_lang_report.md'

LANG_RE = re.compile(r'^assets/([^/]+)/lang/(en_us|zh_cn)\.json$')
SELF_NS = {'minecraft', 'apocalypse_zombies'}

# 会显示给玩家的键前缀
DISPLAY_PREFIX = ('item.', 'block.', 'entity.', 'fluid.', 'itemType.', 'itemGroup.',
                  'createItemGroup.', 'tag.', 'effect.', 'potion.', 'death.')
# 进度只取标题；描述是整句子，词序重组做不准
ADV_RE = re.compile(r'^advancements\..*\.(title|subtitle)$')

PLACE = re.compile(r'%\d*\$?[sdfx]|%%')
# 说明文字、按钮、提示框不是名字，逐词拼出来只会得到怪话
KEY_BLOCK = ('.tooltip', '.message', '.description', '.desc', '.button',
             '.chat', '.command', '.info', '.label', '.format', '.subtitle')
# 连字符当分隔：Diamond-Coated 要拆成 diamond + coated，否则整批「X 涂层」装备名全丢
WORD_RE = re.compile(r"[A-Za-z][A-Za-z']*")
CJK = '一-鿿'
CJK_RE = re.compile('[%s]+' % CJK)


# ---------------------------------------------------------------- 扫描

def scan(mods_dir):
    """读 mods/ **顶层** jar 的 lang。Forge 47.4.32 实测只枚举顶层（mods/bak 里的模组一次
    都没进候选表），连子目录一起扫会把玩家停用的模组当成在用模组，凭空造出一堆词条。"""
    en_by_ns, zh_by_ns, home = {}, {}, {}
    jars = sorted(f for f in os.listdir(mods_dir)
                  if os.path.isfile(os.path.join(mods_dir, f)) and f.lower().endswith('.jar'))
    for name in jars:
        try:
            with zipfile.ZipFile(os.path.join(mods_dir, name)) as z:
                for n in z.namelist():
                    m = LANG_RE.match(n)
                    if not m:
                        continue
                    ns, code = m.group(1), m.group(2).lower()
                    if code not in ('en_us', 'zh_cn'):
                        continue
                    try:
                        data = json.loads(z.read(n).decode('utf-8', 'replace'))
                    except Exception:
                        continue
                    if not isinstance(data, dict):
                        continue
                    dst = en_by_ns if code == 'en_us' else zh_by_ns
                    for k, v in data.items():
                        if isinstance(v, str):
                            dst.setdefault(ns, {})[k] = v
                    if code == 'en_us':
                        home.setdefault(ns, name)
        except Exception as exc:
            print('  跳过 %s（%s）' % (name, exc))
    return en_by_ns, zh_by_ns, home, jars


# ---------------------------------------------------------------- 词表与挖掘

def load_glossary():
    g = json.loads(GLOSSARY.read_text(encoding='utf-8'))
    terms = {k.lower(): v for k, v in g.get('terms', {}).items()}
    by_ns = {ns: {k.lower(): v for k, v in m.items()}
             for ns, m in g.get('namespace_terms', {}).items() if m}
    key_terms = {k: {t.lower(): v for t, v in m.items()}
                 for k, m in g.get('key_terms', {}).items() if m}
    reject = {w.lower() for w in g.get('reject_words', [])}
    return (g, terms, by_ns, key_terms, reject,
            int(g.get('max_words', 6)), set(g.get('skip_namespaces', [])))


def mine(en_by_ns, zh_by_ns, terms, min_count=3):
    """从「同一键在官方 en_us 与官方 zh_cn 里都有」的对照里挖译名。

    三种挖法，都要求挖出来的是纯汉字、且多数样本一致：
      1. 整条单词：英文就一个词（Quinoa → 藜麦）；
      2. 首 / 尾对齐：一批短语同以一个英文词开头（结尾），中文也同以一段开头（结尾）；
      3. 剥件法：英文尾词是已知部件（Wood / Slab / Fence Gate …）且中文正好以该部件译名
         结尾时，中文头部就是首个词的译名 —— 树种名、材料名就是这样嵌在条目里的。
         剥件要跑两轮：先靠手写词表剥出部件，家族名才解锁，家族名再解锁更多部件。
    """
    pairs = []
    for ns, zhm in zh_by_ns.items():
        edm = en_by_ns.get(ns, {})
        for key, zh in zhm.items():
            en = edm.get(key)
            if not en or '§' in en or PLACE.search(en) or PLACE.search(zh):
                continue
            v = zh.strip()
            words = [w.lower() for w in WORD_RE.findall(en)]
            if not v or len(v) > 12 or not words:
                continue
            pairs.append((words, v))

    out = {}

    def pick(groups):
        """取一致的那一个：最高频至少 2 次，且没有几乎同样频繁的另一种译法。"""
        got = 0
        for w, c in groups.items():
            if w in out:
                continue
            rank = c.most_common(2)
            top, n = rank[0]
            if n >= 2 and (len(rank) == 1 or rank[1][1] * 2 < n) and CJK_RE.fullmatch(top):
                out[w] = top
                got += 1
        return got

    single = defaultdict(Counter)
    for words, v in pairs:
        if len(words) == 1:
            single[words[0]][v] += 1
    n1 = pick(single)

    def align(side):
        groups = defaultdict(list)
        for words, v in pairs:
            if len(words) >= 2:
                groups[words[0] if side == 'head' else words[-1]].append(v)
        for w, strs in groups.items():
            if w in out or len(strs) < min_count:
                continue
            ref = min(strs, key=len)
            for cut in range(len(ref), 0, -1):
                aff = ref[:cut] if side == 'head' else ref[-cut:]
                if not all((s.startswith(aff) if side == 'head'
                            else s.endswith(aff)) for s in strs):
                    continue
                if (cut > 6 or not CJK_RE.fullmatch(aff)
                        or any(not (s[cut:] if side == 'head' else s[:-cut]).strip()
                               for s in strs)):
                    break
                out[w] = aff
                break

    align('tail')
    n2 = len(out) - n1

    def known(tail):
        """尾词逐词查（含单数折叠），拼起来应当正好是中文里的连续一段。"""
        seg = ''
        for tw in tail:
            for cand in fold_candidates(tw):
                if cand in terms or cand in out:
                    seg += terms.get(cand) or out[cand]
                    break
            else:
                return None
        return seg

    n3 = 0
    for _ in range(2):
        groups = defaultdict(Counter)
        for words, v in pairs:
            for k in (1, 2, 3):
                if len(words) - k != 1:
                    continue
                tz = known(words[len(words) - k:])
                if not tz or not v.endswith(tz):
                    continue
                head = v[:-len(tz)]
                if CJK_RE.fullmatch(head) and len(head) <= 6:
                    groups[words[0]][head] += 1
        n3 += pick(groups)
    mine.stats = (n1, n2, n3)
    return out



def table_for(ns, terms, mined, by_ns, key_prefix=None, key_terms=None):
    """挖掘译名 < 手写词表 < 命名空间覆盖 < 键前缀覆盖。"""
    merged = dict(mined)
    merged.update(terms)
    merged.update(by_ns.get(ns, {}))
    if key_prefix and key_terms:
        merged.update(key_terms.get(key_prefix, {}))
    return {tuple(k.split()): v for k, v in merged.items() if v or k}


# ---------------------------------------------------------------- 逐词组合

def is_proper(raw, keep):
    """只认「确实是名字」的大写词：全大写缩写（RPM）、驼峰（HarvestCraft），以及词表里
    显式列出的专名（Ultimarium、Battenberg）。句子开头的普通词（Got / Beware）不算 ——
    否则 "Got Wood?" 会被拼成「Got 木质」这种半英半中的垃圾。"""
    if len(raw) < 2 or not raw[0].isupper():
        return False
    return raw[1:].isupper() or any(c.isupper() for c in raw[1:]) or raw.lower() in keep



def fold_candidates(w):
    yield w
    yield re.sub(r'ies$', 'y', w)
    if w.endswith('s'):
        yield w[:-1]
    if w.endswith('es'):
        yield w[:-2]


def lookup(words, i, table):
    """从第 i 个词起做最长匹配（多词词条优先），返回 (长度, 中文) 或 None。"""
    for L in (4, 3, 2, 1):
        keys = tuple(words[i:i + L])
        if len(keys) < L:
            continue
        if keys in table:
            return L, table[keys]
        if L == 1:
            for cand in fold_candidates(keys[0]):
                if (cand,) in table:
                    return 1, table[(cand,)]
        else:
            for cand in fold_candidates(keys[-1]):
                folded = keys[:-1] + (cand,)
                if folded in table:
                    return L, table[folded]
    return None


def word_spans(value):
    """英文词的位置，跳过 %s / %1$s 占位符 —— 不跳的话占位符的 s 会被当成一个单词。"""
    blocked = [(m.start(), m.end()) for m in PLACE.finditer(value)]
    out = []
    for m in WORD_RE.finditer(value):
        if not any(a <= m.start() < b for a, b in blocked):
            out.append((m.start(), m.group(0)))
    return out


def translate(value, table, reject, max_words, keep):
    """返回 (可产出, 中文, 未认出的词, 判为整句的虚词)。

    查词顺序是「先词表，再虚词表」：water / rose / fish 这类既在 reject_words 里、
    又有译名的词按译名走（它们在物品名里就是名词），而 the / of / on 没有译名，
    出现即说明这条是句子，整条放弃。
    """
    spans = word_spans(value)
    words = [s[1].lower() for s in spans]
    if not words:
        return False, '', [], []
    if len(words) > max_words:
        return False, '', [], ['<过长 %d>' % len(words)]
    pieces = []
    unknown = []
    rejected = []
    cursor = 0
    i = 0
    while i < len(spans):
        start, raw = spans[i]
        hit = lookup(words, i, table)
        if hit is not None:
            L, zh = hit
            end = spans[i + L - 1][0] + len(spans[i + L - 1][1])
            pieces.append(value[cursor:start])
            pieces.append(zh)
            cursor = end
            i += L
            continue
        if is_proper(raw, keep):
            pieces.append(value[cursor:start])
            pieces.append(raw)
            cursor = start + len(raw)
            i += 1
            continue
        low = raw.lower()
        for cand in fold_candidates(low):
            if cand in reject:
                rejected.append(cand)
                break
        else:
            unknown.append(low)
        pieces.append(value[cursor:start])
        pieces.append(raw)
        cursor = start + len(raw)
        i += 1
    pieces.append(value[cursor:])
    text = ''.join(pieces)
    # 原文里词与词之间的空格 / 连字符是西文排版，中文之间不该留
    text = re.sub(r'(?<=[%s])[- \u00a0]+(?=[%s])' % (CJK, CJK), '', text)
    text = re.sub(r'(?<=[%s])[- \u00a0]+(?=[A-Za-z])' % CJK, ' ', text)
    text = re.sub(r'(?<=[A-Za-z0-9])[-\u00a0]+(?=[%s])' % CJK, ' ', text)
    text = re.sub(r'[ \t]{2,}', ' ', text).strip()
    ok = (not unknown and not rejected and re.search('[%s]' % CJK, text) is not None
          and text != value.strip())
    return bool(ok), text, unknown, rejected


# ---------------------------------------------------------------- 主流程

def build(args, terms, by_ns, key_terms, reject, max_words, skip_ns, keep):
    mods_dir = discover_mods_dir(args.mods_dir)
    if not mods_dir or not os.path.isdir(str(mods_dir)):
        print('找不到游戏实例 mods/ —— 用 --mods-dir 指定，不生成半张表。')
        return None
    en_by_ns, zh_by_ns, home, jars = scan(mods_dir)
    mined = mine(en_by_ns, zh_by_ns, terms)
    print('实例 %s：顶层 jar %d 个，有英文词条的命名空间 %d，手写词表 %d，'
          '挖掘译名 %d（整词 %d / 首尾对齐 %d / 剥件 %d）'
          % (mods_dir, len(jars), len(en_by_ns), len(terms), len(mined),
             mine.stats[0], mine.stats[1], mine.stats[2]))

    entries, stats = {}, {}
    unknown_words, skipped, leftovers = Counter(), Counter(), defaultdict(list)
    tables = {}
    for ns, ens in sorted(en_by_ns.items()):
        if ns in SELF_NS or ns in skip_ns:
            continue
        have = set(zh_by_ns.get(ns, {}))
        gap = {k: v for k, v in ens.items() if k not in have
               and not any(b in k for b in KEY_BLOCK)
               and (k.startswith(DISPLAY_PREFIX) or ADV_RE.match(k))}
        got = {}
        for k, v in sorted(gap.items()):
            head = k.split('.', 1)[0]
            tk = (ns, head)
            if tk not in tables:
                tables[tk] = table_for(ns, terms, mined, by_ns, head, key_terms)
            ok, zh, unk, rej = translate(v, tables[tk], reject, max_words, keep)
            if ok:
                got[k] = zh
            else:
                leftovers[ns].append((k, v))
                for u in unk:
                    unknown_words[u] += 1
                for r in rej:
                    skipped[r] += 1
        if got:
            entries[ns] = got
        stats[ns] = {'gap': len(gap), 'filled': len(got), 'jar': home.get(ns, '?')}
    return {'entries': entries, 'stats': stats, 'unknown': unknown_words,
            'skipped': skipped, 'leftovers': leftovers, 'jars': len(jars)}


def digest_of(entries):
    body = json.dumps(entries, ensure_ascii=False, sort_keys=True)
    return hashlib.sha1(body.encode('utf-8')).hexdigest()[:16]


def write_report(res):
    lines = ['# 其它模组自动补中文 —— 覆盖率与漏网清单', '',
             '> 由 `python tools/mod_lang_translate.py --write` 生成；词表在 `art/lang/glossary.json`。',
             '> 规矩：词表没覆盖到的词一律不产出（宁可显示英文，也不编中文）。', '',
             '| 命名空间 | 来自 jar | 面向玩家缺口 | 补上 | 覆盖率 |',
             '| --- | --- | --- | --- | --- |']
    for ns in sorted(res['stats'], key=lambda n: -res['stats'][n]['gap']):
        s = res['stats'][ns]
        if not s['gap']:
            continue
        lines.append('| `%s` | %s | %d | %d | %.0f%% |'
                     % (ns, s['jar'], s['gap'], s['filled'], 100 * s['filled'] / s['gap']))
    lines += ['', '## 没被认出的英文词（扩词表的靶子，按出现次数）', '',
              ', '.join('%s:%d' % (w, c) for w, c in res['unknown'].most_common(160)) or '（无）',
              '',
              '_因整句文案（含虚词/动词）主动放弃的条目，词频如下：_', '',
              ', '.join('%s:%d' % (w, c) for w, c in res['skipped'].most_common(60)) or '（无）']
    lines += ['', '## 未补上的键（每群前 40 条）']
    for ns in sorted(res['leftovers'], key=lambda n: -len(res['leftovers'][n])):
        if not res['leftovers'][ns]:
            continue
        lines += ['', '### %s（%d 条）' % (ns, len(res['leftovers'][ns]))]
        for k, v in res['leftovers'][ns][:40]:
            lines.append('- `%s` — %s' % (k, v.replace('|', '\\|')))
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    REPORT.write_text('\n'.join(lines) + '\n', encoding='utf-8')
    print('报告：%s' % REPORT)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--mods-dir', default=None)
    ap.add_argument('--write', action='store_true')
    ap.add_argument('--check', action='store_true')
    ap.add_argument('--report', action='store_true')
    ap.add_argument('--dump-unknown', action='store_true')
    args = ap.parse_args()

    try:
        sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    except Exception:
        pass
    if not GLOSSARY.is_file():
        print('缺词表 %s' % GLOSSARY)
        return 2
    (g, terms, by_ns, key_terms, reject, max_words,
     skip_ns) = load_glossary()
    keep = {w.lower() for w in g.get('proper_nouns', [])}
    res = build(args, terms, by_ns, key_terms, reject, max_words, skip_ns, keep)
    if res is None:
        return 2

    total = sum(s['filled'] for s in res['stats'].values())
    gapn = sum(s['gap'] for s in res['stats'].values())
    digest = digest_of(res['entries'])
    print('\n补词条 %d / 面向玩家缺口 %d = %.1f%%（指纹 %s）'
          % (total, gapn, 100 * total / max(1, gapn), digest))
    for ns in sorted(res['stats'], key=lambda n: -res['stats'][n]['filled']):
        s = res['stats'][ns]
        if s['gap']:
            print('  %-26s 缺口 %4d  补上 %4d  (%s)' % (ns, s['gap'], s['filled'], s['jar']))
    if args.dump_unknown:
        print('\n未认出 top 120：%s'
              % ', '.join('%s:%d' % (w, c) for w, c in res['unknown'].most_common(120)))

    if args.check:
        if not SHIPPED.is_file():
            print('FAIL 还没有补丁表：%s' % SHIPPED)
            return 1
        cur = json.loads(SHIPPED.read_text(encoding='utf-8'))
        shipped = {k: v for ns, m in (cur.get('namespaces') or {}).items()
                   for k, v in (m or {}).items()}
        # 不比指纹：开发实例 / 游玩实例的模组本来就不完全一样（52 个包 vs 59 个包），
        # 一台实例算不出整张表是正常现象。要求的是「这台实例算得出的每一条，表里那条
        # 一模一样」—— 改了词表忘了 --write 一定红，实例之间少几个模组不会假红。
        fresh = {k: v for m in res['entries'].values() for k, v in m.items()}
        drift = [(k, v, shipped.get(k)) for k, v in fresh.items() if shipped.get(k) != v]
        for k, want, got in drift[:12]:
            print('FAIL %s：本实例算出「%s」，表里是「%s」' % (k, want, got if got else '（缺）'))
        if drift:
            print('FAIL 补丁表与本实例/词表不一致（%d 条对不上）—— 跑 --write 重新生成' % len(drift))
            return 1
        if cur.get('digest') != digest_of(cur.get('namespaces') or {}):
            print('FAIL 补丁表表头指纹与内容对不上（被人手改过？）—— 跑 --write 重新生成')
            return 1
        other = len(shipped) - len(fresh)
        print('OK 补丁表与本实例一致（本实例算出 %d 条，表内共 %d 条%s，指纹 %s）'
              % (len(fresh), len(shipped),
                 '，多出的属于本实例没装的模组' if other > 0 else '',
                 cur.get('digest')))
        return 0

    if args.write or args.report:
        write_report(res)
    if args.write:
        SHIPPED.parent.mkdir(parents=True, exist_ok=True)
        payload = {'version': 1, 'tag': g.get('version_tag', ''), 'digest': digest,
                   'namespaces': res['entries']}
        SHIPPED.write_text(json.dumps(payload, ensure_ascii=False, indent=1,
                                      sort_keys=True) + '\n', encoding='utf-8')
        print('补丁表：%s（%d 条，%.1f KB）'
              % (SHIPPED, total, SHIPPED.stat().st_size / 1024))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
