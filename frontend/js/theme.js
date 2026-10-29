/* =====================================================================
   Theme toggle — shared by all three portals
   ---------------------------------------------------------------------
   Injects one accessible sun/moon button into the navbar (next to the
   language selector, i.e. with the settings controls) and keeps the theme
   in sync with the per-portal preference.

   Preferences are PER PORTAL and stored under their own keys:
       publicComplaint_citizen_theme
       publicComplaint_officer_theme
       publicComplaint_admin_theme
   Changing one portal's theme never touches another portal's key. The
   language preference (pc.lang, js/i18n.js) is a separate concern and is
   deliberately not coupled to the theme.

   js/theme-init.js (in <head>) has already applied the saved theme before
   first paint; this file only renders and updates the control.
   ===================================================================== */
(function () {
  "use strict";

  /* theme-init.js runs in <head> but design-system.js replaces window.pc at the
     end of <body>, so the bootstrap is read from its own global first. */
  var store = window.pcThemeInit || (window.pc && window.pc.themeStore);
  if (!store) { return; }              /* theme-init.js missing: leave the page alone */
  var pc = window.pc;
  pc.themeStore = store;               /* re-expose for page code */

  var ICON_MOON =
    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" ' +
    'stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">' +
    '<path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8Z"/></svg>';
  var ICON_SUN =
    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" ' +
    'stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">' +
    '<circle cx="12" cy="12" r="4.2"/>' +
    '<path d="M12 2.4v2.2M12 19.4v2.2M2.4 12h2.2M19.4 12h2.2M5.2 5.2l1.6 1.6M17.2 17.2l1.6 1.6M18.8 5.2l-1.6 1.6M6.8 17.2l-1.6 1.6"/></svg>';

  function t(key, fallback) {
    return pc.i18n && pc.i18n.t ? pc.i18n.t(key, null, fallback) : fallback;
  }

  /* The live portal: body[data-role] once parsed, else the filename/?portal=
     decision theme-init.js made for the head. */
  function portalName() {
    var role = document.body && document.body.getAttribute("data-role");
    return role && store.keys[role] ? role : store.portal();
  }

  function storageKey(portal) { return store.keys[portal]; }

  function current() {
    return document.documentElement.getAttribute("data-theme") === "dark" ? "dark" : "light";
  }

  function save(theme, portal) {
    try { localStorage.setItem(storageKey(portal), theme); } catch (e) { /* private mode */ }
  }

  function element() { return document.getElementById("pc-theme-toggle"); }

  function render() {
    var btn = element();
    if (!btn) { return; }
    var dark = current() === "dark";
    var label = dark
      ? t("theme.switchToLight", "Switch to light mode")
      : t("theme.switchToDark", "Switch to dark mode");
    btn.innerHTML = dark ? ICON_SUN : ICON_MOON;
    btn.setAttribute("aria-label", label);
    btn.setAttribute("title", label);
    btn.setAttribute("aria-pressed", dark ? "true" : "false");
    btn.setAttribute("data-theme-state", dark ? "dark" : "light");
  }

  function apply(theme, persist) {
    var portal = portalName();
    var value = store.apply(theme);
    if (persist) { save(value, portal); }
    render();
    return value;
  }

  function toggle() {
    apply(current() === "dark" ? "light" : "dark", true);
  }

  /* Keyboard users get the same affordance as pointer users (Enter/Space are
     native button behaviour); nothing hover-dependent here. */

  function build() {
    var btn = document.createElement("button");
    btn.type = "button";
    btn.id = "pc-theme-toggle";
    btn.className = "pc-theme-toggle";
    btn.setAttribute("aria-pressed", "false");
    btn.addEventListener("click", toggle);
    return btn;
  }

  /* Mirror of i18n.js mountSelector(): land in the navbar settings group
     (beside the language selector / role chip) and fall back the same way on
     pages that have no navbar. */
  function mount() {
    if (element()) { return; }
    var btn = build();

    var langWrap = document.querySelector(".pc-lang-select");
    if (langWrap && langWrap.parentNode) { langWrap.after(btn); render(); return; }

    var chip = document.querySelector("[data-pc-role-chip]");
    if (chip && chip.parentNode) { chip.parentNode.insertBefore(btn, chip); render(); return; }

    var bell = document.getElementById("pc-notif-bell");
    if (bell && bell.closest(".dropdown") && bell.closest(".dropdown").parentNode) {
      bell.closest(".dropdown").parentNode.insertBefore(btn, bell.closest(".dropdown"));
      render();
      return;
    }

    var bar = document.querySelector(".pc-navbar .container, .pc-navbar .container-fluid");
    if (bar) { bar.appendChild(btn); render(); return; }

    var card = document.querySelector(".pc-auth-card .pc-card-body");
    if (card) {
      btn.classList.add("pc-theme-toggle-on-card");
      card.insertBefore(btn, card.firstChild);
      render();
      return;
    }
  }

  /* Keep the two injected settings controls side by side: i18n.js mounts the
     language selector on its own schedule, so re-place when it appears. */
  function place() {
    var btn = element();
    var langWrap = document.querySelector(".pc-lang-select");
    if (btn && langWrap && langWrap.parentNode && btn.previousElementSibling !== langWrap) {
      langWrap.after(btn);
    }
  }

  function watchRole() {
    if (!window.MutationObserver || !document.body) { return; }
    var portal = portalName();
    new MutationObserver(function () {
      var next = portalName();
      if (next === portal) { return; }
      portal = next;
      /* A different portal means a different preference: show that portal's
         saved theme instead of leaking this one across. */
      store.apply(store.read(storageKey(next)) || store.osPreference());
      render();
    }).observe(document.body, { attributes: true, attributeFilter: ["data-role"] });
  }

  function boot() {
    mount();
    place();
    watchRole();
    render();
    if (pc.i18n && pc.i18n.onLangChange) {
      pc.i18n.onLangChange(function () { place(); render(); });
    }
  }

  pc.theme = {
    current: current,
    set: function (theme) { return apply(theme, true); },
    toggle: toggle,
    portal: portalName,
    storageKey: function () { return storageKey(portalName()); },
    mount: boot,
    render: render
  };

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", boot);
  } else {
    boot();
  }
})();
