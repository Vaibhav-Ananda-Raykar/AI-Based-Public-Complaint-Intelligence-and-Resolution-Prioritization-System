# User Manuals — Citizen, Department Officer, Super Admin

Written against the implemented application, not against the original specification. Every
screen and action described here exists in the code at the stated path. Where something is
deliberately read-only or not yet configurable, this manual says so instead of implying a
feature that is absent.

**Where the app lives:** frontend `http://localhost:50062/landing.html`, API
`http://localhost:8080/api`. Demo logins: `database/DEMO_ACCOUNTS.md`
(citizens `Citizen@123`, officers `Officer@123`, admin `Admin@123`). Always open the app over
HTTP — opening the `.html` files from the filesystem (`file://`) breaks every API call.

---

## 1. Citizen manual

### 1.1 Create an account
1. Open `citizen-register.html` (or **Register** on the landing page).
2. Fill in full name, email, mobile (optional) and password, accept the terms, submit.
3. Validation is enforced on the server, so these rules hold even if JavaScript is bypassed:
   - name 1–100 characters;
   - a valid email address (`something@domain.tld`);
   - mobile, if given, is 10 digits starting with 6–9 (spaces and dashes ignored);
   - password at least 8 characters with **an uppercase letter, a lowercase letter and a digit**.
4. On success you are signed in immediately and land on the dashboard.

### 1.2 Sign in and sign out
- Sign in with **either** your email **or** your mobile number, plus your password
  (`citizen-login.html`).
- Wrong credentials return a single generic message ("Invalid credentials.") — the app never
  reveals whether an account exists.
- Your session survives tab switching and refreshes. **Each portal keeps its own session**, so
  signing into the officer or admin portal in another tab does not sign you out here.
- Sign out from the user menu; the server-side session is revoked.

### 1.3 Submit a complaint
1. Open **Submit Complaint** (`citizen-submit-complaint.html`).
2. **Description is the only mandatory field**; location is optional. Very short or extremely
   long descriptions are rejected with a specific message.
3. On submit the backend validates the text, runs the AI analysis, maps the department
   deterministically, calculates the priority with the documented Java rules, and stores the
   complaint. The confirmation you see is based on the stored row, not on a simulated timer.
4. You receive a reference number of the form **`CMP-0001`**. Quote it in any follow-up.
5. If the AI step fails, the complaint is still handled safely and the failure is reported —
   you never get a "success" message for a complaint that was not persisted.

### 1.4 Track your complaints
- **My Complaints** (`citizen-my-complaints.html`) lists only your own complaints, with search,
  status/category/priority filters, sorting and a table/card view.
- **Complaint detail** (`citizen-complaint-detail.html?id=CMP-0001`) shows the status tracker,
  what the AI extracted, the final priority and score, the department handling it, the officer
  assigned (once an admin assigns one), staff remarks and the resolution when recorded.
- **Comments:** you can post comments on your own complaint. You can never read or comment on
  another citizen's complaint — the backend rejects it, not just the UI.

### 1.5 Notifications
- The bell in the header and the **Notifications** page (`citizen-notifications.html`) show
  events on **your own** complaints: submitted, AI analysis completed, status changed, work
  started, resolved/closed, not accepted, and department updates.
- Actions: click an item to open the complaint, **Mark as read / Mark as unread** per item,
  **Mark all read**, and filter to unread only.
- Read state is stored on the server, so it survives reloads, restarts and other tabs. The list
  is bounded to the most recently updated complaints (100) and the badge always counts the full
  feed, so the numbers never disagree with the list.

### 1.6 Forgot your password
1. Open `citizen-forgot-password.html`, enter your email or mobile, submit.
2. **If the site has email delivery configured** (`APP_SMTP_HOST`), a reset link valid for
   **15 minutes** is emailed. It can be used **once**.
3. **If email delivery is not configured** (the local development default), the app hands you a
   one-time token instead. This mode must never be exposed publicly — see §4.4.
4. The response is deliberately identical for unknown, throttled and real requests, so this
   screen cannot be used to check whether an address is registered. Requests are throttled per
   identity.
5. A successful reset revokes existing sessions for that account, so sign in again everywhere.

---

## 2. Department Officer manual

Sign in at `officer-login.html` with your work email (or mobile) and password. You are placed in
your configured department; that scope is enforced server-side.

### 2.1 Dashboard (`officer-dashboard.html`)
- Live statistics and lists computed from stored complaints in **your department**.
- A short list of critical/high items and anything needing review, each linking to the complaint.
- A **bounded preview** of your notifications (newest five) with a **View all** link to the full
  page; the bell badge shows the total unread count.

### 2.2 Complaint queue (`officer-queue.html`)
- Every complaint routed to your department, with search, status/priority/date filters and
  sorting. The table switches to cards on narrow screens.
- **Review Required** in the sidebar opens the same queue pre-filtered to items awaiting a
  review decision.
- Opening a complaint you do not own is refused with 401 — cross-department access is not merely
  hidden in the UI.

### 2.3 Working a complaint (`officer-complaint-detail.html?id=…`)
You can:
- change the **status** (for example Assigned → In Progress → Resolved),
- add **staff remarks**,
- record the **resolution** text.

You **cannot** change the category, priority, department routing or officer assignment — those
are administrator-only and the backend rejects the attempt (401) rather than silently ignoring
it. Remark and resolution attribution is taken from your authenticated account, so it always
shows the real author and cannot be spoofed by the browser.

### 2.4 Notifications (`officer-notifications.html`)
Your feed covers new work routed to your department, complaints assigned to you personally,
review-required items, status changes, resolutions and colleague remarks on your department's
complaints. Read/unread actions and the unread filter work as described in §1.5, and the state
is per account **and** role, so it is never mixed with another user's.

### 2.5 Profile (`officer-profile.html`)
Read-only by design. It shows the identity from your session (name, work email, mobile),
your department label and role, and your live workload (in your department / resolved or closed
/ still open). **Name, email and mobile are maintained by an administrator** under Admin →
Department Users; employee IDs are not stored by this system. Notification delivery is the same
role-scoped feed for every officer, so there are no per-user delivery switches to set.

---

## 3. Super Admin manual

Sign in at `admin-login.html` with the administrator account provisioned in the database.

### 3.1 Dashboard and complaint oversight
- **Dashboard** (`admin-dashboard.html`): system-wide statistics from stored rows, plus the
  department breakdown, the review queue and a bounded notification preview.
- **All complaints** (`admin-complaints.html`): every complaint with filters (department,
  status, priority, category, free-text search).
- **Complaint detail** (`admin-complaint-detail.html?id=…`): all data for one complaint —
  description, AI extraction, deterministic score, remarks, resolution, assignment history and
  the filing citizen's name.
- **Analytics** (`admin-analytics.html`): charts and aggregates over live rows.

### 3.2 Routing and assigning a complaint
On the complaint detail screen you can set the **department**, pick an **officer** from the
active roster (the picker lists real ACTIVE staff rows for that department), change the
**category** and **priority**, move the **status**, and add remarks or a resolution. Assigning
moves the complaint to the officer's queue and generates the notifications for both the officer
and the citizen.

### 3.3 Departments (`admin-departments.html`)
- The directory lists every department with **real** officer, open-complaint and
  total-complaint counts, so you can see the consequences of a change before making it.
- **Create:** the code is an uppercase routing token (for example `WATER_DEPARTMENT`). It is
  validated strictly and must be unique — it is shared with stored complaints and staff rows, so
  it can never be renamed afterwards. Duplicate or malformed codes are rejected.
- **Edit:** display name, description and status.
- **Deactivate:** the department is retained (never deleted) so every complaint, remark,
  resolution and officer assignment keeps its reference. Deactivation is **refused while the
  department still has active officers** — reassign or deactivate them first.
- Deactivated departments still appear with their history but cannot receive new routing.

### 3.4 Department Users (`admin-users.html`)
- The directory supports filtering by role, department and status plus free-text search, and
  shows real assigned-workload counts per account.
- **Create** an officer or administrator. Officers require an **active** department; a weak
  password, a duplicate email or a missing department is rejected with a specific message. The
  initial password is hashed with PBKDF2-HMAC-SHA256 and is never returned by the API.
- **Edit** name, mobile, department, designation and status.
- **Reset password:** supply a new password; the stored hash is replaced and **that account's
  live sessions are revoked immediately**.
- **Deactivate** instead of deleting: the account row stays so historical references remain
  valid, the account can no longer sign in, and its sessions are revoked. The **last active
  administrator cannot be deactivated**, which prevents locking everyone out of the portal.
- No response ever contains a password hash, token or other credential material.

### 3.5 Notifications (`admin-notifications.html`)
The system-wide queue: new submissions awaiting routing, review-required items, assignments and
resolutions. Read/unread behaviour matches §1.5.

---

## 4. Installation, configuration and troubleshooting

### 4.1 Requirements
Java 17+, Maven, MySQL/MariaDB on port 3306, Python 3 (for the static server and the locale
tools), and Node only if you want to run the JavaScript syntax gate.

### 4.2 First-time setup
```bash
# 1. Start MySQL/MariaDB (WAMP/XAMPP). For a FRESH database only:
mysql -u root < database/schema_setup.sql        # back up first: this rebuilds the schemas

# 2. Existing database: apply migrations in order (both are idempotent)
mysql -u root < database/migrations/2026-10-06_add_officer_assignment.sql
mysql -u root < database/migrations/2026-10-12_admin_management.sql

# 3. Backend
mvn -f backend/pom.xml spring-boot:run           # http://localhost:8080/api/health

# 4. Frontend
python tools/noserve.py                          # http://localhost:50062/landing.html
```
`start_project.bat` starts steps 3 and 4 on Windows. It does **not** start the database.

### 4.3 Configuration
Set only what you need; all variables have local-development defaults.
| Purpose | Variables |
|---|---|
| Database | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `DB_CONNECTION_TIMEOUT`, `DB_INIT_FAIL_TIMEOUT` |
| Schema | `JPA_DDL_AUTO` (keep `none` — SQL scripts own the schema) |
| Server | `SERVER_PORT` |
| Frontend origin | `APP_CORS_ALLOWED_ORIGINS` |
| AI (optional) | `PUBLIC_COMPLAINT_AI_KEY`, `AI_BASE_URL`, `AI_MODEL`, `AI_TIMEOUT_SECONDS` |
| Password-reset email | `APP_SMTP_HOST`, `APP_SMTP_PORT`, `APP_SMTP_USERNAME`, `APP_SMTP_PASSWORD`, `APP_SMTP_STARTTLS`, `APP_MAIL_FROM`, `APP_RESET_BASE_URL` |
| Reset-flow safety | `APP_EXPOSE_RESET_TOKEN` (leave `false`), `APP_RESET_MIN_INTERVAL_SECONDS` |

Never commit credentials; supply them through the environment.

### 4.4 Password-reset modes (read this before deploying)
- **With `APP_SMTP_HOST` (the supported deployment):** the reset link is emailed and the API
  response carries no credential — `APP_EXPOSE_RESET_TOKEN` is already `false`, so
  `/auth/password/forgot` answers the same generic sentence for every address.
- **No `APP_SMTP_HOST`:** nothing is emailed, so a real user cannot complete recovery. The
  response still carries no token: returning one requires deliberately setting
  `APP_EXPOSE_RESET_TOKEN=true`, which is a development aid for a local machine only and must
  never be enabled on a shared or public deployment.
- An alternative flow that emails a short 6-digit code exists but is **off** unless
  `APP_RESET_OTP_ENABLED=true`; the shipped mechanism is the one-time token link.
- The startup log states which mode is active and never prints a token or a code.

### 4.5 Common problems
| Symptom | Cause and fix |
|---|---|
| Pages load but no data appears | The backend is not running, or you opened the pages via `file://`. Start the API and serve the frontend over HTTP. |
| Redirected to a login page immediately | Your session expired or was revoked (for example an admin reset that account's password). Sign in again. |
| `401` on a staff or admin screen | Wrong portal or wrong role. Use the login page for that portal; officer/admin endpoints require an active account with the right role. |
| `403`/blocked request in the console | The browser origin is not in `APP_CORS_ALLOWED_ORIGINS`. Add the exact origin rather than widening it with `*`. |
| `503` from the API | Two cases, both explained in the message. *"The complaint database is currently unavailable…"* means MySQL is unreachable — check that it is running and that `DB_URL` is correct. *"The service is handling several submissions at once. Nothing was saved…"* means your report was **not** stored because another submission held the same lock; simply submit it again — nothing was saved twice and nothing was lost. |
| `502` on submit | The configured AI provider failed. The complaint handling path reports this rather than pretending to succeed; without an API key the deterministic mock provider is used. |
| Reset flow returns no token | Email delivery is configured, so the token was emailed instead (this is correct). |
| Port already in use | Another backend or static server is running; stop it or change `SERVER_PORT`. |
| `mvn` not found | Install Maven or use an IDE's bundled Maven; the backend needs Maven 3.8+. |

### 4.6 Health and self-checks
```bash
curl http://localhost:8080/api/health                 # liveness only
mvn -f backend/pom.xml test                           # full backend suite
bash tools/e2e_admin_check.sh                         # live end-to-end (backend running)
python tools/i18n_build.py --check                    # localization parity
```
`/api/health` proves the process is up, not that every database operation is healthy.

### 4.7 Backup and restore
Use `mysqldump` on the three schemas and rehearse a restore into a **scratch** database before
you ever need it in anger — `docs/10_TESTING_AND_RELEASE_REPORT.md` §8 has the exact commands,
and `database/export/README.md` covers the phpMyAdmin route and the seed files.
