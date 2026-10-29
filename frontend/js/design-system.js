/* =====================================================================
   Design System — shared JS helpers (vanilla, no framework)
   Loaded by every portal page AFTER bootstrap.bundle.min.js.
   Namespace: window.pc
   ===================================================================== */
(function () {
  "use strict";

  var pc = {};

  /* ------------------------------------------------------------------
     0. TRANSLATION HELPERS
     The i18n engine (js/i18n.js) loads right after this file and owns the
     catalog. These wrappers keep every shared component translatable and
     still work if a page ships without the engine: the English text passed
     as `fallback` is then used verbatim.
  ------------------------------------------------------------------ */
  function t(key, params, fallback) {
    return pc.i18n && pc.i18n.t ? pc.i18n.t(key, params, fallback) : fallback;
  }

  function xlate(text) {
    return pc.i18n && pc.i18n.txt ? pc.i18n.txt(text) : text;
  }

  /* ------------------------------------------------------------------
     1. ROLE THEMES
     Body attribute data-role drives the color theme. setRole() also
     updates the navbar chip and moves role buttons into their active
     state. Persisted per browser so a demo keeps its selected role.
  ------------------------------------------------------------------ */
  var ROLE_LABELS = { citizen: "Citizen", officer: "Department Officer", admin: "Super Admin" };
  var ROLE_KEY = "pc.role";

  pc.setRole = function (role) {
    if (!ROLE_LABELS[role]) { return; }
    document.body.setAttribute("data-role", role);
    try { localStorage.setItem(ROLE_KEY, role); } catch (e) { /* private mode */ }

    document.querySelectorAll("[data-pc-role-set]").forEach(function (btn) {
      var active = btn.getAttribute("data-pc-role-set") === role;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-pressed", active ? "true" : "false");
    });

    document.querySelectorAll("[data-pc-role-chip]").forEach(function (chip) {
      chip.textContent = t("role." + role, null, ROLE_LABELS[role]);
    });
  };

  pc.getRole = function () {
    return document.body.getAttribute("data-role") || "citizen";
  };

  /* ------------------------------------------------------------------
     2. STATUS + PRIORITY BADGES
     pc.badge("in_progress") -> <span class="pc-badge pc-status-inprogress">In Progress</span>
     pc.badge("high", { priority: true }) -> solid priority badge
  ------------------------------------------------------------------ */
  var STATUS = {
    open:           { label: "Submitted",       cls: "pc-status-submitted" },
    submitted:      { label: "Submitted",       cls: "pc-status-submitted" },
    /* Stored and waiting for the background analysis worker (persist-first
       submission): the complaint exists and is trackable, its classification
       simply has not happened yet. */
    pending_analysis: { label: "Queued for Analysis", cls: "pc-status-pending" },
    analyzed:       { label: "AI Analyzed",     cls: "pc-status-analyzed" },
    assigned:       { label: "Assigned",        cls: "pc-status-assigned" },
    under_review:   { label: "Under Review",    cls: "pc-status-review" },
    in_progress:    { label: "In Progress",     cls: "pc-status-inprogress" },
    resolved:       { label: "Resolved",        cls: "pc-status-resolved" },
    closed:         { label: "Closed",          cls: "pc-status-closed" },
    rejected:       { label: "Rejected",        cls: "pc-status-rejected" },
    review_required:{ label: "Review Required", cls: "pc-status-reviewrequired" }
  };

  var PRIORITY = {
    critical: { label: "Critical", cls: "pc-priority-critical" },
    high:     { label: "High",     cls: "pc-priority-high" },
    medium:   { label: "Medium",   cls: "pc-priority-medium" },
    low:      { label: "Low",      cls: "pc-priority-low" }
  };

  pc.badge = function (value, options) {
    options = options || {};
    var map = options.priority ? PRIORITY : STATUS;
    var token = String(value || "").toLowerCase();
    var def = map[token] || null;
    /* The stored token stays internal; only the displayed label is localized. */
    var label = def ? t((options.priority ? "priority." : "status.") + token, null, def.label)
                    : pc.labelize(value);
    var cls = def ? def.cls : "pc-badge-neutral";
    var dot = options.priority ? "" : '<span class="pc-dot" aria-hidden="true"></span>';
    var span = document.createElement("span");
    span.className = "pc-badge " + cls;
    span.innerHTML = dot + pc.escapeHtml(label);
    return span;
  };

  /* Dashboard "Status Guide": one badge per status the portal actually uses.
     Built from pc.badge, so the legend shows exactly the same localized labels
     as the tables and detail panels. Pages call this from their renderer (and
     again on every language change) because a legend built before the catalogs
     load would bake in the English fallback. */
  pc.STATUS_GUIDE = ["submitted", "pending_analysis", "under_review", "in_progress", "resolved", "closed"];

  pc.statusGuide = function (host, statuses) {
    var el = typeof host === "string" ? document.getElementById(host) : host;
    if (!el) { return; }
    el.innerHTML = "";
    (statuses || pc.STATUS_GUIDE).forEach(function (s) { el.appendChild(pc.badge(s)); });
  };

  /* Readable form of a raw token: "ROAD_DEPARTMENT" -> "Road Department".
     Used as the last resort when the catalogs have no label for the value. */
  function prettyToken(value) {
    return String(value == null ? "" : value).replace(/_/g, " ")
      .replace(/\b\w/g, function (c) { return c.toUpperCase(); });
  }

  /* Internal value -> display label, through the ONE catalog.

     Pages call this with a category token ("WATER"), a status, a priority, a
     risk level or an already readable label ("Not analyzed"), and they have no
     kind to pass along. `pc.i18n.labelKey` resolves the value against every
     known enum section (and the English reverse index), so a stored token is
     shown as its translated label instead of an English token such as
     "WATER"/"WATER_DEPARTMENT". Values the catalog does not know keep the
     readable pretty-print, exactly as before. */
  pc.labelize = function (value) {
    var text = String(value == null ? "" : value);
    if (!text) { return ""; }
    if (pc.i18n && pc.i18n.labelKey) {
      var key = pc.i18n.labelKey(text);
      if (key) {
        var translated = pc.t(key, null, null);
        if (translated !== null && translated !== undefined) { return translated; }
      }
    }
    return prettyToken(text);
  };

  /* Stored enum token -> readable, translated label. A department token
     ("ROAD_DEPARTMENT") resolves through department.* -> "Road Department" /
     "सड़क विभाग"; anything else goes through labelize (which handles the
     category/status/priority sections), with the old _DEPARTMENT-stripping
     pretty-print kept as the final fallback. */
  pc.labelFromEnum = function (value) {
    var text = String(value == null ? "" : value);
    if (!text) { return ""; }
    if (pc.i18n && pc.i18n.labelKey) {
      var deptKey = pc.i18n.labelKey(text);
      if (deptKey) { return pc.t(deptKey, null, prettyToken(text)); }
    }
    return pc.labelize(text.replace(/_DEPARTMENT$/, ""));
  };

  /* One key/value row of a detail panel. `valueNode` may be plain text or an
     element (badge, link, button); both detail pages build their panels from
     this so the markup is written once. */
  pc.detailItem = function (label, valueNode) {
    var item = document.createElement("div");
    item.className = "pc-detail-item";

    var key = document.createElement("div");
    key.className = "pc-detail-key";
    key.textContent = label;
    item.appendChild(key);

    var value = document.createElement("div");
    value.className = "pc-detail-value";
    if (typeof valueNode === "string") {
      value.textContent = valueNode;
    } else if (valueNode) {
      value.appendChild(valueNode);
    }
    item.appendChild(value);
    return item;
  };

  /* ------------------------------------------------------------------
     3. TOAST NOTIFICATIONS (transient, bottom-right)
     pc.toast("Complaint submitted", { type: "success" })
  ------------------------------------------------------------------ */
  pc.toast = function (message, options) {
    options = options || {};
    var type = options.type || "info";
    var stack = document.querySelector(".pc-toast-stack");
    if (!stack) {
      stack = document.createElement("div");
      stack.className = "pc-toast-stack";
      document.body.appendChild(stack);
    }

    var toast = document.createElement("div");
    toast.className = "pc-toast pc-toast-" + type;
    toast.setAttribute("role", "status");
    var title = options.title ? "<strong>" + pc.escapeHtml(xlate(options.title)) + "</strong> " : "";
    toast.innerHTML = "<div>" + title + pc.escapeHtml(xlate(message)) + "</div>" +
      '<button type="button" class="pc-toast-close" aria-label="' +
      pc.escapeHtml(t("common.dismissNotification", null, "Dismiss notification")) + '">&times;</button>';

    stack.appendChild(toast);

    var timer = setTimeout(removeToast, options.duration || 4000);
    function removeToast() {
      clearTimeout(timer);
      if (toast.parentNode) { toast.parentNode.removeChild(toast); }
    }

    toast.querySelector(".pc-toast-close").addEventListener("click", removeToast);
    return toast;
  };

  /* ------------------------------------------------------------------
     4. PAGINATION (client-side demo renderer)
     pc.renderPagination(el, { page: 1, pageSize: 10, total: 47, onChange: fn })
  ------------------------------------------------------------------ */
  pc.renderPagination = function (container, state) {
    container = typeof container === "string" ? document.querySelector(container) : container;
    if (!container) { return; }

    var totalPages = Math.max(1, Math.ceil(state.total / state.pageSize));
    var page = Math.min(Math.max(1, state.page), totalPages);
    var from = state.total === 0 ? 0 : (page - 1) * state.pageSize + 1;
    var to = Math.min(page * state.pageSize, state.total);

    container.innerHTML = "";

    var info = document.createElement("div");
    info.className = "pc-pagination-info";
    /* One templated key: the numbers stay dynamic, only the wording changes. */
    info.textContent = t("filters.showingRange", { from: from, to: to, total: state.total },
      "Showing " + from + "\u2013" + to + " of " + state.total);

    var ul = document.createElement("ul");
    ul.setAttribute("aria-label", t("filters.pagination", null, "Pagination"));

    function button(label, target, opts) {
      opts = opts || {};
      var li = document.createElement("li");
      var b = document.createElement("button");
      b.type = "button";
      b.className = "pc-page-btn" + (opts.active ? " active" : "");
      b.innerHTML = label;
      b.disabled = !!opts.disabled;
      if (opts.active) { b.setAttribute("aria-current", "page"); }
      b.addEventListener("click", function () {
        if (typeof state.onChange === "function") { state.onChange(target); }
      });
      li.appendChild(b);
      ul.appendChild(li);
    }

    button("&laquo;", page - 1, { disabled: page <= 1 });
    for (var i = 1; i <= totalPages; i++) {
      button(String(i), i, { active: i === page });
    }
    button("&raquo;", page + 1, { disabled: page >= totalPages });

    container.appendChild(info);
    container.appendChild(ul);
  };

  /* ------------------------------------------------------------------
     5. SIDEBAR TOGGLE: desktop collapse + mobile drawer
        - Desktop (>991px): body.pc-sidebar-collapsed hides the fixed
          sidebar and releases the content margin, so the main column
          expands. Persisted per portal in localStorage.
        - Mobile/tablet (<=991px): body.pc-sidebar-open slides the drawer
          over a scrim (unchanged behavior); it always starts hidden.
  ------------------------------------------------------------------ */
  pc.initSidebar = function () {
    var toggles = document.querySelectorAll("[data-pc-sidebar-toggle]");
    /* Collapse state is per portal (citizen/officer/admin) so one portal's
       layout choice never leaks into another. */
    var stateKey = "pc.sidebar.collapsed." + (pc.getRole ? pc.getRole() : "anon");

    function applyDesktopState() {
      var collapsed = false;
      try { collapsed = localStorage.getItem(stateKey) === "1"; } catch (e) { /* ignore */ }
      document.body.classList.toggle("pc-sidebar-collapsed", collapsed && window.innerWidth > 991);
      toggles.forEach(function (btn) {
        btn.setAttribute("aria-expanded", collapsed ? "false" : "true");
        btn.setAttribute("title", collapsed
          ? t("nav.showSidebar", null, "Show sidebar")
          : t("nav.hideSidebar", null, "Hide sidebar"));
      });
    }

    toggles.forEach(function (btn) {
      btn.addEventListener("click", function () {
        if (window.innerWidth > 991) {
          var collapsed = document.body.classList.toggle("pc-sidebar-collapsed");
          try { localStorage.setItem(stateKey, collapsed ? "1" : "0"); } catch (e) { /* ignore */ }
          btn.setAttribute("aria-expanded", collapsed ? "false" : "true");
          btn.setAttribute("title", collapsed
          ? t("nav.showSidebar", null, "Show sidebar")
          : t("nav.hideSidebar", null, "Hide sidebar"));
        } else {
          var open = document.body.classList.toggle("pc-sidebar-open");
          btn.setAttribute("aria-expanded", open ? "true" : "false");
        }
      });
    });
    applyDesktopState();
    window.addEventListener("resize", function () {
      document.body.classList.remove("pc-sidebar-open");
      applyDesktopState();
      pc.syncNavbarHeight();
    });
    // close the drawer when a link is chosen or the scrim is tapped
    document.querySelectorAll(".pc-sidebar-link").forEach(function (link) {
      link.addEventListener("click", function () { document.body.classList.remove("pc-sidebar-open"); });
    });
    document.addEventListener("click", function (event) {
      if (document.body.classList.contains("pc-sidebar-open") &&
          event.target === document.body) {
        document.body.classList.remove("pc-sidebar-open");
      }
    });
  };

  /* ------------------------------------------------------------------
     5b. SIDEBAR ACTIVE STATE: one central rule for all portals.
        Static per-page "active" classes drift out of sync (copied
        sidebars, placeholder links, back/forward cache restores), so the
        highlight is recomputed from the live URL on every load.
        - Exact match first: same file AND same query string (e.g.
          officer-queue.html vs officer-queue.html?filter=review).
        - Detail pages (complaint detail, edit forms) map to their
          parent section so the user always sees where they are.
        - A fallback marks the best file match only when nothing is
          highlighted yet, so an unmaintained page can never end up with
          no highlight or several.
        - pageshow re-runs after bfcache restores so Back keeps the
          highlight truthful.
  ------------------------------------------------------------------ */
  pc.initSidebarActive = function () {
    var links = Array.prototype.slice.call(document.querySelectorAll(".pc-sidebar-link"));
    if (!links.length) return;
    var path = location.pathname.split("/").pop() || "index.html";
    var query = location.search;

    function clear(el) { el.classList.remove("active"); el.removeAttribute("aria-current"); }
    links.forEach(clear);

    function mark(el) {
      el.classList.add("active");
      el.setAttribute("aria-current", "page");
    }

    function hrefOf(a) {
      var h = a.getAttribute("href") || "";
      if (h.charAt(0) === "#" || /^(https?:)?\/\//i.test(h)) return null;
      return h;
    }

    var file = null, withQuery = null;
    links.forEach(function (a) {
      var h = hrefOf(a);
      if (!h) return;
      var q = h.indexOf("?");
      var f = q === -1 ? h : h.slice(0, q);
      var hq = q === -1 ? "" : h.slice(q);
      if (f === path) {
        file = file || a;
        if (hq === query) withQuery = withQuery || a;
      }
    });

    /* Detail/create pages highlight their parent section. Keys are the
       detail page file; values are the sidebar files they belong to. */
    var PARENT_OF = {
      "officer-complaint-detail.html": "officer-queue.html",
      "admin-complaint-detail.html": "admin-complaints.html",
      "citizen-complaint-detail.html": "citizen-my-complaints.html"
    };

    var target = withQuery || file;
    if (!target && PARENT_OF[path]) {
      links.some(function (a) {
        var h = hrefOf(a);
        if (h && h.split("?")[0] === PARENT_OF[path]) { target = a; return true; }
        return false;
      });
    }
    if (!target) {
      /* Fallback: first link that matches by file only, so pages not in
         the map still get exactly one highlight. */
      target = file;
    }
    if (target) mark(target);

    window.addEventListener("pageshow", function () {
      if (document.body.classList.contains("pc-sidebar-open")) return;
      pc.initSidebarActive();
    });
  };

  /* ------------------------------------------------------------------
     6. NOTIFICATIONS (shared renderer for all three portals)
     Pure rendering: the caller supplies the items and the persistence, so
     the same markup serves every portal. Items come from the real backend
     (/api/notifications) — citizens see events on their own complaints,
     officers their department's workload, admins the system-wide queue.
     Each item: { id, type, title, body, time, unread, link? }. Rendered in
     two places from the same array:
       - navbar dropdown list (compact items + footer actions);
         wired once per page by js/auth-guard.js
       - full list (per-item actions, filters, empty state);
         wired once per page by js/notifications-page.js
     options.onMark(n, read) is the only way read state changes, so the
     caller owns persistence (POST /api/notifications/read). Any legacy
     in-memory sample store is still saved when one happens to be loaded
     (window.pcData), but nothing here requires it.
  ------------------------------------------------------------------ */
  var NOTIF_ICONS = {
    submitted:     "📥", assigned:     "🏢", status_change: "🔄",
    in_progress:   "🔧", resolved:     "✅", closed:        "🔒",
    rejected:      "🚫", review:       "👁", low_confidence: "🤖",
    backlog:       "📊", critical:     "🚨", new_assigned:  "📮",
    admin_update:  "🛡", info_request: "❓", comment:       "💬",
    account:       "👤", summary:      "📈"
  };

  function countUnread(list) {
    var unread = 0;
    list.forEach(function (n) { if (n.unread) { unread++; } });
    return unread;
  }

  var MONTHS = { jan: 0, feb: 1, mar: 2, apr: 3, may: 4, jun: 5, jul: 6, aug: 7, sep: 8, oct: 9, nov: 10, dec: 11 };

  /* Internal enum -> display label. The value itself is never changed; only
     the label shown to the user is translated ("STREETLIGHT" -> "Street Light"). */
  function prettyEnum(kind, pretty) {
    if (!pretty) { return ""; }
    var token = String(pretty).toUpperCase().replace(/[^A-Z0-9]+/g, "_").replace(/^_+|_+$/g, "");
    if (kind === "priority" || kind === "status") { token = token.toLowerCase(); }
    var out = pc.i18n && pc.i18n.label ? pc.i18n.label(kind, token) : pretty;
    return out === token ? pretty : out;
  }

  /* Notification time: relative labels come from the catalog ("Yesterday"),
     server timestamps ("5 Oct 2026, 6:50 PM") are re-formatted for the active
     locale. Ids and digits are never rewritten. */
  function localizeTime(value) {
    if (!value) { return value; }
    var exact = xlate(value);
    if (exact !== value) { return exact; }
    /* Server timestamps arrive as "5 Oct 2026, 6:50 PM" and "28 Sep 2026, 11:20 am"
       — the AM/PM marker is not always upper case. */
    var m = /^(\d{1,2}) ([A-Za-z]{3}) (\d{4}), (\d{1,2}):(\d{2}) ([APap][Mm])$/.exec(String(value).trim());
    if (m && pc.i18n && pc.i18n.formatDate) {
      var month = MONTHS[m[2].toLowerCase()];
      if (month !== undefined) {
        var hour = (parseInt(m[4], 10) % 12) + (/pm/i.test(m[6]) ? 12 : 0);
        var date = new Date(parseInt(m[3], 10), month, parseInt(m[1], 10), hour, parseInt(m[5], 10));
        return pc.i18n.formatDate(date, { year: "numeric", month: "short", day: "numeric",
          hour: "numeric", minute: "2-digit", numberingSystem: "latn" });
      }
    }
    return value;
  }

  /* A stored timestamp shown to the user. The API sends ISO local date-times
     ("2026-10-05T19:23:50"); they are presented through the same localized
     formatter as every other date, so a raw ISO string never reaches the
     screen. Values that are already display text ("18 Sep 2026") or absent are
     returned untouched. */
  pc.displayDate = function (value) {
    var text = String(value == null ? "" : value).trim();
    if (!/^\d{4}-\d{2}-\d{2}/.test(text)) { return text; }
    return pc.i18n && pc.i18n.formatDate ? pc.i18n.formatDate(text) : text;
  };

  /* The server (NotificationService) and the demo seed build notification
     sentences in English with the complaint data already embedded. The title
     and the fixed sentence frames are localized here; the complaint id, the
     citizen's short description and the department/category/status values stay
     data — only their display labels are translated. Anything that does not
     match a known shape is returned exactly as received. */
  function localizeBody(n) {
    var body = n.body == null ? "" : String(n.body);
    var exact = xlate(body);
    if (exact !== body) { return exact; }
    var m;
    m = /^(CMP-\d{4}) \(([^)]*)\) was analyzed as (.+?)(?: with (.+?) priority)?\.$/.exec(body);
    if (m) {
      return t("notifications.body.analyzed", { id: m[1], label: m[2], category: prettyEnum("category", m[3]),
        priorityClause: m[4] ? t("notifications.withPriority", { priority: prettyEnum("priority", m[4]) }, " with " + m[4] + " priority") : "" }, body);
    }
    m = /^Work on (CMP-\d{4}) \(([^)]*)\) is now in progress(?: with the (.+?))?\.$/.exec(body);
    if (m) {
      return t("notifications.body.inProgress", { id: m[1], label: m[2],
        departmentClause: m[3] ? t("notifications.withDepartment", { department: prettyEnum("department", m[3]) }, " with the " + m[3]) : "" }, body);
    }
    m = /^(CMP-\d{4}) \(([^)]*)\) moved to (.+?)(?: and is with the (.+?))?\.$/.exec(body);
    if (m) {
      return t("notifications.body.statusChange", { id: m[1], label: m[2], status: prettyEnum("status", m[3]),
        departmentClause: m[4] ? t("notifications.withDepartment", { department: prettyEnum("department", m[4]) }, " with the " + m[4]) : "" }, body);
    }
    m = /^We received (CMP-\d{4}) \(([^)]*)\)\./.exec(body);
    if (m) { return t("notifications.body.submitted", { id: m[1], label: m[2] }, body); }
    m = /^A resolution was recorded on (CMP-\d{4}) \(([^)]*)\)\.$/.exec(body);
    if (m) { return t("notifications.body.resolution", { id: m[1], label: m[2] }, body); }
    m = /^(CMP-\d{4}) \(([^)]*)\) has been resolved\.$/.exec(body);
    if (m) { return t("notifications.body.resolved", { id: m[1], label: m[2] }, body); }
    m = /^(CMP-\d{4}) \(([^)]*)\) was not accepted as a municipal service request\.$/.exec(body);
    if (m) { return t("notifications.body.rejected", { id: m[1], label: m[2] }, body); }
    m = /^(.+?) posted an update on (CMP-\d{4}) \(([^)]*)\)\.$/.exec(body);
    /* The author part may be server data ("K. Sharma · ROAD_DEPARTMENT", or
       an older row carrying the cp437 double of the middle dot). The person's
       name stays exactly as stored; only the separator and the department
       label are normalised, through the same helper the remark lists use. */
    if (m) { return t("notifications.body.comment", { author: pc.localizeAttribution(m[1]), id: m[2], label: m[3] }, body); }
    /* Demo-seed sentences (sample-data.js). Same contract as the server ones
       above: only the fixed frame and the enum display labels are translated,
       the complaint id, the citizen's short description and quoted content
       stay exactly as they are. */
    m = /^(CMP-\d{4}) \(([^)]*)\) is waiting in the review queue\.$/.exec(body);
    if (m) { return t("notifications.body.reviewQueue", { id: m[1], label: m[2] }, body); }
    m = /^(CMP-\d{4}) \(([^)]*)\) was rejected after field verification\. A record note is needed\.$/.exec(body);
    if (m) { return t("notifications.body.rejectedNote", { id: m[1], label: m[2] }, body); }
    m = /^(.+?) has an unresolved complaint \((CMP-\d{4})\) older than (\d+) hours?\.$/.exec(body);
    if (m) {
      return t("notifications.body.backlog", { department: prettyEnum("department", m[1]), id: m[2], hours: m[3] }, body);
    }
    m = /^(.+?) has joined the (.+?) as (.+?)\.$/.exec(body);
    if (m) {
      return t("notifications.body.officerJoined", { name: m[1], department: prettyEnum("department", m[2]), designation: m[3] }, body);
    }
    m = /^(CMP-\d{4}) \(([^)]*)\) completed AI analysis and entered your queue\.$/.exec(body);
    if (m) { return t("notifications.body.queued", { id: m[1], label: m[2] }, body); }
    m = /^(CMP-\d{4}) \(([^)]*)\) was marked ([A-Za-z ]+?) after (.+)\.$/.exec(body);
    if (m) {
      return t("notifications.body.markedStatus", { id: m[1], label: m[2],
        status: prettyEnum("status", m[3]), detail: m[4] }, body);
    }
    m = /^(CMP-\d{4}) is waiting for your review \u2014 accept the AI classification or update it\.$/.exec(body);
    if (m) { return t("notifications.body.awaitingReview", { id: m[1] }, body); }
    m = /^A (.+?) reviewed the resolution recorded on (CMP-\d{4}) \(([^)]*)\)\.$/.exec(body);
    if (m) { return t("notifications.body.adminReviewed", { role: prettyEnum("role", m[1]), id: m[2], label: m[3] }, body); }
    /* "{id} ({label}): {ask}" — id, label and the colon are language-neutral
       glue, so only the request sentence itself comes from the catalog. */
    m = /^(CMP-\d{4}) \(([^)]*)\): (.+)$/.exec(body);
    if (m) { return m[1] + " (" + m[2] + "): " + xlate(m[3]); }
    m = /^(CMP-\d{4}) \(([^)]*)\) moved from (.+?) to (.+?)\.$/.exec(body);
    if (m) {
      return t("notifications.body.movedFromTo", { id: m[1], label: m[2],
        from: prettyEnum("status", m[3]), to: prettyEnum("status", m[4]) }, body);
    }
    m = /^We received (CMP-\d{4})\. AI analysis is running \u2014 you will be notified when it is routed\.$/.exec(body);
    if (m) { return t("notifications.body.receivedNoLabel", { id: m[1] }, body); }
    m = /^(CMP-\d{4}) \(([^)]*)\) is now (.+?)(?: with the (.+?))?\.$/.exec(body);
    if (m) {
      return t("notifications.body.nowInProgress", { id: m[1], label: m[2], status: prettyEnum("status", m[3]),
        departmentClause: m[4] ? t("notifications.withDepartment", { department: prettyEnum("department", m[4]) }, " with the " + m[4]) : "" }, body);
    }
    m = /^(CMP-\d{4}) \(([^)]*)\) was assigned to the (.+?)\.$/.exec(body);
    if (m) {
      return t("notifications.body.assignedTo", { id: m[1], label: m[2],
        department: prettyEnum("department", m[3]) }, body);
    }
    m = /^(CMP-\d{4}) \(([^)]*)\) has been resolved\. See the resolution details and photo\.$/.exec(body);
    if (m) { return t("notifications.body.resolvedWithPhoto", { id: m[1], label: m[2] }, body); }
    m = /^(CMP-\d{4}) was closed after the resolution period ended\. Thank you for your report\.$/.exec(body);
    if (m) { return t("notifications.body.closedThanks", { id: m[1] }, body); }
    m = /^(.+?) commented on (CMP-\d{4}): "(.*)"$/.exec(body);
    if (m) { return t("notifications.body.commentedQuote", { author: pc.localizeAttribution(m[1]), id: m[2], quote: m[3] }, body); }
    m = /^Category: (.+?) \u00b7 Severity (\d+) \u00b7 Safety risk ([A-Z]+)\.$/.exec(body);
    if (m) {
      return t("notifications.body.aiSummary", { category: prettyEnum("category", m[1]),
        severity: m[2], risk: prettyEnum("safetyRisk", m[3]) }, body);
    }
    return body;
  }

  /* Notification sentences are composed from catalog templates, so a list
     rendered before the catalogs load bakes in the English fallback and the
     DOM pass cannot re-match it. Every list rendered through the shared
     renderers is therefore re-rendered once the catalogs are ready and again
     on every language change (see the auto-init at the bottom). */
  var notifRenderers = [];

  function trackNotificationList(fn, container) {
    for (var i = 0; i < notifRenderers.length; i++) {
      if (notifRenderers[i].container === container) { notifRenderers[i].fn = fn; return; }
    }
    notifRenderers.push({ container: container, fn: fn });
  }

  function rerenderNotificationLists() {
    notifRenderers.forEach(function (entry) {
      if (entry.container && document.body.contains(entry.container)) { entry.fn(); }
    });
  }

  /* Present one notification in the active language. */
  function localizeNotification(n) {
    return {
      id: n.id, type: n.type, unread: n.unread, link: n.link, structured: n.structured,
      title: xlate(n.title),
      time: localizeTime(n.time),
      body: localizeBody(n)
    };
  }

  function notifItemBody(n, compact) {
    var v = localizeNotification(n);
    var icon = NOTIF_ICONS[n.type] || "🔔";
    var html =
      '<span class="pc-notif-icon" aria-hidden="true">' + icon + '</span>' +
      '<span class="flex-grow-1">' +
        '<span class="d-flex justify-content-between gap-2 flex-wrap">' +
          '<strong style="font-size:' + (compact ? ".85rem" : ".9rem") + '">' + pc.escapeHtml(v.title) + '</strong>' +
          '<span class="pc-meta">' + pc.escapeHtml(v.time) + '</span>' +
        '</span>' +
        '<span class="pc-meta d-block">' + pc.escapeHtml(v.body) + '</span>' +
      '</span>' +
      '<span class="pc-notif-dot ' + (n.unread ? "pc-notif-dot-unread" : "pc-notif-dot-read") + '" aria-hidden="true">●</span>' +
      '<span class="visually-hidden">' +
        (n.unread ? t("common.unread", null, "Unread") : t("common.read", null, "Read")) +
      '</span>';
    return html;
  }

  /* Compact dropdown rendering. options.source = the data array;
     options.onChange = callback after any state change (re-render page). */
  pc.renderNotificationDropdown = function (listEl, options) {
    options = options || {};
    var source = options.source || [];
    listEl = typeof listEl === "string" ? document.querySelector(listEl) : listEl;
    if (!listEl) { return; }
    trackNotificationList(function () { pc.renderNotificationDropdown(listEl, options); }, listEl);
    listEl.innerHTML = "";

    if (source.length === 0) {
      var empty = document.createElement("li");
      empty.className = "dropdown-item pc-meta text-center py-3";
      empty.textContent = xlate("No notifications.");
      listEl.appendChild(empty);
      return;
    }

    source.forEach(function (n) {
      var li = document.createElement("li");
      var btn = document.createElement("button");
      btn.type = "button";
      btn.className = "dropdown-item d-flex gap-2 py-2 align-items-start pc-notif-item";
      if (n.unread) { btn.classList.add("pc-notif-item-unread"); }
      btn.innerHTML = notifItemBody(n, true);
      btn.addEventListener("click", function () {
        n.unread = false;
        if (window.pcData && typeof window.pcData.save === "function") { window.pcData.save(); }
        if (typeof options.onMark === "function") { options.onMark(n, true); }
        if (typeof options.onChange === "function") { options.onChange(); }
        if (n.link) { window.location.href = n.link; }
      });
      li.appendChild(btn);
      listEl.appendChild(li);
    });
  };

  /* Full notifications page rendering.
     options: source, filterEl (optional Unread/All toggle container),
     emptyEl (optional empty-state node), onChange callback. */
  pc.renderNotificationPage = function (listEl, options) {
    options = options || {};
    var source = options.source || [];
    listEl = typeof listEl === "string" ? document.querySelector(listEl) : listEl;
    if (!listEl) { return; }
    trackNotificationList(function () { pc.renderNotificationPage(listEl, options); }, listEl);

    var visible = options.showUnreadOnly ? source.filter(function (n) { return n.unread; }) : source;
    listEl.innerHTML = "";

    if (visible.length === 0) {
      if (options.emptyEl) {
        options.emptyEl.hidden = false;
        listEl.hidden = true;
      } else {
        var li = document.createElement("li");
        li.className = "pc-empty";
        li.innerHTML = '<div class="pc-empty-glyph" aria-hidden="true">🔕</div>' +
          '<h3>' + pc.escapeHtml(options.showUnreadOnly
            ? t("messages.allCaughtUp", null, "You\u2019re all caught up")
            : t("messages.noNotificationsYet", null, "No notifications yet")) + '</h3>' +
          '<p>' + pc.escapeHtml(options.showUnreadOnly
            ? t("messages.noUnreadNotifications", null, "No unread notifications. New alerts about your complaints will appear here.")
            : t("messages.activityWillAppear", null, "Activity about complaints will appear here.")) + '</p>';
        listEl.appendChild(li);
      }
      return;
    }
    if (options.emptyEl) {
      options.emptyEl.hidden = true;
      listEl.hidden = false;
    }

    visible.forEach(function (n, index) {
      var li = document.createElement("li");
      li.className = "p-3 pc-notif-row" + (index > 0 ? " border-top" : "");
      if (n.unread) { li.classList.add("pc-notif-row-unread"); }
      li.innerHTML = notifItemBody(n, false);

      var actions = document.createElement("div");
      actions.className = "pc-notif-actions d-flex gap-2 flex-wrap";

      var toggle = document.createElement("button");
      toggle.type = "button";
      toggle.className = "pc-btn pc-btn-ghost pc-btn-sm";
      toggle.textContent = n.unread
        ? t("common.markAsRead", null, "Mark as read")
        : t("common.markAsUnread", null, "Mark as unread");
      toggle.setAttribute("aria-label",
        (n.unread ? t("common.markAsRead", null, "Mark as read")
                  : t("common.markAsUnread", null, "Mark as unread")) +
        " \u201C" + xlate(n.title) + "\u201D");
      toggle.addEventListener("click", function () {
        /* Capture intent BEFORE flipping: onMark must receive the desired
           server state (read=true when marking read). Sending the post-flip
           n.unread here would POST read=false — which the backend implements
           as "delete read receipt" — so mark-as-read silently became a
           no-op delete (200 OK, nothing persisted). */
        var markRead = n.unread;
        n.unread = !n.unread;
        if (window.pcData && typeof window.pcData.save === "function") { window.pcData.save(); }
        if (typeof options.onMark === "function") { options.onMark(n, markRead); }
        if (typeof options.onChange === "function") { options.onChange(); }
      });
      actions.appendChild(toggle);

      if (n.link) {
        var view = document.createElement("a");
        view.className = "pc-btn pc-btn-outline pc-btn-sm";
        view.href = n.link;
        view.textContent = t("common.viewComplaint", null, "View complaint");
        if (n.unread) {
          view.addEventListener("click", function () {
            n.unread = false;
            if (window.pcData && typeof window.pcData.save === "function") { window.pcData.save(); }
            if (typeof options.onMark === "function") { options.onMark(n, true); }
          });
        }
        actions.appendChild(view);
      }
      li.appendChild(actions);
      listEl.appendChild(li);
    });
  };

  /* Header helpers: unread badge, sidebar chip, bell aria-label. The last
     source is remembered so a language switch can refresh the interpolated
     count text ("3 new" / "3 नई") without waiting for a data refresh. */
  var lastNotifSource = null;

  window.addEventListener("pc:language-changed", function () {
    if (lastNotifSource) { pc.syncNotificationBadges(lastNotifSource); }
  });

  pc.syncNotificationBadges = function (source) {
    if (source) { lastNotifSource = source; }
    var unread = countUnread(source || []);
    var badge = document.getElementById("nav-unread-count");
    if (badge) {
      badge.textContent = unread;
      badge.hidden = unread === 0;
      var visually = badge.querySelector(".visually-hidden");
      if (visually) {
        badge.innerHTML = unread + '<span class="visually-hidden">' +
          pc.escapeHtml(t("common.unread", null, "Unread")) + '</span>';
      }
    }
    var sidebarChip = document.getElementById("sidebar-unread");
    if (!sidebarChip) {
      /* Shared-component fallback: a sidebar whose Notifications link ships
         without the chip still gets a live unread count — created once here
         and synced on every subsequent call, so no page needs its own copy
         of this markup (previously the chip silently went stale/missing on
         submit-complaint, my-complaints, profile, settings, detail, ...). */
      var sidebarLink = document.querySelector('.pc-sidebar a.pc-sidebar-link[href*="notifications.html"]');
      if (sidebarLink) {
        sidebarChip = document.createElement("span");
        sidebarChip.className = "pc-badge pc-badge-neutral ms-auto";
        sidebarChip.id = "sidebar-unread";
        sidebarChip.hidden = true;
        sidebarLink.appendChild(sidebarChip);
      }
    }
    if (sidebarChip) {
      sidebarChip.textContent = t("filters.countNew", { count: unread }, unread + " new");
      sidebarChip.hidden = unread === 0;
    }
    var bell = document.getElementById("pc-notif-bell");
    if (bell) {
      bell.setAttribute("aria-label",
        t("nav.notificationsUnread", { count: unread }, "Notifications (" + unread + " unread)"));
    }
    return unread;
  };

  /* ------------------------------------------------------------------
     7. UTILITIES
  ------------------------------------------------------------------ */
  /* Fixed-navbar offset: the CSS reserves space with --pc-navbar-height, a
     DESIGN constant (3.5rem = one row). The bar itself uses min-height, so on
     narrow screens (tablet portrait, high zoom) its title, search box and
     actions legitimately wrap onto a second row and it renders TALLER than the
     constant. The page then kept reserving only one row and the first heading
     slid underneath the bar. Measuring the rendered bar and publishing the
     real height into --pc-navbar-actual-height (which body padding-top and the
     sidebar's `top` prefer, falling back to the constant) keeps the reserved
     space correct at every width and zoom without hard-coding a second size.
     Nothing about the bar's own design changes. */
  pc.syncNavbarHeight = function () {
    var navbar = document.querySelector(".pc-navbar");
    if (!navbar) { return; }
    var height = Math.round(navbar.getBoundingClientRect().height);
    if (height <= 0) { return; }
    var root = document.documentElement;
    var current = parseFloat(root.style.getPropertyValue("--pc-navbar-actual-height")) || 0;
    /* Write only on a real change: the observer below would otherwise re-notify
       itself on every measured pixel. */
    if (Math.round(current) !== height) {
      root.style.setProperty("--pc-navbar-actual-height", height + "px");
    }
  };

  /* Keep the reserved space equal to the bar's RENDERED height at all times,
     not just at two fixed moments: the language selector and theme toggle are
     injected after first paint and can wrap the bar onto another row (measured:
     the bar grew by 8px after `load` on phone widths). ResizeObserver reports
     every size change of the bar itself, which is exactly the signal the
     reserved offset needs; the `load` + resize hooks stay as a fallback for
     environments without ResizeObserver. The bar is position:fixed, so writing
     the variable cannot resize the bar and the observer cannot loop. */
  pc.watchNavbarHeight = function () {
    pc.syncNavbarHeight();
    var navbar = document.querySelector(".pc-navbar");
    if (navbar && typeof window.ResizeObserver === "function") {
      new window.ResizeObserver(pc.syncNavbarHeight).observe(navbar);
    }
    if (document.readyState !== "complete") {
      window.addEventListener("load", pc.syncNavbarHeight);
    }
  };

  pc.escapeHtml = function (value) {
    return String(value == null ? "" : value)
      .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;").replace(/'/g, "&#39;");
  };

  /* Department display label for a value that may arrive as the internal token
     (ROAD_DEPARTMENT) or as the server's display name ("Road Department"):
     both resolve to the catalog label, and an unknown value falls back to a
     readable form of the token. */
  pc.deptLabel = function (value) { return prettyEnum("department", value); };

  /* System-generated text that can be stored alongside a complaint: the AI
     pipeline's manual-review placeholder summary is the one such sentence in
     the dataset. Renderers pass the value through here, so an exact catalog
     entry is shown in the active language while every title a citizen typed
     comes back untouched (the catalog match is exact, never a pattern). */
  pc.systemText = function (value) {
    var text = String(value == null ? "" : value);
    if (!pc.i18n || !pc.i18n.txt) { return text; }
    return pc.i18n.txt(text);
  };

  /* Department display name for the admin directories. A known integration
     department is shown through the catalog ("ROAD_DEPARTMENT" -> "रस्ता
     विभाग") so the same department reads the same way on every page; a
     department an administrator created is not in the catalog, so its stored
     display name is used unchanged. The database row is never modified. */
  pc.departmentName = function (code, storedName) {
    var token = String(code == null ? "" : code);
    var key = pc.i18n && pc.i18n.labelKey ? pc.i18n.labelKey(token) : null;
    if (key && key.indexOf("department.") === 0) {
      return pc.t(key, null, storedName || token);
    }
    return storedName || token;
  };

  /* Server-composed attribution ("P. Iyer - Electrical Department") puts an
     internal department token next to a person's name. The name is data and is
     never touched; the department part is shown through the catalog label.
     Separators seen in stored rows: "-", "–", "—", the middle dot "·" and the
     cp437-decoded double of that dot ("┬À"), which older rows carry from an
     encoding round-trip. Only the separator is normalised for display - the
     stored value is never rewritten. */
  var ATTRIBUTION_SEP = /\s*(?:-|\u2013|\u2014|\u00b7|\u252c\u00c0|\u00c2\u00b7)\s*/;

  pc.localizeAttribution = function (value) {
    var text = String(value == null ? "" : value);
    var parts = text.split(ATTRIBUTION_SEP);
    if (parts.length < 2) { return text; }
    var tail = parts.pop();
    /* The department part is only replaced when the catalog actually knows it
       as a department (the internal token ROAD_DEPARTMENT or the display name
       "Road Department"). Anything else - a hyphenated surname, a designation -
       is left exactly as stored. */
    var key = pc.i18n && pc.i18n.labelKey ? pc.i18n.labelKey(tail) : null;
    if (!key || key.indexOf("department.") !== 0) { return text; }
    return parts.join(" · ") + " · " + pc.t(key, null, tail);
  };

  /* Locale-aware date: English keeps the previous output, Hindi/Marathi use
     the active locale's date order. Ids, numbers and stored values are never
     rewritten — only the presented date text changes. */
  pc.formatDate = function (value) {
    if (pc.i18n && pc.i18n.formatDate) { return pc.i18n.formatDate(value); }
    var d = value instanceof Date ? value : new Date(value);
    if (isNaN(d.getTime())) { return String(value || ""); }
    return d.toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
  };

  /* ------------------------------------------------------------------
     7. AUTO-INIT (runs on DOMContentLoaded)
  ------------------------------------------------------------------ */
  document.addEventListener("DOMContentLoaded", function () {
    /* Portal pages declare their role via <body data-role="...">; only pages
       that opt in with data-pc-role-preview restore the persisted choice. */
    var declared = document.body.getAttribute("data-role");
    var saved = declared || "citizen";
    if (document.body.hasAttribute("data-pc-role-preview")) {
      try { saved = localStorage.getItem(ROLE_KEY) || saved; } catch (e) { /* ignore */ }
    }
    pc.setRole(saved);

    /* Desktop sidebar collapse toggle: the shipped button is hidden on
       desktop (d-lg-none) for the mobile drawer; inject a desktop clone
       next to it BEFORE initSidebar so the shared handler attaches to both. */
    (function () {
      var mobileBtn = document.querySelector("[data-pc-sidebar-toggle]");
      if (!mobileBtn || !mobileBtn.classList.contains("d-lg-none") ||
          document.getElementById("pc-sidebar-toggle-desktop")) { return; }
      var desktopBtn = document.createElement("button");
      desktopBtn.type = "button";
      desktopBtn.id = "pc-sidebar-toggle-desktop";
      desktopBtn.className = "btn pc-btn pc-btn-ghost text-white d-none d-lg-inline-flex pc-sidebar-toggle-desktop";
      desktopBtn.setAttribute("data-pc-sidebar-toggle", "");
      desktopBtn.setAttribute("aria-expanded", "true");
      desktopBtn.setAttribute("aria-label", t("nav.toggleSidebar", null, "Toggle sidebar"));
      desktopBtn.textContent = "☰";
      mobileBtn.parentNode.insertBefore(desktopBtn, mobileBtn);
    })();

    pc.initSidebar();
    pc.initSidebarActive();

    /* Notification lists are re-rendered once the catalogs are ready (a first
       paint before they load bakes in the English fallback, which the DOM pass
       cannot re-match) and again on every language change. */
    if (pc.i18n && pc.i18n.onLangChange) { pc.i18n.onLangChange(rerenderNotificationLists); }

    /* Reserved space for the fixed navbar. Measured here, then kept in sync by
       ResizeObserver (and the `load` fallback) because late injections — the
       language selector, a font swap — can still change the bar's height. */
    pc.watchNavbarHeight();
    if (pc.i18n && pc.i18n.onLangChange) { pc.i18n.onLangChange(pc.syncNavbarHeight); }

    /* Citizen top-header notification bell: owned by auth-guard.js since the
       portal-session fix. The guard wires the bell from the REAL backend
       notifications (/api/notifications — derived from actual complaint
       events, scoped to the signed-in citizen) on every citizen page, so
       there is exactly one wiring and no sample/demo data involved here. */

    /* Officer/admin top-header notification bell: owned by auth-guard.js, the
       same as the citizen bell. The guard wires every portal's bell from the
       REAL backend notifications (/api/notifications — scoped server-side to
       the signed-in account's role: an officer sees their department's work, an
       admin the system-wide queue), including the unread badge, the Mark-all
       action and cross-tab refresh.

       The previous demo wiring lived here: it rendered the staff bell from
       sample-data.js and reset the badge to 0 immediately after the real data
       arrived (a visible "0 unread" next to a full, unread list). It is
       removed deliberately — one wiring, one source of truth.

       No portal page loads sample-data.js any more; only the design-system
       showcase (index.html) still does, and it reads pcData itself. This file
       therefore never touches it at render time, and its click handlers guard
       the optional legacy store with window.pcData rather than a bare
       identifier (which would throw a ReferenceError on pages without it). */

    // any element with data-pc-role-set="<role>" switches the theme
    document.querySelectorAll("[data-pc-role-set]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        pc.setRole(btn.getAttribute("data-pc-role-set"));
      });
    });
  });

  window.pc = pc;
})();
