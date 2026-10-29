/* =====================================================================
   Theme bootstrap — loaded in <head> by every page, BEFORE first paint.
   ---------------------------------------------------------------------
   Why a separate file: the saved theme has to be on <html> before the
   stylesheets paint, otherwise a dark-mode user sees a white flash on every
   navigation. A blocking script in <head> guarantees the attribute is set
   first, and keeping the logic here means the 28 pages only add one tag.

   Preferences are PER PORTAL, mirroring the per-portal sidebar-collapse
   pattern in design-system.js (pc.sidebar.collapsed.<role>):
       publicComplaint_citizen_theme
       publicComplaint_officer_theme
       publicComplaint_admin_theme
   Nothing here touches auth, sessions or the backend.

   js/theme.js (end of body) owns the toggle UI and writes these keys.
   ===================================================================== */
(function () {
  "use strict";

  var KEYS = {
    citizen: "publicComplaint_citizen_theme",
    officer: "publicComplaint_officer_theme",
    admin: "publicComplaint_admin_theme"
  };
  var VALID = { light: true, dark: true };

  function has(object, key) { return Object.prototype.hasOwnProperty.call(object, key); }

  /* Which portal owns the preference on this page.
     1. ?portal= wins: shared pages can render a portal other than their
        filename (the login pages read it to set body[data-role]).
     2. Otherwise the filename prefix (citizen-* / officer-* / admin-*).
     3. Public pages (landing.html, index.html) are citizen-facing.
     The head runs before <body> is parsed, so data-role is not readable yet
     at this point — theme.js re-checks it once the DOM exists. */
  function portal() {
    try {
      var requested = new URLSearchParams(window.location.search).get("portal");
      if (requested && has(KEYS, requested.toLowerCase())) { return requested.toLowerCase(); }
    } catch (e) { /* no URLSearchParams: fall through to the filename */ }
    var match = /(?:^|\/)(citizen|officer|admin)-/.exec(window.location.pathname);
    if (match) { return match[1]; }
    var role = document.body && document.body.getAttribute("data-role");
    return role && has(KEYS, role) ? role : "citizen";
  }

  function read(key) {
    try {
      var value = localStorage.getItem(key);
      return VALID[value] ? value : null;
    } catch (e) { return null; }   /* private mode / storage disabled */
  }

  /* Only ever an initial default: a saved choice always takes priority. */
  function osPreference() {
    try {
      return window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches
        ? "dark" : "light";
    } catch (e) { return "light"; }
  }

  /* Shared surface used by theme.js as well. `data-theme` drives the design
     tokens in design-system.css; the matching Bootstrap flag themes the
     vendored 5.3 components (inputs, dropdowns, modals, tooltips). */
  var store = {
    keys: KEYS,
    portal: portal,
    read: read,
    osPreference: osPreference,
    apply: function (theme) {
      var value = VALID[theme] ? theme : "light";
      var root = document.documentElement;
      root.setAttribute("data-theme", value);
      root.setAttribute("data-bs-theme", value);
      return value;
    }
  };

  /* design-system.js replaces window.pc wholesale when it loads at the end of
     <body>, which would drop anything this head script registered there. So the
     bootstrap also publishes itself on its own global; theme.js reads that and
     re-exposes it as pc.themeStore once window.pc is final. */
  window.pcThemeInit = store;
  if (window.pc) { window.pc.themeStore = store; }

  store.apply(read(KEYS[portal()]) || osPreference());
})();
