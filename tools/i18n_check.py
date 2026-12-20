#!/usr/bin/env python3
"""Interface texts that would show up in English for a Russian or Portuguese user.

    python3 tools/i18n_check.py            # every language, short list
    python3 tools/i18n_check.py pt -v      # one language, with file:line for each text

The app is written in English and I18n.t looks each text up in i18n/<lang>.tsv (exact match) or
i18n/<lang>.patterns.tsv (regex, for texts with numbers and names). This reads every string literal in
the Kotlin sources and reports:

  missing   a text that looks like interface prose (or is passed to t() directly) with no translation:
            no key in <lang>.tsv and no pattern that matches it. A template such as "Synced $n chats"
            is tried with a number and a name in place of each ${...}.
  raw       a literal that reaches the screen past the translation: material Text("..."),
            contentDescription = "...", Toast.makeText, notification titles, texts and buttons.
  unused    keys in <lang>.tsv that no longer appear anywhere in the code (only with --unused).

Texts that are never shown (prompts for the agent, log lines, ids) go to tools/i18n_ignore.txt, one per
line: the exact text, re:<regex>, or file:<path under the sources> for a file with nothing for people.
In the code, a line ending with // i18n-ignore is skipped, and so is everything between
// i18n-ignore-start and // i18n-ignore-end (put those around prompts for the agent).
Exits with 1 when something is missing, so it can run before a release.
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
for src, res in (("app/src/main/java", "app/src/main/assets/i18n"), ("src/main/kotlin", "src/main/resources/i18n")):
    if os.path.isdir(os.path.join(ROOT, src)):
        SRC, I18N = os.path.join(ROOT, src), os.path.join(ROOT, res)
        break
else:
    sys.exit("no Kotlin sources found")

LANGS = sorted(f[:-4] for f in os.listdir(I18N) if f.endswith(".tsv") and "." not in f[:-4])
# files that only hold the translation machinery
SKIP_FILES = {"I18n.kt"}


def strings(code):
    """(line, text, start, end) for each "..." literal outside comments; raw \"\"\" strings are skipped."""
    out, i, n, line = [], 0, len(code), 1
    while i < n:
        ch = code[i]
        if ch == "\n":
            line += 1
            i += 1
        elif code.startswith("//", i):
            j = code.find("\n", i)
            i = n if j < 0 else j
        elif code.startswith("/*", i):
            j = code.find("*/", i + 2)
            j = n if j < 0 else j + 2
            line += code.count("\n", i, j)
            i = j
        elif code.startswith('"""', i):
            j = code.find('"""', i + 3)
            j = n if j < 0 else j + 3
            line += code.count("\n", i, j)
            i = j
        elif ch == "'":
            # a char literal: '"' must not open a string
            m = re.match(r"'(\\.|[^'\\])'", code[i:])
            i += len(m.group(0)) if m else 1
        elif ch == '"':
            j, depth, buf = i + 1, 0, []
            while j < n:
                c = code[j]
                if depth == 0 and c == "\\":
                    buf.append(code[j:j + 2])
                    j += 2
                    continue
                if depth == 0 and c == '"':
                    break
                if code.startswith("${", j):
                    depth += 1
                    buf.append("${")
                    j += 2
                    continue
                if depth and c == "}":
                    depth -= 1
                elif depth and c == "{":
                    depth += 1
                buf.append(c)
                j += 1
            out.append((line, "".join(buf), i, j + 1))
            i = j + 1
        else:
            i += 1
    # "one " + "text" over several lines is one text
    merged = []
    for lit in out:
        if merged and re.fullmatch(r"\s*\+\s*(?://[^\n]*\n\s*)?", code[merged[-1][3]:lit[2]]):
            line0, s0, a0, _ = merged[-1]
            merged[-1] = (line0, s0 + lit[1], a0, lit[3])
        else:
            merged.append(lit)
    return merged


ESC = {"\\n": "\n", "\\t": "\t", '\\"': '"', "\\\\": "\\", "\\$": "$", "\\'": "'"}


def unescape(s):
    return re.sub(r"\\.", lambda m: ESC.get(m.group(0), m.group(0)), s)


def samples(s):
    """The literal with sample values in place of templates: a number first, then a name."""
    # ${if (n == 1) "message" else "messages"} reads as the last choice
    s = re.sub(r'\$\{if \([^{}]*?\) "([^"]*)" else "([^"]*)"\}', lambda m: m.group(2).replace("$", "\\$"), s)
    parts = re.split(r"(\$\{(?:[^{}]|\{[^{}]*\})*\}|\$[A-Za-z_][A-Za-z0-9_.]*)", s)
    if len(parts) == 1:
        return [unescape(s)]
    return ["".join(unescape(p) if k % 2 == 0 else v for k, p in enumerate(parts)) for v in ("7", "Name", "7.5")]


def has_template(s):
    return bool(re.search(r"\$\{|\$[A-Za-z_]", s))


def prose(s):
    """Does this look like something a person reads? Ids, keys, paths, code and formats don't."""
    t = re.sub(r"\$\{(?:[^{}]|\{[^{}]*\})*\}|\$[A-Za-z_][A-Za-z0-9_.]*", "", s).strip()
    if len(t) < 2 or not re.search(r"[A-Za-z]{2}", t):
        return False
    if re.search(r"[А-Яа-яЁё]", t):
        return False
    if re.fullmatch(r"[a-z0-9_.\-/:@#*?=&%+\[\]()<>|\\^${},;!~ ]+", t) and " " not in t.strip():
        return False  # identifiers, keys, paths, mime types
    if re.match(r"^(https?:|file:|content:|data:|mailto:|tel:|intent:|android\.|app\.|com\.|org\.|/|\.|~)", t):
        return False
    if re.search(r"[{}<>;=]|\\[dswbS]|\(\?|::|=>|->|&&|\|\|", t):
        return False  # code, regex, html, json
    if re.fullmatch(r"[A-Z0-9_]+", t):
        return False  # CONSTANTS
    if re.fullmatch(r"[A-Z][a-z]+(?:[A-Z][a-z0-9]*)+\d*|[A-Za-z]+\d+", t):
        return False  # SettingsScreen1, screen keys and class names
    if re.fullmatch(r"#[0-9A-Fa-f]{3,8}|[Mm][\d.\s-].*|[a-z]{2}-[A-Z]{2}|[A-Z][a-z]+(?:-[A-Z][a-z]+)+|[A-Z]+-\d+|C\.UTF-8", t):
        return False  # colours, SVG paths, locales, HTTP headers, SHA-256
    if re.fullmatch(r"(?:'[^']*'|[yMdHhmsSaEkKzZ]+|[\s,.:\-/])+", t):
        return False  # date formats
    if re.fullmatch(r"(?:%[-.\d]*[a-z]|[\s/×x·]|[KMGTk]B?|ms)+", t):
        return False  # number formats
    if re.fullmatch(r"[a-z]+[A-Z][A-Za-z0-9]*", t):
        return False  # camelCase
    words = re.findall(r"[A-Za-z]+", t)
    if len(words) == 1 and t[0].islower():
        return False  # a single lowercase word is a key, unless it goes to t() directly
    return True


SINKS = [
    (re.compile(r"(?:material3\.|\b)Text\(\s*$"), "Text()"),
    (re.compile(r"contentDescription\s*=\s*$"), "contentDescription"),
    (re.compile(r"Toast\.makeText\([^,]+,\s*$"), "Toast"),
    (re.compile(r"\.set(?:ContentTitle|ContentText|SubText|Ticker|ShortCriticalText)\(\s*$"), "notification"),
    (re.compile(r"Action\.Builder\([^,]+,\s*$"), "notification button"),
    (re.compile(r"NotificationChannel\([^,]+,\s*$"), "notification channel"),
    (re.compile(r"\.setTitle\(\s*$|\.setMessage\(\s*$"), "dialog"),
    (re.compile(r"awt\.MenuItem\(\s*$"), "tray menu"),
    (re.compile(r"\bnotify\([^()]*,?\s*$"), "notification"),
]
T_CALL = re.compile(r"(?:\bI18n\.t|\bt|\btr)\(\s*$")


def load(path, regex=False):
    out = {}
    if not os.path.exists(path):
        return out
    for ln in open(path, encoding="utf-8").read().splitlines():
        if "\t" not in ln or ln.startswith("\t"):
            continue
        k, v = ln.split("\t", 1)
        if regex:
            try:
                out[k] = re.compile("^" + k.replace("(?<", "(?P<") + "$")
            except re.error:
                pass
        else:
            out[k.replace("\\n", "\n")] = v  # a line break inside a text is written as \n
    return out


def ignored():
    exact, res, files = set(), [], set()
    p = os.path.join(ROOT, "tools", "i18n_ignore.txt")
    if os.path.exists(p):
        for ln in open(p, encoding="utf-8").read().splitlines():
            if not ln.strip() or ln.startswith("# "):
                continue
            if ln.startswith("re:"):
                res.append(re.compile(ln[3:]))
            elif ln.startswith("file:"):
                files.add(ln[5:].strip())
            else:
                exact.add(ln)
    return exact, res, files


def scan(skip_files=()):
    found = []  # (file, line, text, forced, sink)
    for d, _, files in os.walk(SRC):
        for f in sorted(files):
            if not f.endswith(".kt") or f in SKIP_FILES:
                continue
            p = os.path.join(d, f)
            if os.path.relpath(p, SRC) in skip_files:
                continue
            code = open(p, encoding="utf-8").read()
            lines = code.splitlines()
            # lines between // i18n-ignore-start and // i18n-ignore-end hold text for the agent, not for people
            off, quiet = set(), False
            for k, ln in enumerate(lines, 1):
                if "// i18n-ignore-start" in ln:
                    quiet = True
                if quiet:
                    off.add(k)
                if "// i18n-ignore-end" in ln:
                    quiet = False
            for line, s, a, b in strings(code):
                last = line + code.count("\n", a, b)
                if any(k in off or lines[k - 1].rstrip().endswith("// i18n-ignore") for k in range(line, last + 1)):
                    continue
                before = code[max(0, a - 80):a]
                forced = bool(T_CALL.search(before))
                sink = next((name for rx, name in SINKS if rx.search(before)), None)
                # a raw sink is fine when the literal is wrapped: t("...") inside it
                found.append((os.path.relpath(p, ROOT), line, s, forced, sink))
    return found


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("-")]
    verbose = "-v" in sys.argv
    show_unused = "--unused" in sys.argv
    langs = args or LANGS
    exact, res, files = ignored()
    found = scan(files)
    bad = False

    raw = [(f, ln, s, sink) for f, ln, s, forced, sink in found if sink and not forced and prose(s)
           and s not in exact and not any(r.search(s) for r in res)]
    if raw:
        bad = True
        print(f"raw: {len(raw)} texts reach the screen without t()")
        for f, ln, s, sink in raw:
            print(f"  {f}:{ln}  [{sink}]  {s}")

    for lang in langs:
        d = load(os.path.join(I18N, f"{lang}.tsv"))
        keys = [ln.split("\t", 1)[0] for ln in open(os.path.join(I18N, f"{lang}.tsv"), encoding="utf-8").read().splitlines() if "\t" in ln]
        twice = sorted({k for k in keys if keys.count(k) > 1})
        if twice:
            print(f"{lang}: {len(twice)} keys written twice (the last one wins): " + ", ".join(k[:40] for k in twice))
        pats = list(load(os.path.join(I18N, f"{lang}.patterns.tsv"), regex=True).values())
        miss = {}
        for f, ln, s, forced, sink in found:
            if not (forced or prose(s)) or s in exact or any(r.search(s) for r in res):
                continue
            ok = False
            for v in samples(s):
                if v in d or v.strip() in d or (len(v) < 2) or any(p.match(v) for p in pats):
                    ok = True
                    break
            # texts glued with + are checked piece by piece; a template whose pieces are keys is fine too
            if not ok and has_template(s):
                pieces = [x.strip(" :·,.") for x in re.split(r"\$\{(?:[^{}]|\{[^{}]*\})*\}|\$[A-Za-z_][A-Za-z0-9_.]*", s)]
                ok = all((not x) or (not prose(x)) or unescape(x) in d for x in pieces) and any(pieces)
            if not ok:
                miss.setdefault(s, []).append(f"{f}:{ln}")
        if miss:
            bad = True
        print(f"{lang}: {len(d)} keys, {len(pats)} patterns, {len(miss)} texts missing")
        for s, where in sorted(miss.items(), key=lambda kv: kv[1][0]):
            print(f"  {s}" + (f"    ({', '.join(where[:3])})" if verbose else ""))
        if show_unused:
            used = {unescape(s) for _, _, s, _, _ in found}
            gone = [k for k in d if k not in used]
            print(f"{lang}: {len(gone)} keys not in the code (may still be built at runtime)")
            for k in gone:
                print(f"  {k}")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
