#!/usr/bin/env python3
"""
Lists Android framework methods/fields the app's dex calls that do not exist
in a given framework jar (for example API 26 = minSdk). Calls inside
Build.VERSION.SDK_INT checks will show up too and must be reviewed by hand.
Usage: api_check.py <dexdump -d output> <android-all jar>
"""
import re, subprocess, sys
dump, jar = sys.argv[1], sys.argv[2]
ref = re.compile(r"(invoke-\w+(?:/range)?|[is](?:get|put)[-\w]*) .*?, (L(?:android|java|javax|org/w3c|org/xml|dalvik)/[^;]+;)\.([\w$<>]+):(\S+)")
cur = None
refs = {}
for line in open(dump, encoding="utf-8", errors="replace"):
    m = re.search(r"Class descriptor\s+: '(L[^']+;)'", line)
    if m: cur = m.group(1); continue
    if not cur or not cur.startswith("Lapp/rokupad/"): continue
    m = ref.search(line)
    if m:
        op, cls, name, desc = m.groups()
        refs.setdefault((cls, name, desc, "field" if "get" in op or "put" in op else "method"), set()).add(cur)

cache = {}
def javap(classes):
    need = [c for c in classes if c not in cache]
    if not need: return
    names = [c[1:-1].replace("/", ".") for c in need]
    out = subprocess.run(["javap", "-cp", jar, "-p", "-s"] + names, capture_output=True, text=True).stdout
    for c in need: cache[c] = None
    blocks = re.split(r"\n(?=(?:[\w ]+ )?(?:class|interface) )", "\n" + out)
    for b in blocks:
        h = re.match(r"\s*(?:Compiled from.*\n)?.*?(?:class|interface) ([\w.$]+)(?:<[^{]*?>)?(?: extends ([\w.$, <>?]+?))?(?: implements ([\w.$, <>?]+?))? ?\{", b)
        if not h: continue
        cls = "L" + h.group(1).replace(".", "/") + ";"
        supers = []
        for g in (h.group(2), h.group(3)):
            if g:
                for s in re.sub(r"<[^>]*>", "", g).split(","):
                    s = s.strip()
                    if s: supers.append("L" + s.replace(".", "/") + ";")
        members = set()
        lines = b.split("\n")
        for i, l in enumerate(lines):
            d = re.match(r"\s+descriptor: (\S+)", l)
            if d and i > 0:
                prev = lines[i - 1]
                nm = re.search(r"([\w$<>]+)\(", prev)
                if nm:
                    simple = h.group(1).split(".")[-1]
                    members.add(("<init>" if nm.group(1) == simple else nm.group(1), d.group(1)))
                else:
                    f = re.search(r"([\w$]+);\s*$", prev)
                    if f: members.add((f.group(1), d.group(1)))
        cache[cls] = (supers, members)

def has(cls, name, desc, seen=None):
    seen = seen or set()
    if cls in seen: return False
    seen.add(cls)
    javap([cls])
    e = cache.get(cls)
    if e is None: return None  # class missing
    supers, members = e
    if (name, desc) in members: return True
    for s in supers + (["Ljava/lang/Object;"] if cls != "Ljava/lang/Object;" else []):
        if has(s, name, desc, seen): return True
    return False

javap(sorted({k[0] for k in refs}))
missing = 0
for (cls, name, desc, kind), users in sorted(refs.items()):
    r = has(cls, name, desc)
    if r is not True:
        missing += 1
        who = ", ".join(sorted(u.split("/")[-1].rstrip(";") for u in users))
        print(("MISSING CLASS " if r is None else "MISSING ") + f"{kind} {cls}.{name}:{desc}  (used in {who})")
print(f"{len(refs)} framework references checked, {missing} not found in {jar.split('/')[-1]}")
