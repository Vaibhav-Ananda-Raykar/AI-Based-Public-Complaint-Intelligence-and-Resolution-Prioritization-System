"""Issue 3 verification: the navigation that SURVIVED the simplification still
works, and the controls the brief requires to be preserved are still present.

Read-only. Extracts the sidebar navigation of every portal page, resolves each
link over HTTP (so a renamed or deleted target is caught), and checks the
preserved controls plus the essential data each portal must keep showing.

The language selector and theme toggle are injected into the shared navbar by
js/i18n.js and js/theme.js, so a page keeps them by including those scripts;
the rendered controls themselves are confirmed in the browser check.
"""
import os
import re
import urllib.error
import urllib.request

LIVE = r"D:\Public-Complaint-Intelligence"
FRONTEND = os.path.join(LIVE, "frontend")
BASE = "http://127.0.0.1:50062/"

PORTAL_PAGES = {
    "CITIZEN": ["citizen-dashboard.html", "citizen-my-complaints.html",
                "citizen-submit-complaint.html", "citizen-notifications.html",
                "citizen-profile.html", "citizen-settings.html",
                "citizen-complaint-detail.html"],
    "OFFICER": ["officer-dashboard.html", "officer-queue.html",
                "officer-complaint-detail.html", "officer-profile.html",
                "officer-notifications.html"],
    "ADMIN": ["admin-dashboard.html", "admin-complaints.html", "admin-issues.html",
              "admin-analytics.html", "admin-users.html", "admin-departments.html",
              "admin-complaint-detail.html", "admin-notifications.html"],
}

results = []


def check(name, ok, detail=""):
    results.append((name, bool(ok)))
    print(("PASS  " if ok else "FAIL  ") + name + ((" — " + str(detail)) if detail else ""), flush=True)


def http_code(path):
    try:
        with urllib.request.urlopen(BASE + path, timeout=6) as r:
            return r.status
    except urllib.error.HTTPError as e:
        return e.code
    except Exception:  # noqa: BLE001
        return 0


def nav_links(html):
    return [(re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", label)).strip(), href)
            for href, label in re.findall(
                r'<a class="pc-sidebar-link[^"]*" href="([^"]+)"[^>]*>(.*?)</a>', html, re.S)]


print("=== ISSUE 3: retained navigation and preserved controls ===\n", flush=True)

for portal, pages in PORTAL_PAGES.items():
    print("-- " + portal + " --", flush=True)
    nav_counts = {}
    for page in pages:
        path = os.path.join(FRONTEND, page)
        if not os.path.exists(path):
            check(portal + " page exists: " + page, False, "missing file")
            continue
        html = open(path, encoding="utf-8", errors="replace").read()
        links = nav_links(html)
        nav_counts[page] = len(links)

        # every retained nav target must resolve (file present AND served)
        broken = []
        for label, href in links:
            target = href.split("?")[0].split("#")[0]
            if not target.endswith(".html"):
                continue
            if not os.path.exists(os.path.join(FRONTEND, target)):
                broken.append(label + " -> " + href + " (file missing)")
            else:
                code = http_code(href)
                if code != 200:
                    broken.append(label + " -> " + href + " (HTTP %s)" % code)
        check(portal + " / " + page + ": all " + str(len(links)) + " nav links resolve",
              not broken, "; ".join(broken)[:120] or "HTTP 200")

        # preserved controls (requirement 7)
        missing = []
        for script, why in [("js/i18n.js", "language selector"),
                            ("js/theme.js", "theme toggle"),
                            ("js/design-system.js", "shared navbar/design system")]:
            if script not in html:
                missing.append(why)
        if "notifications" not in html.lower():
            missing.append("notifications")
        if portal == "CITIZEN" and "citizen-profile.html" not in html:
            missing.append("profile")
        if portal == "CITIZEN" and "citizen-settings.html" not in html:
            missing.append("settings")
        if portal == "OFFICER" and "officer-profile.html" not in html:
            missing.append("profile")
        check(portal + " / " + page + ": language, theme, notifications, profile/settings intact",
              not missing, ", ".join(missing))

    if nav_counts:
        check(portal + " portal: navigation consistent on all pages",
              len(set(nav_counts.values())) == 1,
              "nav item counts " + str(sorted(set(nav_counts.values()))))

print("\n-- essential data still visible --", flush=True)
admin_table = open(os.path.join(FRONTEND, "admin-complaints.html"), encoding="utf-8").read()
for needed, why in [("pc-id", "complaint id"), ("pc.badge(c.priority", "priority"),
                    ("pc.badge(c.status", "status"), ("reportCount", "report count"),
                    ("pc.i18n.label(\"department\"", "department")]:
    check("admin complaints table still shows the " + why, needed in admin_table, needed)

officer_queue = open(os.path.join(FRONTEND, "officer-queue.html"), encoding="utf-8").read()
for needed, why in [("priority", "priority"), ("status", "status"),
                    ("assigned", "assignment")]:
    check("officer queue still shows the " + why, needed.lower() in officer_queue.lower(), needed)

# Officer remarks live on the DETAIL page by design: the queue is the department work list
# (issue, priority, status, assignment) and never listed remarks — the 2026-09-26 snapshot of
# officer-queue.html contains zero 'remark' occurrences too, so this assertion used to check a
# column that has never existed. It now asserts the page that actually owns the behaviour.
officer_detail = open(os.path.join(FRONTEND, "officer-complaint-detail.html"), encoding="utf-8").read()
for needed, why in [("remark", "officer remarks"), ("btn-remark", "the add-remark control"),
                    ("pc-remark", "the remark list markup")]:
    check("officer detail still shows the " + why,
          needed.lower() in officer_detail.lower(), needed)

citizen_mine = open(os.path.join(FRONTEND, "citizen-my-complaints.html"), encoding="utf-8").read()
for needed, why in [("pc.badge", "status badge"), ("priority", "priority"), ("detail", "detail link")]:
    check("citizen complaint list still shows the " + why, needed in citizen_mine, needed)

print("\n-- removed decoration must be gone --", flush=True)
for page in PORTAL_PAGES["CITIZEN"]:
    html = open(os.path.join(FRONTEND, page), encoding="utf-8", errors="replace").read()
    check("citizen " + page + ": no 'How It Works' / 'Help & FAQ' sidebar entries",
          "How It Works</a>" not in html and "Help &amp; FAQ</a>" not in html, "absent")
for page in PORTAL_PAGES["ADMIN"]:
    html = open(os.path.join(FRONTEND, page), encoding="utf-8", errors="replace").read()
    check("admin " + page + ": no duplicated 'Quick Actions' panel",
          'id="quick-title"' not in html, "absent")
for page in PORTAL_PAGES["OFFICER"]:
    html = open(os.path.join(FRONTEND, page), encoding="utf-8", errors="replace").read()
    check("officer " + page + ": no duplicated 'Quick Actions' panel",
          'id="quick-title"' not in html, "absent")

passed = sum(1 for _, ok in results if ok)
failed = len(results) - passed
print("\nRESULT: %d/%d checks passed, %d failed" % (passed, len(results), failed), flush=True)
