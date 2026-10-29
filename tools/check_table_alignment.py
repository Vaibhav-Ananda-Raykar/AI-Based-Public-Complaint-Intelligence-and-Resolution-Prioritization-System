"""Structural regression check for table header / column alignment.

The alignment rules that were repaired are easy to re-break with an innocent
edit, and the failure is visual: a heading such as "REPORTS" silently wrapping
mid-word ("REPOR / TS"), a header band that no longer spans the rows, or a table
that compresses its 11 columns into 40px slivers instead of scrolling.

This check asserts the invariants in the shipped files:

  * every data table is a real table box inside the standard scroll wrapper
    (.pc-table-wrap) — never `display: block`, which detaches thead from tbody;
  * header cells wrap between words only (`overflow-wrap: normal`) and are
    vertically centred like the data cells;
  * data cells use `break-word`, so a long token cannot collapse a column's
    minimum width to one character;
  * the wide tables (10-11 columns) keep a readable min-width floor and the
    wrapper scrolls instead of squeezing them.

Read-only; no browser required. The rendered-geometry companion check is
tools/table_alignment_probe.py (needs a browser; see its --help).

Usage:  python tools/check_table_alignment.py
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FRONTEND = os.path.join(ROOT, "frontend")
CSS = os.path.join(FRONTEND, "css", "design-system.css")

# page -> (columns, required floor in rem or None)
TABLE_PAGES = {
    "admin-complaints.html": (11, 80),
    "admin-issues.html": (11, 78),
    "admin-users.html": (6, 56),
    "admin-dashboard.html": (6, None),
    "citizen-my-complaints.html": (10, 80),
    "citizen-dashboard.html": (8, 46),
    "officer-queue.html": (11, 80),
    "index.html": (6, None),
}

results = []


def check(name, ok, detail=""):
    results.append((name, bool(ok)))
    print(("PASS  " if ok else "FAIL  ") + name + ((" — " + str(detail)) if detail else ""))


def strip_comments(css):
    """Declarations only: prose in a comment must never satisfy a check."""
    return re.sub(r"/\*.*?\*/", "", css, flags=re.S)


def rule_body(css, selector):
    """Text of the first `selector { ... }` block (non-greedy, single level)."""
    m = re.search(re.escape(selector) + r"\s*\{([^}]*)\}", strip_comments(css))
    return m.group(1) if m else None


def any_rule_body(css, selector):
    """Every `selector { ... }` block, joined — a selector may be declared more
    than once (`.pc-card` is used for the surface and again for overflow)."""
    return "\n".join(m.group(1) for m in
                     re.finditer(re.escape(selector) + r"\s*\{([^}]*)\}",
                                 strip_comments(css)))


def main():
    css = open(CSS, encoding="utf-8").read()

    body = rule_body(css, ".pc-table > thead th")
    check(".pc-table > thead th rule exists", body is not None)
    check("  header cells wrap between words only", body and "overflow-wrap: normal" in body)
    check("  header cells are vertically centred like data cells", body and "vertical-align: middle" in body)

    body = rule_body(css, ".pc-table > tbody td")
    check(".pc-table > tbody td rule exists", body is not None)
    check("  data cells use break-word (min-content stays a whole word)", body and "overflow-wrap: break-word" in body)
    check("  data cells never use `anywhere` (would collapse a column to 1 char)",
          body and "anywhere" not in body)

    body = rule_body(css, ".pc-table thead th")
    check("Devanagari header override keeps whole words", body and "overflow-wrap: normal" in body)

    body = rule_body(css, ".pc-table-wrap")
    check(".pc-table-wrap is the scroll container", body and "overflow-x: auto" in body)

    body = any_rule_body(css, ".pc-card")
    check(".pc-card keeps overflow protection without collapsing table cells",
          body and "overflow-wrap: break-word" in body and "anywhere" not in body,
          body.strip()[:80])

    legacy = re.search(r"\.pc-card-body\s*>\s*\.table[^{]*\{([^}]*)\}",
                       strip_comments(css))
    check("no `display: block` on a table rule",
          not (legacy and "display: block" in legacy.group(1)),
          legacy.group(1).strip()[:60] if legacy else "")

    for page, (cols, floor) in sorted(TABLE_PAGES.items()):
        html = open(os.path.join(FRONTEND, page), encoding="utf-8").read()
        tables = re.findall(r"<table\b[^>]*>", html)
        check("%s: exactly one data table" % page, len(tables) == 1, len(tables))
        check("  %s: table is a real table box (no inline display override)"
              % page, all("display" not in t for t in tables))
        # the nearest wrapper opening tag before the table must be the scroll wrapper
        idx = html.index("<table")
        wrapper = None
        for m in re.finditer(r'<div class="([^"]*)"', html[:idx]):
            if "pc-table-wrap" in m.group(1) or "pc-card-body" in m.group(1):
                wrapper = m.group(1)
        check("  %s: table sits inside .pc-table-wrap" % page,
              wrapper is not None and "pc-table-wrap" in wrapper, wrapper)
        # header column count matches the page's declared column count
        head = html[idx:html.index("</thead>", idx)]
        check("  %s: header column count is %d" % (page, cols),
              head.count("<th ") == cols, head.count("<th "))
        if floor:
            m = re.search(r"min-width:\s*([0-9.]+)rem", html)
            check("  %s: readable min-width floor is %grem" % (page, floor),
                  m and float(m.group(1)) == float(floor), m.group(1) if m else "none")

    failed = [n for n, ok in results if not ok]
    print("\n===== %d passed, %d failed =====" % (len(results) - len(failed), len(failed)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
