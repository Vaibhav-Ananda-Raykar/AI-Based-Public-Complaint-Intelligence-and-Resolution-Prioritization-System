"""Render every real data table at the content widths the portals actually have
and measure header-vs-column alignment in a browser.

The static companion check (tools/check_table_alignment.py) proves the rules are
in place; this probe proves the rendered geometry, which is what a wrong rule
actually breaks. It writes `frontend/__tables_probe.html`, a throwaway page that
reproduces each table one per (page x width) with:

  * the real <table>/<thead>/<tbody> markup, copied verbatim from the live pages;
  * the real wrapper element (id + inline style), because each page scopes its
    per-table rules by that id;
  * rows synthesised from the table's own header labels using the same cell
    classes the real renderers emit (pc-id, pc-meta, pc-badge, pc-actions,
    pc-action-cell, pc-dept-bar), so column-width behaviour matches production
    without a backend session;
  * the page's own min-width floor, applied exactly as the page applies it.

Widths covered: 1366/1280 at 90-100% and the 125% equivalents (a zoomed page is
a narrower CSS viewport), down to a 390px phone, each mapped to the real table
container width (viewport - sidebar 15.5rem - .pc-app-main padding).

How to read it
--------------
  python tools/table_alignment_probe.py            # writes the probe page
  # open http://localhost:50062/__tables_probe.html in a browser and run:
  #   __measure()        -> full records (one per table/width)
  #   JSON.stringify(__measure().filter(x => x.midWord.length || x.clip.length
  #                    || x.widthMismatch.length || x.overlap
  #                    || x.bandW !== x.bodyW || x.tableDisplay !== 'table'))
  #                      -> [] means: no mid-word headings, nothing clipped, no
  #                         header/column width drift, no overlap, header band
  #                         as wide as the rows, every table a real table box.
  rm frontend/__tables_probe.html                  # ALWAYS remove it afterwards

Removal matters: the probe page lives in the frontend, so leaving it behind
feeds its captions into the i18n catalogue and turns
`python tools/i18n_build.py --check` red.
"""
import os
import re
import sys
import time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FRONTEND = os.path.join(ROOT, "frontend")

PAGES = [
    ("admin-complaints.html", "All Complaints (admin)"),
    ("admin-issues.html", "Shared Issues (admin)"),
    ("admin-users.html", "Staff Accounts (admin)"),
    ("admin-dashboard.html", "Department Statistics (admin)"),
    ("citizen-my-complaints.html", "All Complaints (citizen)"),
    ("citizen-dashboard.html", "Recent Complaints (citizen)"),
    ("officer-queue.html", "Assigned Complaints (officer)"),
    ("index.html", "Sample table (public landing)"),
]

# (table content width, equivalent viewport, label)
WIDTHS = [
    (1222, 1518, "1366 px @ 90%"),
    (1070, 1366, "1366 px"),
    (984, 1280, "1280 px"),
    (797, 1093, "1366 px @ 125%"),
    (787, 819, "1024 px @ 125%"),
    (736, 768, "768 px"),
    (728, 1024, "1024 px"),
    (358, 390, "390 px"),
]

TABLE_RE = re.compile(r"<table\b.*?</table>", re.S | re.I)
TH_RE = re.compile(r"<th\b[^>]*>(.*?)</th>", re.S | re.I)
WRAP_RE = re.compile(r"<div class=\"pc-table-wrap\"[^>]*>", re.I)
# a page may scope its floor to a viewport (original) or apply it at all widths
FLOOR_RE = re.compile(r"(?:@media\s*\(max-width:\s*([0-9.]+)px\)\s*\{\s*[^{}]*?)?"
                      r"table\s*\{\s*min-width:\s*([0-9.]+)rem", re.S | re.I)

STATUS_BADGE = ('<span class="pc-badge pc-status-analyzed"><span class="pc-dot" '
                'aria-hidden="true"></span>AI Analyzed</span>')
STATUS_BADGE_2 = ('<span class="pc-badge pc-status-inprogress"><span class="pc-dot" '
                  'aria-hidden="true"></span>In Progress</span>')
PRIORITY_BADGE = '<span class="pc-badge pc-priority-medium">Medium</span>'
TITLES = [
    "Large pothole near the college gate creating a road safety risk for two-wheelers.",
    "Water supply interrupted for three days in the hostel block.",
    "Streetlight not working on the main market road since last week.",
]


def cell_for(label, row):
    """The cell a page's renderer would emit for this column (same classes)."""
    h = label.strip().lower()
    if h in ("id", "complaint id", "issue id"):
        return '<td class="pc-id">%s</td>' % ("CMP-0153" if row == 0 else "ISS-0022")
    if h in ("title", "complaint"):
        return ('<td style="max-width:13rem" data-i18n-skip><strong style="font-size:.875rem">'
                '%s</strong></td>' % TITLES[row % len(TITLES)])
    if h == "category":
        return '<td class="pc-meta">Water</td>'
    if h in ("department", "dept"):
        return '<td class="pc-meta">General Administration</td>'
    if h == "priority":
        return "<td>%s</td>" % PRIORITY_BADGE
    if h in ("ai conf.", "ai confidence"):
        return ('<td class="pc-meta">86%%</td>' if row == 0
                else '<td><span class="pc-meta">—</span></td>')
    if h == "ai severity":
        return '<td class="pc-meta">%d</td>' % (6 + row)
    if h in ("citizen", "user"):
        return '<td class="pc-meta">Arjun Mehta</td>'
    if h in ("date", "submitted", "updated", "last updated"):
        return '<td class="pc-meta">12 Oct 2026</td>'
    if h == "status":
        return "<td>%s</td>" % (STATUS_BADGE if row == 0 else STATUS_BADGE_2)
    if h == "reports":
        return ('<td class="pc-meta">3 reports</td>' if row == 0
                else '<td class="pc-meta">—</td>')
    if h == "location":
        return '<td class="pc-meta">Near college gate, Ward 4</td>'
    if h == "officer":
        return '<td class="pc-meta">K. Sharma</td>' if row == 0 else '<td class="pc-meta">—</td>'
    if h == "match":
        return '<td class="pc-meta">exact</td>'
    if h == "role":
        return '<td class="pc-meta">Department Officer</td>'
    if h == "assigned work":
        return '<td class="pc-meta">4 open</td>'
    if h in ("assigned", "open", "resolved"):
        return "<td>%d</td>" % (3 + row)
    if h == "share of total":
        return ('<td><div class="pc-dept-bar"><span style="width:42%"></span></div>'
                '<div class="pc-meta mt-1">42%% of all (9)</div></td>')
    if h in ("action", "actions", "view details"):
        return ('<td class="pc-action-cell"><div class="pc-actions">'
                '<a class="pc-btn pc-btn-outline pc-btn-sm" href="#">Open</a>'
                '<a class="pc-btn pc-btn-ghost pc-btn-sm" href="#">ISS-0022</a></div></td>')
    return '<td class="pc-meta">—</td>'


def extract(page):
    html = open(os.path.join(FRONTEND, page), encoding="utf-8").read()
    m = TABLE_RE.search(html)
    if not m:
        raise SystemExit("no table found in " + page)
    table = m.group(0)
    labels = [re.sub(r"<[^>]+>", "", t).strip()
              for t in TH_RE.findall(table.split("</thead>")[0])]
    rows = "".join("<tr>" + "".join(cell_for(l, i) for l in labels) + "</tr>"
                   for i in range(3))
    table = re.sub(r"<tbody\b[^>]*>.*?</tbody>", "<tbody>%s</tbody>" % rows,
                   table, flags=re.S | re.I)
    table = re.sub(r'\sid="[^"]*"', "", table)
    wrappers = [w for w in WRAP_RE.finditer(html) if w.start() < m.start()]
    if not wrappers:
        raise SystemExit("table in %s is not inside .pc-table-wrap" % page)
    floor = FLOOR_RE.search(html)
    floor = (float(floor.group(1)) if floor.group(1) else None,
             float(floor.group(2))) if floor else (None, None)
    return table, wrappers[-1].group(0), floor


def card(page, inner):
    if page == "admin-dashboard.html":
        head = ('<div class="pc-card-header"><span>Department Statistics</span>'
                '<a class="pc-btn pc-btn-secondary pc-btn-sm" href="#">Manage departments</a></div>')
    elif page == "admin-issues.html":
        head = '<div class="pc-card-header"><span>Issues</span></div>'
    elif page == "index.html":
        head = ('<div class="pc-card-header"><span>Complaint Table</span>'
                '<span class="pc-badge pc-badge-neutral">3</span></div>')
    else:
        head = ('<div class="pc-card-header"><span>Table</span>'
                '<span class="pc-badge pc-badge-neutral">3 found</span></div>')
    return head + inner


def main():
    cases = []
    for page, label in PAGES:
        table, wrapper, (breakpoint, floor) = extract(page)
        for width, viewport, width_label in WIDTHS:
            markup = table
            floored = floor and (breakpoint is None or viewport <= breakpoint)
            if floored:
                markup = re.sub(r"^<table\b", '<table style="min-width:%grem"' % floor,
                                markup, count=1)
            cases.append(
                '<div class="probe-case" data-page="%s" data-width="%d" data-viewport="%d" '
                'style="width:%dpx"><div class="probe-cap">%s · %s · %d px of table width%s</div>'
                '<section class="pc-card">%s</section></div>'
                % (page, width, viewport, width, label, width_label, width,
                   (" · floor %grem" % floor) if floored else "",
                   card(page, wrapper + markup)))
    html = PROBE_TEMPLATE % (int(time.time()), "".join(cases))
    target = os.path.join(FRONTEND, "__tables_probe.html")
    open(target, "w", encoding="utf-8", newline="\n").write(html)
    print("wrote %s (%d cases)" % (target, len(cases)))
    print("open http://localhost:50062/__tables_probe.html and call __measure()")
    print("then remove it:  rm frontend/__tables_probe.html")
    return 0


PROBE_TEMPLATE = """<!DOCTYPE html>
<html lang="en"><head><meta charset="UTF-8">
<title>Table alignment probe (temporary)</title>
<link rel="stylesheet" href="vendor/bootstrap/css/bootstrap.min.css">
<link rel="stylesheet" href="css/design-system.css?v=%d">
<style>
  .probe-case { margin: 0 0 26px; }
  .probe-cap { font: 600 12px/1.4 ui-monospace, Consolas, monospace; color: #334155;
               background: #e2e8f0; padding: 3px 6px; }
  #probe-out { white-space: pre-wrap; font: 12px/1.35 ui-monospace, Consolas, monospace; }
</style></head>
<body>
<h1 style="font:700 14px/1.4 system-ui;margin:8px">Table header/column alignment probe</h1>
<p id="probe-out">measuring…</p>
%s
<script>
(function () {
  function lineCount(el) {
    var tops = [];
    el.childNodes.forEach(function (n) {
      if (n.nodeType !== 3) { return; }
      var r = document.createRange();
      r.selectNodeContents(n);
      var rects = r.getClientRects();
      for (var i = 0; i < rects.length; i++) {
        var t = Math.round(rects[i].top), found = false;
        for (var j = 0; j < tops.length; j++) { if (Math.abs(tops[j] - t) <= 2) { found = true; break; } }
        if (!found) { tops.push(t); }
      }
    });
    return tops.length || 0;
  }
  window.__measure = function () {
    var out = [];
    [].forEach.call(document.querySelectorAll(".probe-case"), function (box) {
      var t = box.querySelector("table");
      var cs = getComputedStyle(t);
      var wrap = t.parentElement;
      var thead = t.querySelector("thead"), tbody = t.querySelector("tbody");
      var ths = [].slice.call(thead.querySelectorAll("th"));
      var tr = tbody.querySelector("tr");
      var tds = tr ? [].slice.call(tr.children) : [];
      var cols = ths.map(function (th, i) {
        var a = th.getBoundingClientRect(), b = tds[i] ? tds[i].getBoundingClientRect() : null;
        var words = th.textContent.trim().split(/\\s+/).filter(Boolean).length;
        var lines = lineCount(th);
        return { h: th.textContent.trim(), w: Math.round(a.width),
                 tdW: b ? Math.round(b.width) : null,
                 dw: b ? Math.round(b.width - a.width) : null,
                 lines: lines, midWord: lines > words,
                 clip: th.scrollWidth > th.clientWidth + 1 };
      });
      var overlap = false, prev = -1e9;
      ths.forEach(function (th) { var r = th.getBoundingClientRect();
        if (r.left < prev - 0.5) { overlap = true; } prev = r.right; });
      out.push({
        page: box.getAttribute("data-page"), width: +box.getAttribute("data-width"),
        viewport: +box.getAttribute("data-viewport"),
        tableDisplay: cs.display, tableLayout: cs.tableLayout,
        tableW: Math.round(t.getBoundingClientRect().width),
        bandW: Math.round(thead.getBoundingClientRect().width),
        bodyW: Math.round(tbody.getBoundingClientRect().width),
        wrapClient: wrap.clientWidth, hOverflow: wrap.scrollWidth - wrap.clientWidth,
        thRowH: Math.round(thead.querySelector("tr").getBoundingClientRect().height),
        rowH: tr ? Math.round(tr.getBoundingClientRect().height) : null,
        overlap: overlap,
        midWord: cols.filter(function (c) { return c.midWord; }).map(function (c) { return c.h; }),
        clip: cols.filter(function (c) { return c.clip; }).map(function (c) { return c.h; }),
        widthMismatch: cols.filter(function (c) { return c.dw !== 0; })
                           .map(function (c) { return c.h + ":" + c.dw; }),
        cols: cols
      });
    });
    return out;
  };
  var rows = window.__measure();
  document.getElementById("probe-out").textContent = rows.map(function (r) {
    return [r.page + " @" + r.viewport + "px (" + r.width + ")", "disp=" + r.tableDisplay,
            "tableW=" + r.tableW, "bandW=" + r.bandW, "bodyW=" + r.bodyW,
            "hOverflow=" + r.hOverflow, "thH/rowH=" + r.thRowH + "/" + r.rowH,
            "overlap=" + r.overlap, "midWord=" + JSON.stringify(r.midWord),
            "clip=" + JSON.stringify(r.clip), "widthΔ=" + JSON.stringify(r.widthMismatch)].join("  ");
  }).join("\\n");
})();
</script>
</body></html>
"""

if __name__ == "__main__":
    sys.exit(main())
