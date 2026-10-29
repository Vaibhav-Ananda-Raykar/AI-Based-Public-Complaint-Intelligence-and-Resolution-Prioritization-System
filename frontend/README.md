# Frontend — UI Design System (v1.0)

Web frontend for the **AI-Based Public Complaint Intelligence and Resolution
Prioritization System**. Static HTML + CSS + vanilla JavaScript on top of
Bootstrap 5.3.3 (vendored locally — works fully offline, no CDN, no build step).

**Status (updated 2026-10-12): fully wired to the live backend.** 28 HTML pages
served over HTTP by `tools/noserve.py` (`:50062`), talking to the Spring Boot REST
API (`:8080`) with real authentication (Bearer session token), MySQL persistence,
complaint ownership and the AI/priority pipeline. Citizen pages, the officer
queue/dashboard/detail, the admin complaint table and every staff dashboard panel
read live rows. `js/sample-data.js` is **not loaded by any portal page** (only the
public landing page uses its clearly labelled illustrative showcase rows); it is
never used for authentication or complaint submission.

**Languages:** English, **हिन्दी** and **मराठी**. Catalogs in `locales/`, loader and
DOM pass in `js/i18n.js`; `python tools/i18n_build.py --check` enforces parity
(1413 keys, 0 untranslated). See `../docs/09_MULTILINGUAL.md`.

The label rules every page follows (2026-10-19):

* `pc.i18n.labelKey(value)` resolves a **raw or display enum value** — `WATER`,
  `water`, `Not analyzed`, `ROAD_DEPARTMENT` — against every enum section and the
  English reverse index. It returns `null` before the catalogs load, so a page
  that renders early keeps its English fallback and re-renders on
  `pc.i18n.onLangChange`.
* `pc.labelize(value)` / `pc.labelFromEnum(value)` (design-system) go through
  `labelKey` and fall back to the readable pretty-print, so an internal token is
  never shown untranslated.
* `pc.deptLabel(value)` for a department token **or** its display name;
  `pc.localizeAttribution("K. Sharma · ROAD_DEPARTMENT")` localizes only the
  department part (the person's name is data and is never rewritten).
* `pc.displayDate(value)` formats a stored ISO timestamp (`2026-10-05T19:23:50`)
  for display; already-formatted text is returned unchanged.
* A sentence that carries **data** (a count, an id, a department) must be a
  `pc.t(key, params, englishFallback)` template — the exact-text DOM pass can
  never re-match `"3 complaints"`. Backend-composed notification titles and
  bodies are a closed vocabulary: adding one to `NotificationService` means
  adding its English value to `_en_semantic.json` and its `hi`/`mr` values, or it
  stays English on a translated page.

## Structure

```
frontend/
├── index.html                  Design-system showcase (every component, role preview)
├── landing.html                Public landing page (hero, how-it-works, categories, features)
├── citizen-login.html          Citizen login (demo validation + invalid-credentials state)
├── citizen-register.html       Citizen registration (full client-side validation)
├── citizen-forgot-password.html Forgot-password UI (request reset code, demo states)
├── citizen-reset-password.html  Password-reset UI (code + new password, demo states)
├── citizen-dashboard.html       Citizen dashboard (summary cards, recent complaints, recent-notifications preview)
├── citizen-submit-complaint.html Submit Complaint UI (validation, image preview, AI result + review states)
├── citizen-my-complaints.html   My Complaints list (search, filters, sort, pagination, table/card views)
├── citizen-complaint-detail.html Details & Tracking UI (7-stage tracker, AI confidence, remarks, resolution, notification history; 4 state variants)
├── citizen-notifications.html   Citizen notifications (dropdown + page: read/unread, mark as read, mark all, clear all, unread filter)
├── officer-login.html           Department Officer login (demo: r.menon@waterdept.example.com / Officer@123)
├── officer-dashboard.html       Officer dashboard (8 stats, Review Required section, critical queue)
├── officer-queue.html           Officer complaint queue (10 columns, search/filters/date/sort/pagination)
├── officer-complaint-detail.html Officer complaint actions (review, priority/category, remarks, status, resolve)
├── officer-profile.html         Officer profile (account, department assignment, preferences)
├── officer-notifications.html   Officer notifications (assigned, critical, review required, admin update)
├── admin-login.html             Super Admin login (demo: s.verma@portal.example.com / Admin@123)
├── admin-dashboard.html         Admin dashboard (system stats + department statistics table)
├── admin-complaints.html        All complaints (all-departments vs single-department scope + filters)
├── admin-review.html            Review Required queue (correct category/priority per item)
├── admin-complaint-detail.html  Admin complaint actions (category/priority/department/status overrides)
├── admin-departments.html       Departments (volume cards, officers, load indicator)
├── admin-users.html             Department Users (invite, activate/suspend, filters)
├── admin-analytics.html         Analytics (CSS-only bar charts: department, priority, status, AI confidence)
├── admin-notifications.html     Admin notifications (review queue, low-confidence AI, department backlog)
├── css/
│   └── design-system.css       Tokens, role themes, all component styles
├── js/
│   ├── design-system.js        window.pc helpers (badges, toasts, pagination, roles,
│   │                           notification dropdown/page renderers)
│   ├── auth-validation.js      Shared auth-page validators, error display, loading state
│   └── sample-data.js          Static demo data — replace with API calls later
├── vendor/
│   └── bootstrap/              Bootstrap 5.3.3 CSS + bundle JS (local copy)
└── README.md
```

## Page contract (how every portal page must be built)

```html
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <link rel="stylesheet" href="vendor/bootstrap/css/bootstrap.min.css">
  <link rel="stylesheet" href="css/design-system.css">
</head>
<body class="pc-app" data-role="citizen">   <!-- citizen | officer | admin -->
  <!-- pc-navbar, pc-sidebar, pc-app-main per index.html -->
  <script src="vendor/bootstrap/js/bootstrap.bundle.min.js"></script>
  <script src="js/design-system.js"></script>
</body>
</html>
```

Rules:

1. Never hardcode colors/spacing — use `var(--pc-*)` tokens from `design-system.css`.
2. Never hand-roll a badge — call `pc.badge("in_progress")` /
   `pc.badge("high", { priority: true })`.
3. Never invent new blues/greens for feedback — use the four `pc-alert-*` /
   `pc-toast-*` variants.
4. All tables live in `.pc-table-wrap`; all lists get `.pc-empty` /
   `.pc-loading` states; long lists get `pc.renderPagination`.
5. The Java backend (`src/`) and `docs/` are untouched by the frontend.

## Role theming

`body[data-role]` switches the primary color ( Citizen = civic green,
Officer = steel blue, Admin = deep purple). `pc.setRole("officer")` updates the
theme, navbar chip and any `[data-pc-role-set]` toggle; the choice persists in
`localStorage`. Verified on the showcase page via the "Preview role" menu —
every component re-themes consistently.

## Component inventory

| Component | Markup / API |
|---|---|
| Navbar | `.pc-navbar` (brand, role chip, notifications, user menu) — persistent: fixed at the top of the viewport (design-system.css sets `position: fixed; z-index: 1030`); body reserves its height so page content is not hidden underneath it; the fixed sidebar and phone dropdowns are offset from it |
| Sidebar | `.pc-sidebar` + `.pc-sidebar-link.active`; mobile drawer via `pc.initSidebar()` |
| Buttons | `.pc-btn` — `pc-btn-primary/-secondary/-outline/-outline-light/-danger/-ghost`, `pc-btn-sm/-lg` |
| Cards | `.pc-card` + `pc-card-header/-body/-footer`; KPI: `.pc-stat-card` (a **flex column** of `.pc-stat-label` → `.pc-stat-value` → `.pc-stat-hint`; do **not** add Bootstrap's `d-block` to it — `.d-block` is `display:block !important` and beats the flex layout, which once made the three spans run together as “Total Complaints41all departments →”) |
| Forms | `.pc-form` + Bootstrap controls, `.required`, `.pc-form-hint`, `.pc-field-invalid` |
| Search bar | `.pc-search` |
| Filters | `.pc-filterbar` |
| Tables | `.pc-table-wrap > table.pc-table` (`.pc-id` monospace cells) |
| Status badges | `pc.badge(status)` — 9 statuses |
| Priority badges | `pc.badge(p, {priority:true})` — critical/high/medium/low |
| Alerts | `.pc-alert.pc-alert-{success,info,warning,danger}` |
| Notifications | Toasts: `pc.toast(msg, {type, title})`; dropdown + page from one array: `pc.renderNotificationDropdown(el, {source, onChange})`, `pc.renderNotificationPage(el, {source, showUnreadOnly, onChange})`, `pc.syncNotificationBadges(source)` (rows/badges styled by `.pc-notif-*`, menu width by `.pc-notif-menu`) |
| Modals | Bootstrap modal + `.pc-modal` skin (confirm + detail patterns) |
| Timeline | `ol.pc-timeline > li.done/.current/.pending/.rejected` |
| Pagination | `pc.renderPagination(el, {page, pageSize, total, onChange})` |
| Empty state | `.pc-empty` |
| Loading state | `.pc-loading` + `.pc-spinner`; skeleton: `.pc-skeleton-row` |
| Auth pages | `citizen-*.html` + `js/auth-validation.js` (`data-pc-validate` rules: required, email, mobile, password, confirm, terms) |
| Officer portal | `officer-*.html` — department-scoped views (`department === "Water Department"` slice; the backend authorizes every request) |
| Admin portal | `admin-*.html` — system-wide views over live complaint rows; charts are plain CSS bars (no chart library) |

## Accessibility

Skip link, visible `:focus-visible` rings, labelled inputs and icon buttons,
`role="status"` on alerts/toasts/loading, `aria-current` pagination,
`prefers-reduced-motion` support, WCAG-AA contrast on all token pairs.

## Statuses & priorities

Statuses: Submitted, AI Analyzed, Assigned, Under Review, In Progress,
Resolved, Closed, Rejected, Review Required.
Priorities: Critical, High, Medium, Low (solid fills, fixed colors in `:root`).

## Notifications (implemented)

Notification UI has exactly two owners, so the bell, the badge and every list
always agree:

| Owner | Responsibility |
|---|---|
| `js/auth-guard.js` | Top-bar bell dropdown + unread badges for all three portals. Re-renders on tab focus; no polling. |
| `js/notifications-page.js` | The list (`#page-notification-list`), unread filter, summary and "Mark all read". Drives the dashboard panel of **all three portals** and the dedicated `<role>-notifications.html` page — one implementation, no per-page copy. |

Both read `GET /api/notifications` (derived from stored complaint events and
scoped server-side: citizen = own complaints, officer = own department plus
personally assigned work, admin = system-wide queue) and persist read state with
`POST /api/notifications/read`. Read state is stored per account+role in
`app_data.notification_reads`, so it survives reloads, restarts and other tabs.
A panel that only needs a preview adds `data-notification-limit="5"` to its list
element; unread badges always count the complete feed. All three dashboards use
that preview form (citizen-dashboard, officer-dashboard, admin-dashboard); the
dedicated notifications pages omit the attribute and render the whole feed, which
is why the long list is never duplicated on a dashboard.

`citizen-notifications.html` used to carry its own copy of this renderer and
`citizen-dashboard.html` rendered the unbounded feed inline; both now load this
module (2026-10-16), so the citizen portal behaves exactly like the staff portals.

## Next steps

1. Real-time delivery (push/WebSocket) if instant alerts are ever required — today
   the feeds refresh on load and on tab focus, which suits a local deployment.
2. Pagination for `/api/complaints` and the admin complaint table.
3. Email digests from the notification feed (materialise the derived items first).
