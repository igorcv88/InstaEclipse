#!/usr/bin/env python3
"""Generate MenuSearchIndex.java (in-Instagram menu search) from DialogUtils.java and DownloaderLayout.java.

Each switch helper row (see switch_helpers), createSwitch and createActionRow row becomes
(label, flag, section). The section is the show*Options
method that builds it; its title and icon come from the main-menu row that opens it.
--check fails when the checked-in index is stale (run in CI).
"""
import os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
PKG = "app/src/main/java/ps/reso/instaeclipse/utils/dialog"
SRC = os.path.join(ROOT, PKG, "DialogUtils.java")
OUT = os.path.join(ROOT, PKG, "MenuSearchIndex.java")
FEATURE = os.path.join(ROOT, "app/src/main/java/ps/reso/instaeclipse/utils/feature")
FLAGS = os.path.join(FEATURE, "FeatureFlags.java")
LAYOUT = os.path.join(FEATURE, "DownloaderLayout.java")


def call_end(s, open_paren):
    """Index just past the ')' closing the '(' at open_paren (string literals skipped)."""
    depth, i, n = 0, open_paren, len(s)
    while i < n:
        c = s[i]
        if c == '"':
            i += 1
            while i < n and s[i] != '"':
                i += 2 if s[i] == "\\" else 1
        elif c == "'" and re.match(r"'(\\.|[^\\'])'", s[i:i + 4]):
            i += 3 if s[i + 1] != "\\" else 4
            continue
        elif c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0:
                return i + 1
        i += 1
    return n


def split_args(inner):
    """Top-level comma split of a call's argument text."""
    out, depth, cur, i = [], 0, [], 0
    while i < len(inner):
        c = inner[i]
        if c == '"':
            j = i + 1
            while j < len(inner) and inner[j] != '"':
                j += 2 if inner[j] == "\\" else 1
            cur.append(inner[i:j + 1])
            i = j + 1
            continue
        if c in "([{":
            depth += 1
        elif c in ")]}":
            depth -= 1
        if c == "," and depth == 0:
            out.append("".join(cur))
            cur = []
        else:
            cur.append(c)
        i += 1
    out.append("".join(cur))
    return out


def method_body(s, name):
    """Text of a (Context context) method up to the next method of the class."""
    m = re.search(r"\n    (?:private|public|static)[^\n(]*?\s%s\(Context context[^\n]*\{" % name, s)
    if not m:
        return ""
    nxt = re.search(r"\n    (?:private|public|static|/\*\*)", s[m.end():])
    return s[m.end(): m.end() + nxt.start() if nxt else len(s)]


def switch_helpers(s):
    """Every DialogUtils method that returns a ToggleRow for one saved flag, by name and argument count.

    A helper qualifies when it takes "String flag" and either "int labelRes" (the row's label) or no
    label at all while reading ExtrasFeatures (an Extras row, label 0). Wrappers that take a finished
    ToggleRow (ifSupported, needsSdk, withSummary) don't qualify: the row inside them is found itself.
    New switch helpers are picked up by this, so their rows are searchable without touching this script.
    """
    sigs = [(m.group(1), ["Context context"] + [p.strip() for p in m.group(2).split(",")], m.end())
            for m in re.finditer(r"\n    (?:private |public )?static ToggleRow (\w+)\(Context context, ([^)]*)\)\s*\{", s)]
    extras = {n for n, _, end in sigs if "ExtrasFeatures" in s[end: end + 400]}  # any overload reads it
    out = {}
    for name, params, _ in sigs:
        if any(p.startswith("ToggleRow ") for p in params) or "String flag" not in params:
            continue
        if "int labelRes" in params:
            li = params.index("int labelRes")
        elif name in extras:
            li = None
        else:
            continue
        out.setdefault(name, {})[len(params)] = (li, params.index("String flag"))
    return out


def build():
    s = open(SRC, encoding="utf-8").read()
    sigs = [(m.start(), m.group(2), m.group(1).endswith(" void")) for m in
            re.finditer(r"\n    ((?:private|public|static)[^\n(]*?)\s(\w+)\(Context context[^\n]*\{", s)]
    meths = [(st, n) for st, n, _ in sigs]

    def enclosing(pos):
        name = None
        for st, n in meths:
            if st < pos:
                name = n
        return name

    # main-menu rows: menuRow(context, R.drawable.ICON, R.string.TITLE, "key", () -> showX(context), ...)
    sections = {}
    for m in re.finditer(r'menuRow\(context, R\.drawable\.(\w+), R\.string\.(\w+), "\w+", \(\) -> (show\w+)\(context\)', s):
        sections.setdefault(m.group(3), (m.group(1), m.group(2)))
    # A helper that returns part of exactly one section's page (e.g. buildLockCard for
    # showLockOptions) counts as that section. Void helpers open their own dialog and are skipped.
    owner = {}
    for st, n, void in sigs:
        if n.endswith("Impl") and n[:-4] in sections:
            owner[n] = n[:-4]  # showXOptions(context) -> lock check -> showXOptionsImpl(context)
        if n in sections or void:
            continue
        callers = {enclosing(c.start()) for c in re.finditer(r"\b%s\(context\b" % n, s)} - {n}
        if len(callers) == 1 and next(iter(callers)) in sections:
            owner[n] = next(iter(callers))

    def section_of(pos):
        n = enclosing(pos)
        return n if n in sections else owner.get(n)

    def string_of(arg):
        """First R.string in a label argument, or in the label helper it calls (fooLabel(context))."""
        lr = re.search(r"R\.string\.(\w+)", arg)
        if not lr:
            helper = re.match(r"(\w+)\(context\)(?:\.toString\(\))?$", arg.strip())
            lr = re.search(r"R\.string\.(\w+)", method_body(s, helper.group(1))) if helper else None
        return "R.string." + lr.group(1) if lr else None

    # One pass in source order over every way a page builds a row:
    #   any ToggleRow helper with an "int labelRes" and a "String flag" parameter (flagSwitch,
    #   glassSurface, legacySwitch, and any new one), found by switch_helpers()
    #   extraSwitch(context, accent, "flag"[, after])  label resolved from ExtrasFeatures at runtime
    #   createSwitch(context, icon, accent, ...R.string.L..., FeatureFlags.flag)
    #   createActionRow(context, icon, ...R.string.L..., accent, onClick): opens a picker, a page or
    #   an action (lock code, call blocker, backup, developer tools). It has no on/off state, so its
    #   flag is "" (found by its label), or the key it is tagged with (tagRowFlag(row, "key")).
    entries, seen, seen_actions = [], set(), set()
    helpers = switch_helpers(s)
    kinds = "|".join(sorted(set(helpers) | {"createSwitch", "createActionRow"}))
    for m in re.finditer(r"\b(%s)\(context," % kinds, s):
        kind = m.group(1)
        sec = section_of(m.start())
        if sec is None:
            continue  # rows outside a menu section (e.g. nested dialogs) are reached via their section
        start = m.start() + len(kind)  # the call's "("
        end = call_end(s, start)
        args = split_args(s[start + 1: end - 1])
        quoted = lambda a: (re.fullmatch(r'\s*"(\w+)"\s*', a) or [None, None])[1]
        if kind in helpers:
            at = helpers[kind].get(len(args))
            if at is None:
                continue
            li, fi = at
            label, flag = ("0" if li is None else string_of(args[li])), quoted(args[fi])
        elif kind == "createSwitch":
            if len(args) < 5:
                continue  # createSwitch(context, label, state): a page's own "all" switch
            fm = re.fullmatch(r"\s*FeatureFlags\.(\w+)\s*", args[-1])
            label, flag = string_of(args[3]), fm.group(1) if fm else None
        else:
            if len(args) < 5:
                continue
            label = string_of(args[2])
            tag = re.match(r'\s*,\s*"(\w+)"\)', s[end:end + 80])
            flag = tag.group(1) if tag and s[:m.start()].rstrip().endswith("tagRowFlag(") else ""
            if label and not flag:
                if (label, sec) in seen_actions or label == "R.string." + sections[sec][1]:
                    continue  # the page itself is already a result
                seen_actions.add((label, sec))
                entries.append((label, flag, sec))
                continue
        if not label or not flag or flag in seen:
            continue  # a switch that sits in two menus is found once
        seen.add(flag)
        entries.append((label, flag, sec))
    # The Downloader page builds its rows from the shared DownloaderLayout table, not from flagSwitch
    # calls: its FeatureFlags switches are listed under showDownloaderOptions with the table's names.
    flags = set(re.findall(r"public static volatile boolean (\w+)", open(FLAGS, encoding="utf-8").read()))
    if "showDownloaderOptions" in sections:
        for m in re.finditer(r'new Row\("(\w+)", R\.string\.(\w+)', open(LAYOUT, encoding="utf-8").read()):
            flag = m.group(1)
            if flag in flags and flag not in seen:
                seen.add(flag)
                entries.append(("R.string." + m.group(2), flag, "showDownloaderOptions"))
    if not sections or not entries:
        sys.exit("MENU-INDEX: found no menu rows in DialogUtils.java, the menu code changed. Update this script")
    lines = [
        "package ps.reso.instaeclipse.utils.dialog;",
        "",
        "import ps.reso.instaeclipse.R;",
        "",
        "/** GENERATED by tools/menu/gen_menu_index.py from DialogUtils.java. Do not edit; CI checks it. */",
        "final class MenuSearchIndex {",
        "    private MenuSearchIndex() {}",
        "",
        "    /** Sections: method name, icon, title. */",
        "    static final Object[][] SECTIONS = {",
    ]
    for meth, (icon, title) in sorted(sections.items()):
        lines.append(f'        {{"{meth}", R.drawable.{icon}, R.string.{title}}},')
    lines += ["    };", "", "    /** Rows: label (0 = Extras entry label), flag (\"\" = a row that opens something), section method. */",
              "    static final Object[][] ROWS = {"]
    for label, flag, sec in entries:
        lines.append(f'        {{{label}, "{flag}", "{sec}"}},')
    lines += ["    };", "}", ""]
    return "\n".join(lines), len(entries), len(sections)


def main():
    text, n, ns = build()
    if "--check" in sys.argv:
        cur = open(OUT, encoding="utf-8").read() if os.path.exists(OUT) else ""
        if cur != text:
            print("MENU-INDEX: stale, run tools/menu/gen_menu_index.py")
            sys.exit(1)
        src = open(SRC, encoding="utf-8").read()
        missing = [m for m in re.findall(r'\{"(show\w+)"', text) if f'case "{m}":' not in src]
        if missing:
            print("MENU-INDEX: DialogUtils.openSection lacks cases for", ", ".join(missing))
            sys.exit(1)
        print(f"MENU-INDEX: OK ({n} rows, {ns} sections)")
        return
    open(OUT, "w", encoding="utf-8", newline="\n").write(text)
    print(f"wrote {OUT}: {n} rows, {ns} sections")


if __name__ == "__main__":
    main()
