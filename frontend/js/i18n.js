/* =====================================================================
   Internationalization (i18n) — shared engine for every portal page.

   Loaded AFTER design-system.js (it extends the `pc` namespace) and BEFORE
   page scripts, so page code can call pc.t(...) / pc.i18n.* directly.

   Design
   ------
   1. Central catalogs: frontend/locales/{en,hi,mr}.json. Every user-facing
      string lives there — nothing language-specific is written in HTML or
      page JavaScript.
   2. Two lookup modes, one catalog:
        pc.t("nav.dashboard")            -> by semantic key (used by JS)
        pc.i18n.txt("Dashboard")          -> by English source text (used by
                                             the DOM pass, so static markup
                                             needs no per-element markup)
      The English catalog doubles as the reverse index: its values ARE the
      source strings found in the markup.
   3. The DOM pass walks text nodes and the label attributes (placeholder,
      title, aria-label, alt) and replaces exact matches. A MutationObserver
      repeats the pass for dynamically rendered HTML, which is how tables,
      badges, toasts and modals get translated without touching each page.
   4. Internal values (status tokens, department codes, category enums,
      complaint ids, dates) are never rewritten: only their DISPLAY labels
      are translated, through pc.i18n.label(...) and the design-system
      badge/label helpers. The database and API keep their stable values.
   5. Stored complaint text (descriptions, locations, citizen names) is data,
      not UI: renderers mark those nodes with data-i18n-skip and the pass
      leaves them untouched.

   Persistence: localStorage "pc.lang" (default English). No credentials,
   tokens or personal data are stored by this module.
   ===================================================================== */
(function () {
  "use strict";

  var pc = (window.pc = window.pc || {});

  var STORAGE_KEY = "pc.lang";
  var DEFAULT_LANG = "en";
  var CATALOG_DIR = "locales/";

  /* Languages are data, not code: adding one means adding a locale file and
     one entry here — no other change in the application. */
  var LANGS = [
    { code: "en", label: "English", locale: "en-IN" },
    { code: "hi", label: "हिन्दी", locale: "hi-IN" },
    { code: "mr", label: "मराठी", locale: "mr-IN" }
  ];

  var catalogs = {};        /* code -> flat {key: value} */
  var reverse = null;       /* english text -> key */
  /* Every string this module has produced ("Complaint ID" -> "शिकायत आईडी"),
     whatever the language. It lets a language switch recover the English
     source from text that is already translated, so Hindi -> Marathi works
     instead of leaving the previous language on screen. */
  var writtenOut = {};
  /* Raw internal tokens whose label differs from the token itself
     ("ROAD" -> "Road", "IN_PROGRESS" -> "In Progress"). The database and
     the API keep the stable token; only its display label changes. */
  var enumIndex = {};
  /* lower-cased catalog key -> real key, so a canonical token from the API
     (NOT_ANALYZED) finds the mixed-case catalog key (category.notAnalyzed). */
  var loweredKeys = {};
  var current = DEFAULT_LANG;
  var ready = false;
  var pending = [];
  /* Renderers for text the DOM pass cannot reach: values built by
     concatenation or interpolation ("Welcome back, Arjun", "3 shown") are not
     catalog keys once the data is glued on, so those pages re-render on every
     language change instead. */
  var watchers = [];

  var SKIP_TAGS = { SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, CODE: 1, PRE: 1, TEXTAREA: 1, SVG: 1 };
  var ATTRS = ["placeholder", "title", "aria-label", "alt"];
  var HAS_BRACE = /\{/;

  function flatten(catalog, prefix, out) {
    out = out || {};
    for (var key in catalog) {
      if (!Object.prototype.hasOwnProperty.call(catalog, key)) { continue; }
      var value = catalog[key];
      var full = prefix ? prefix + "." + key : key;
      if (value && typeof value === "object") {
        flatten(value, full, out);
      } else if (typeof value === "string") {
        out[full] = value;
      }
    }
    return out;
  }

  function byCode(code) {
    for (var i = 0; i < LANGS.length; i++) {
      if (LANGS[i].code === code) { return LANGS[i]; }
    }
    return LANGS[0];
  }

  function readStored() {
    var value = null;
    try { value = localStorage.getItem(STORAGE_KEY); } catch (e) { /* private mode */ }
    var known = false;
    for (var i = 0; i < LANGS.length; i++) {
      if (LANGS[i].code === value) { known = true; }
    }
    return known ? value : DEFAULT_LANG;
  }

  /* ---------------- lookups ---------------- */

  function interpolate(text, params) {
    if (!params) { return text; }
    return text.replace(/\{(\w+)\}/g, function (match, name) {
      return params[name] === undefined || params[name] === null ? match : String(params[name]);
    });
  }

  /** Translation by semantic key. `fallback` is used when the catalog has no
      entry (and before the catalogs finish loading). */
  pc.t = function (key, params, fallback) {
    var table = catalogs[current] || {};
    var text = table[key];
    if (text === undefined && current !== DEFAULT_LANG) { text = (catalogs[DEFAULT_LANG] || {})[key]; }
    if (text === undefined) { text = fallback; }
    if (text === undefined) { return key; }
    return interpolate(text, params);
  };

  /** Translation by English source text. Unknown text is returned unchanged,
      so raw backend messages and data keep their meaning. */
  function txt(source) {
    if (!ready || !reverse) { return source; }
    var key = reverse[source];
    if (!key) { return source; }
    var table = catalogs[current] || {};
    var text = table[key];
    if (text === undefined) { text = (catalogs[DEFAULT_LANG] || {})[key]; }
    if (text === undefined) { return source; }
    if (text !== source) { writtenOut[text] = source; }
    return text;
  }

  /** Catalog key for a piece of on-screen text:
      1. the text is an English source string,
      2. the text is a translation this module produced earlier (so switching
         Hindi -> Marathi can recover the English source), or
      3. the text is a raw internal value shown as-is ("ROAD", "GENERAL
         ADMINISTRATION", "IN_PROGRESS") — the database/API keeps the stable
         token, only its label is translated.
      Returns null for data (complaint titles, ids, backend prose). */
  function keyFor(text) {
    if (!reverse) { return null; }
    if (Object.prototype.hasOwnProperty.call(reverse, text)) { return reverse[text]; }
    var src = writtenOut[text];
    if (src !== undefined && Object.prototype.hasOwnProperty.call(reverse, src)) { return reverse[src]; }
    if (enumIndex && Object.prototype.hasOwnProperty.call(enumIndex, text)) { return enumIndex[text]; }
    return null;
  }

  function englishOf(key, fallback) {
    var value = (catalogs[DEFAULT_LANG] || {})[key];
    return value === undefined ? fallback : value;
  }

  /** Display label for an internal value (status token, category enum,
      department code, priority level). The value itself is never changed. */
  function label(kind, value) {
    if (value === null || value === undefined || value === "") { return ""; }
    var key = kind + "." + value;
    var table = catalogs[current] || {};
    if (table[key] === undefined && (catalogs[DEFAULT_LANG] || {})[key] === undefined) {
      /* The API sends canonical tokens (NOT_ANALYZED, PENDING) while catalog
         keys are mixed case (category.notAnalyzed). Resolve the token to the
         key that exists instead of falling through to the pretty-printer,
         which would show the raw token shape instead of a translation. */
      var resolved = loweredKeys[key.toLowerCase()];
      if (resolved !== undefined) { return pc.t(resolved, null, String(value)); }
    }
    if (table[key] !== undefined || (catalogs[DEFAULT_LANG] || {})[key] !== undefined) {
      return pc.t(key, null, String(value));
    }
    /* Fall back to a readable form of the raw token (ROAD_DEPARTMENT ->
       "Road Department") when no label exists for it. */
    return String(value).replace(/_/g, " ").toLowerCase()
      .replace(/\b\w/g, function (c) { return c.toUpperCase(); });
  }

  /** Catalog key for an internal value whose *kind* the caller does not
      know: a raw token ("WATER", "ROAD_DEPARTMENT"), a lower-cased token
      ("water") or an already English display label ("Not analyzed"). Pages
      call `pc.labelize(value)` with a category, a status, a priority or a risk
      level, so every enum section is tried in turn. Returns null when nothing
      matches, which leaves the caller free to pretty-print the value. */
  function labelKey(value) {
    /* Called by design-system helpers that may run before the catalogs are
       loaded (pages render immediately). There is nothing to resolve yet, so
       the caller keeps its English fallback and re-renders once ready. */
    if (!ready || !reverse) { return null; }
    if (value === null || value === undefined) { return null; }
    var text = String(value).trim();
    if (!text) { return null; }
    var table = catalogs[DEFAULT_LANG] || {};
    if (Object.prototype.hasOwnProperty.call(table, text)) { return text; }
    if (Object.prototype.hasOwnProperty.call(enumIndex, text)) { return enumIndex[text]; }
    if (Object.prototype.hasOwnProperty.call(reverse, text)) { return reverse[text]; }
    var source = writtenOut[text];
    if (source !== undefined && Object.prototype.hasOwnProperty.call(reverse, source)) {
      return reverse[source];
    }
    for (var i = 0; i < ENUM_SECTIONS.length; i++) {
      var key = ENUM_SECTIONS[i] + "." + text;
      if (Object.prototype.hasOwnProperty.call(table, key)) { return key; }
      var lowered = loweredKeys[key.toLowerCase()];
      if (lowered !== undefined && lowered.indexOf(ENUM_SECTIONS[i] + ".") === 0) { return lowered; }
    }
    return null;
  }

  function locale() { return byCode(current).locale; }

  /* ---------------- DOM translation pass ---------------- */

  function skipped(node) {
    var el = node.nodeType === 1 ? node : node.parentNode;
    while (el && el.nodeType === 1) {
      if (el.hasAttribute && el.hasAttribute("data-i18n-skip")) { return true; }
      el = el.parentNode;
    }
    return false;
  }

  /* Markup wraps text over several lines ("…stored in the\n  database.");
     the browser collapses that whitespace, so the catalog match must ignore it
     too, otherwise every wrapped sentence is silently left in English. */
  function collapse(raw) {
    return String(raw).replace(/\s+/g, " ").trim();
  }

  function translateTextNode(node) {
    var raw = node.nodeValue;
    if (!raw) { return; }
    var flat = collapse(raw);
    if (!flat || flat.length < 2) { return; }

    var key = node.__pcKey;
    var shown = key ? pc.t(key, null, flat) : null;
    if (!key || (flat !== node.__pcSrc && flat !== shown)) {
      key = keyFor(flat);
      if (!key) {
        /* Not a UI string (complaint data, ids, backend text): leave it. */
        node.__pcKey = undefined;
        node.__pcSrc = undefined;
        return;
      }
      node.__pcKey = key;
      node.__pcSrc = writtenOut[flat] !== undefined ? writtenOut[flat] : englishOf(key, flat);
    }
    var text = pc.t(key, null, flat);
    if (text === flat) { return; }
    var lead = raw.match(/^\s*/)[0];
    var tail = raw.match(/\s*$/)[0];
    node.nodeValue = lead + text + tail;
    writtenOut[text] = node.__pcSrc;
  }

  function translateElement(el) {
    for (var i = 0; i < ATTRS.length; i++) {
      var attr = ATTRS[i];
      if (!el.hasAttribute || !el.hasAttribute(attr)) { continue; }
      var value = el.getAttribute(attr);
      if (!value || value.length < 2) { continue; }
      var store = el.__pcAttrs || (el.__pcAttrs = {});
      var key = store[attr];
      var flatValue = collapse(value);
      var shown = key ? pc.t(key, null, flatValue) : null;
      if (!key || (flatValue !== englishOf(key, flatValue) && flatValue !== shown)) {
        key = keyFor(flatValue);
        if (!key) { delete store[attr]; continue; }
        store[attr] = key;
      }
      var out = pc.t(key, null, flatValue);
      if (out !== value) {
        el.setAttribute(attr, out);
        writtenOut[out] = englishOf(key, flatValue);
      }
    }
  }

  /** Translate a subtree (defaults to the whole document). */
  function apply(root) {
    root = root || document.body;
    if (!root || !ready) { return; }

    if (root.nodeType === 3) { translateTextNode(root); return; }

    if (root.nodeType === 1 && SKIP_TAGS[root.tagName]) {
      /* A skipped tag protects its CONTENT, not its attributes. The text a
         citizen typed into a <textarea> is data and must never be rewritten,
         but its placeholder/title/aria-label are UI copy like any other
         control's — skipping the element entirely left every form hint in
         English. Translate the attributes, then stop before the content. */
      translateElement(root);
      return;
    }

    if (root.nodeType === 1) {
      if (root.hasAttribute && root.hasAttribute("data-i18n-skip")) { return; }
      translateElement(root);
    }

    var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT, {
      acceptNode: function (node) {
        if (node.nodeType === 1) {
          if (SKIP_TAGS[node.tagName]) {
            /* Same rule as above: a form control's own attributes are copy
               even though its value is not. */
            translateElement(node);
            return NodeFilter.FILTER_REJECT;
          }
          if (node.hasAttribute && node.hasAttribute("data-i18n-skip")) { return NodeFilter.FILTER_REJECT; }
          return NodeFilter.FILTER_ACCEPT;
        }
        return NodeFilter.FILTER_ACCEPT;
      }
    });

    var node = walker.currentNode === root ? walker.nextNode() : walker.currentNode;
    while (node) {
      if (node.nodeType === 3) { translateTextNode(node); }
      else if (node.nodeType === 1) { translateElement(node); }
      node = walker.nextNode();
    }
  }

  /* The DOM pass walks <body>, so the browser-tab title needs its own step:
     it is user-facing copy like any heading. The authored English title is
     captured once, so switching languages (and back to English) always
     resolves to the same catalog key. A page that sets its own title at
     runtime simply stops matching and is left untouched. */
  var pageTitle = null;

  function translateTitle() {
    if (pageTitle === null) { pageTitle = document.title; }
    var key = keyFor(collapse(pageTitle));
    if (key) { document.title = pc.t(key, null, pageTitle); }
  }

  function observe() {
    if (!window.MutationObserver) { return; }
    var observer = new MutationObserver(function (records) {
      for (var i = 0; i < records.length; i++) {
        var record = records[i];
        if (record.type === "characterData") { apply(record.target); continue; }
        for (var j = 0; j < record.addedNodes.length; j++) {
          apply(record.addedNodes[j]);
        }
      }
    });
    observer.observe(document.documentElement, { childList: true, subtree: true, characterData: true });
  }

  /* ---------------- language selector ---------------- */

  function buildSelector() {
    var wrap = document.createElement("div");
    wrap.className = "pc-lang-select";

    var labelEl = document.createElement("label");
    labelEl.className = "pc-lang-label visually-hidden";
    labelEl.setAttribute("for", "pc-lang");
    labelEl.textContent = pc.t("forms.language", null, "Language");

    var select = document.createElement("select");
    select.className = "form-select form-select-sm pc-lang-input";
    select.id = "pc-lang";
    select.setAttribute("aria-label", pc.t("forms.selectLanguage", null, "Select language"));
    select.setAttribute("title", pc.t("forms.language", null, "Language"));
    select.setAttribute("data-i18n-skip", ""); /* labels are the languages themselves */
    select.setAttribute("data-bs-theme", "dark");

    LANGS.forEach(function (lang) {
      var option = document.createElement("option");
      option.value = lang.code;
      option.textContent = lang.label;
      option.lang = lang.code;
      select.appendChild(option);
    });
    select.value = current;
    select.addEventListener("change", function () { setLang(this.value); });

    wrap.appendChild(labelEl);
    wrap.appendChild(select);
    return wrap;
  }

  function mountSelector() {
    if (document.getElementById("pc-lang")) { return; }
    var selector = buildSelector();

    var slot = document.querySelector("[data-pc-lang-slot]");
    if (!slot) {
      var chip = document.querySelector("[data-pc-role-chip]");
      if (chip && chip.parentNode) {
        chip.parentNode.insertBefore(selector, chip);
        return;
      }
    }
    if (!slot) {
      var bell = document.getElementById("pc-notif-bell");
      if (bell && bell.closest(".dropdown") && bell.closest(".dropdown").parentNode) {
        bell.closest(".dropdown").parentNode.insertBefore(selector, bell.closest(".dropdown"));
        return;
      }
    }
    if (!slot) {
      var nav = document.querySelector(".pc-navbar .container, .pc-navbar .container-fluid");
      if (nav) { nav.appendChild(selector); return; }
    }
    if (!slot) {
      var card = document.querySelector(".pc-auth-card .pc-card-body");
      if (card) { card.insertBefore(selector, card.firstChild); return; }
    }
    if (!slot) {
      var navList = document.querySelector(".navbar-nav");
      if (navList) {
        var li = document.createElement("li");
        li.className = "nav-item ms-lg-2 my-2 my-lg-0";
        li.appendChild(selector);
        navList.appendChild(li);
        return;
      }
    }
    (slot || document.body).appendChild(selector);
  }

  /* ---------------- language switching ---------------- */

  function setLang(code, options) {
    options = options || {};
    if (!byCode(code)) { code = DEFAULT_LANG; }
    current = code;
    try { localStorage.setItem(STORAGE_KEY, code); } catch (e) { /* private mode */ }
    document.documentElement.setAttribute("lang", code);
    document.documentElement.setAttribute("data-lang", code);

    var select = document.getElementById("pc-lang");
    if (select) {
      if (select.value !== code) { select.value = code; }
      /* The selector opts out of the DOM pass (its option labels are the
         language names themselves), so refresh its own chrome here. */
      select.setAttribute("aria-label", pc.t("forms.selectLanguage", null, "Select language"));
      select.setAttribute("title", pc.t("forms.language", null, "Language"));
    }
    var langLabel = document.querySelector('label[for="pc-lang"]');
    if (langLabel) { langLabel.textContent = pc.t("forms.language", null, "Language"); }

    apply(document.body);
    translateTitle();
    for (var w = 0; w < watchers.length; w++) { watchers[w](code); }

    /* Pages re-render data-driven text (counts, interpolation) on this event;
       everything else is already handled by the DOM pass. */
    try {
      window.dispatchEvent(new CustomEvent("pc:language-changed", { detail: { lang: code } }));
    } catch (e) { /* very old browsers */ }
    if (options.reload) { window.location.reload(); }
  }

  /* ---------------- catalog loading + boot ---------------- */

  function loadOne(code) {
    return fetch(CATALOG_DIR + code + ".json", { cache: "no-store" })
      .then(function (response) {
        if (!response.ok) { throw new Error("catalog " + code + ": " + response.status); }
        return response.json();
      })
      .then(function (catalog) {
        catalogs[code] = flatten(catalog);
      });
  }

  /* Sections whose keys are internal tokens (the API sends the token, the UI
     shows the label). One list drives both the raw-token index and the
     English fallback so a new value only needs a catalog entry. */
  var ENUM_SECTIONS = ["category", "department", "status", "priority", "urgency", "safetyRisk", "role"];

  function prettyToken(token) {
    return String(token).replace(/_/g, " ")
      .replace(/\b\w/g, function (c) { return c.toUpperCase(); });
  }

  function buildIndex() {
    reverse = {};
    enumIndex = {};
    loweredKeys = {};
    var table = catalogs[DEFAULT_LANG] || {};
    for (var key in table) {
      if (!Object.prototype.hasOwnProperty.call(table, key)) { continue; }
      var value = table[key];
      var lower = key.toLowerCase();
      if (loweredKeys[lower] === undefined) { loweredKeys[lower] = key; }
      /* Parametrised strings ("Showing {from}–{to}") never match a text node. */
      if (HAS_BRACE.test(value)) { continue; }
      if (reverse[value] === undefined) { reverse[value] = key; }
    }
    for (var i = 0; i < ENUM_SECTIONS.length; i++) {
      var section = ENUM_SECTIONS[i];
      for (var enumKey in table) {
        if (!Object.prototype.hasOwnProperty.call(table, enumKey)) { continue; }
        if (enumKey.indexOf(section + ".") !== 0) { continue; }
        var token = enumKey.slice(section.length + 1);
        if (enumIndex[token] === undefined) { enumIndex[token] = enumKey; }
        if (enumIndex[prettyToken(token)] === undefined) { enumIndex[prettyToken(token)] = enumKey; }
      }
    }
  }

  function boot() {
    current = readStored();
    document.documentElement.setAttribute("lang", current);
    document.documentElement.setAttribute("data-lang", current);

    var loads = LANGS.map(function (lang) {
      return loadOne(lang.code).catch(function () { /* keep going: English fallback */ });
    });

    return Promise.all(loads).then(function () {
      ready = true;
      pc.i18n.ready = true;
      buildIndex();
      mountSelector();
      apply(document.body);
      translateTitle();
      observe();
      /* Any page that already rendered before catalogs arrived can now be
         re-translated with one extra pass (idempotent). */
      pending.splice(0).forEach(function (fn) { fn(); });
      /* Components that build text by interpolation ("3 new", "21 found",
         "Showing 1–8 of 20") ran before the catalog was available and got the
         English fallback; this tells them to re-render now. */
      try {
        window.dispatchEvent(new CustomEvent("pc:language-changed", { detail: { lang: current, initial: true } }));
      } catch (e) { /* very old browsers */ }
    });
  }

  /* ---------------- public API ---------------- */

  pc.i18n = {
    langs: LANGS,
    t: pc.t,
    ready: false,
    txt: txt,
    label: label,
    labelKey: labelKey,
    apply: apply,
    getLang: function () { return current; },
    setLang: setLang,
    locale: locale,
    isReady: function () { return pc.i18n.ready; },
    /* Localized date: complaint timestamps stay ISO internally, only the
       presented text changes. Numbers and ids are never rewritten. */
    formatDate: function (value, options) {
      var date = value instanceof Date ? value : new Date(value);
      if (isNaN(date.getTime())) { return String(value || ""); }
      /* Latin digits on purpose: the application shows ids, counts and scores
         in Latin digits everywhere, so a localized date keeps the same digits
         ("5 ऑक्टो, 2026") instead of mixing numbering systems. */
      var opts = options || { year: "numeric", month: "short", day: "numeric", numberingSystem: "latn" };
      try {
        return date.toLocaleDateString(locale(), opts);
      } catch (e) {
        return date.toLocaleDateString(undefined, opts);
      }
    },
    /* Runs fn once catalogs are available (or immediately when ready). */
    whenReady: function (fn) {
      if (ready) { fn(); } else { pending.push(fn); }
    },
    /* Registers a renderer for composed/interpolated text. It runs as soon as
       the catalogs are available (so first paint is localized rather than
       English-then-fixed) and again on every language change. */
    onLangChange: function (fn) {
      if (typeof fn !== "function") { return; }
      if (watchers.indexOf(fn) < 0) { watchers.push(fn); }
      if (ready) { fn(current); } else { pending.push(function () { fn(current); }); }
    }
  };

  /* Convenience alias used across the code base. */
  pc.t = pc.i18n.t;

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", boot);
  } else {
    boot();
  }
})();
