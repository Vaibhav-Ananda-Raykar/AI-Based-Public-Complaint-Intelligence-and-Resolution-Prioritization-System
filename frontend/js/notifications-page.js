(function () {
  "use strict";
  /* Full notifications page — REAL backend notifications.
     /api/notifications derives items from actual complaint events for the
     signed-in account and scopes them by role (citizen: own complaints,
     officer: own department, admin: system-wide). Read state persists in
     app_data.notification_reads, so it survives navigation, reloads and
     restarts. The navbar bell + badge are wired centrally by auth-guard.js;
     this module renders the page list, the unread filter and the summary, and
     stays in step with the bell through the pc:notifications-updated event. */
  if (!window.pcApi || !window.pc) { return; }

  var pageList = document.getElementById("page-notification-list");
  if (!pageList) { return; }
  var summary = document.getElementById("notification-summary");
  var filterBtn = document.getElementById("filter-toggle");
  var markAllBtn = document.getElementById("mark-all-read");

  var source = [];
  var showUnreadOnly = false;
  var loaded = false;
  /* Dashboard panels embed this list and only want a preview of the newest
     items (with a "View all" link beside them); the full page omits the
     attribute and renders the whole feed. The unread filter is applied before
     the cap so an unread item is never hidden behind the preview limit.
     The unread BADGE always counts the full feed, never the preview. */
  var limitAttr = pageList.getAttribute && pageList.getAttribute("data-notification-limit");
  var limit = limitAttr ? parseInt(limitAttr, 10) : 0;
  if (!(limit > 0)) { limit = 0; }

  function render() {
    var visible = showUnreadOnly ? source.filter(function (n) { return n.unread; }) : source;
    if (limit > 0) { visible = visible.slice(0, limit); }
    pc.renderNotificationPage(pageList, {
      source: visible, showUnreadOnly: showUnreadOnly, onMark: persist, onChange: render
    });
    var unread = source.filter(function (n) { return n.unread; }).length;
    if (summary) {
      summary.textContent = pc.t("filters.unreadOfTotal",
        { unread: unread, total: source.length },
        unread + " unread of " + source.length + " total");
    }
    pc.syncNotificationBadges(source);
    if (markAllBtn) { markAllBtn.disabled = unread === 0; }
    if (filterBtn) {
      filterBtn.textContent = showUnreadOnly ? "Show all notifications" : "Show unread only";
      filterBtn.setAttribute("aria-pressed", showUnreadOnly ? "true" : "false");
    }
  }

  function apply(list) {
    source = list || [];
    loaded = true;
    render();
  }

  function persist(n, read) {
    if (!n || !n.id) { return; }
    pcApi.notificationsMarkRead(n.id, read !== false)
      .then(apply)
      .catch(function () { /* transient: the local flag is already applied */ });
  }

  function refresh() {
    pcApi.notifications().then(apply).catch(function () {
      if (!loaded) { apply([]); }
    });
  }

  if (filterBtn) {
    filterBtn.addEventListener("click", function () {
      showUnreadOnly = !showUnreadOnly;
      render();
    });
  }
  if (markAllBtn) {
    markAllBtn.addEventListener("click", function () {
      pcApi.notificationsMarkRead("__ALL__", true).then(function (list) {
        apply(list);
        pc.toast("All notifications marked as read.", { type: "success" });
      }).catch(function () { /* transient */ });
    });
  }

  /* Keep this page in sync with the bell wired by auth-guard.js. */
  window.addEventListener("pc:notifications-updated", function (e) {
    if (e && e.detail && e.detail.source) { apply(e.detail.source); }
  });
  /* Refresh when the tab becomes active again, so actions taken elsewhere show
     up without a manual reload (no polling). */
  document.addEventListener("visibilitychange", function () {
    if (!document.hidden) { refresh(); }
  });

  if (pc.i18n && pc.i18n.onLangChange) { pc.i18n.onLangChange(render); }
  refresh();
})();
