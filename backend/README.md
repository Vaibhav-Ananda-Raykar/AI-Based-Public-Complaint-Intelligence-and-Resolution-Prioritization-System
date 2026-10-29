# Spring Boot REST Backend

The web application's Java REST API. It uses the existing `../src` complaint domain and AI modules through Maven's build-helper plugin rather than maintaining duplicate business logic.

## Stack

- Java 17+
- Spring Boot 3.5.x, Spring Web, Spring Data JPA, Bean Validation
- MySQL/MariaDB in `citizen_portal`, `staff_portal`, and `app_data`
- Optional OpenAI-compatible AI provider; deterministic mock provider when no key is configured

## Run and test

Start WAMP/MySQL on port `3306` first. From the project root:

```powershell
mvn -f backend/pom.xml test
mvn -f backend/pom.xml spring-boot:run
```

The Windows `start_project.bat` launcher can start the backend and the no-cache frontend server if Maven and Python are available. It does not start or stop a database service; start WAMP first.

Frontend: `http://localhost:50062/landing.html`  
Health endpoint: `http://localhost:8080/api/health`

## Database setup

`database/schema_setup.sql` provisions the three schemas and required tables. **Back up existing databases before running it:** it is intended for fresh setup and may drop/recreate schema objects and data. Keep `spring.jpa.hibernate.ddl-auto=none`; SQL scripts own the schema.

## API summary

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/health` | Process liveness |
| POST | `/api/auth/register` | Create a citizen account |
| POST | `/api/auth/login` | Authenticate citizen or staff |
| POST | `/api/auth/logout` | Revoke the current bearer session |
| GET | `/api/auth/me` | Resolve the current session |
| POST | `/api/auth/password/forgot` | Issue a one-time reset token and email it when delivery is configured |
| POST | `/api/auth/password/reset` | Consume reset token and revoke sessions |
| POST | `/api/complaints` | Persist-first submission: validate → store → queue analysis → **201** with `analysisStatus` (`PENDING_ANALYSIS`) |
| GET | `/api/complaints` | Authenticated role-scoped list/search, **paged** (`limit` ≤ 500, `offset`); response carries `total` |
| GET | `/api/complaints/{id}` | Complaint detail with ownership/department checks |
| PATCH | `/api/complaints/{id}` | Staff workflow updates; admin-only routing/classification/assignment fields |
| GET | `/api/complaints/{id}/similar` | Potentially related complaints, not confirmed duplicates |
| GET/POST | `/api/complaints/{id}/comments` | Citizen comments; ownership is checked |
| GET | `/api/complaints/stats` | Aggregate statistics from stored rows |
| GET | `/api/staff/officers` | Authorized officer directory for assignment |
| GET | `/api/notifications` | Notifications derived from persisted events, scoped to the caller's role |
| POST | `/api/notifications/read` | Persist notification read state for that account+role |
| GET | `/api/admin/departments` | Admin: department directory with real officer/complaint counts |
| POST | `/api/admin/departments` | Admin: create a department |
| PATCH | `/api/admin/departments/{code}` | Admin: edit / activate / deactivate a department |
| GET | `/api/admin/staff` | Admin: filtered staff directory (`role`, `department`, `status`, `search`) |
| POST | `/api/admin/staff` | Admin: create an officer or administrator account |
| PATCH | `/api/admin/staff/{id}` | Admin: edit, reassign, activate/deactivate, or reset the password |
| GET | `/api/admin/analysis/queue` | Admin: durable analysis-queue depth, counters and provider/model in use |

### Admin management (`/api/admin`)

Every endpoint requires an `ADMIN` session (citizen and officer sessions get 401).
Writes go to real rows in `staff_portal.departments` and `staff_portal.staff_users`
and survive a restart.

- **Deactivation, never deletion.** An account or department is set to `INACTIVE`,
  so historical complaints, remarks, resolutions and officer assignments keep
  resolving their references. No endpoint deletes a row.
- **Guards.** A department with active officers cannot be deactivated (reassign
  them first), and the last active administrator cannot be deactivated.
- **Officer accounts** must belong to a known, active department; the department is
  validated against the directory. Administrator accounts carry no department.
- **Deactivating an account or changing its password revokes that account's live
  sessions** immediately (the account row is kept).
- **Passwords** are hashed with PBKDF2-HMAC-SHA256 and are never returned; responses
  carry display fields and real assignment counts only.
- Department codes are immutable routing tokens shared with `complaints.department`
  and `staff_users.department`, which is why they are validated strictly at creation
  and never rewritten afterwards.

## Security and roles

- Passwords use PBKDF2-HMAC-SHA256. Bearer session tokens are random; only token hashes are stored server-side, with expiry.
- Citizen complaint detail and comments are ownership-scoped.
- Officers are scoped to their configured department. They can update status, staff remarks, and resolution information, but cannot change complaint category, priority, department routing, or officer assignment.
- Remark/resolution attribution is taken from the authenticated account, not client-provided display names.
- Admins can manage complaint routing/classification/assignment, and `/api/admin` fully backs department and staff-account administration against real rows.
- Notifications are derived from stored complaint events (no invented rows) and scoped server-side: citizens see their own complaints, officers their department's work plus what is assigned to them, admins the system-wide queue. Read state is stored per account+role in `app_data.notification_reads`.
- Password recovery emails a one-time, 15-minute, single-use reset link when SMTP is configured (`APP_SMTP_HOST`); otherwise it falls back to the local token flow, which is a development convenience and must not be exposed publicly. The forgot-password response is uniform so it cannot be used to discover which emails have accounts.
- CORS is restricted by `APP_CORS_ALLOWED_ORIGINS`; do not broaden it unnecessarily to fix local setup issues.

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `8080` | HTTP port |
| `DB_URL` | `jdbc:mysql://localhost:3306/app_data` | JDBC URL |
| `DB_USERNAME` | `root` | Local DB username |
| `DB_PASSWORD` | empty | Local DB password; configure securely when needed |
| `DB_INIT_FAIL_TIMEOUT` | `1500` | Initial DB connection fail-fast timeout |
| `DB_CONNECTION_TIMEOUT` | `5000` | Hikari connection wait in milliseconds |
| `DB_POOL_MAX` | `10` | Hikari maximum pool size (ceilings keep the app inside the database's connection limit) |
| `DB_POOL_MIN_IDLE` | `2` | Hikari idle floor |
| `DB_LEAK_DETECTION_MS` | `20000` | Log a connection held longer than this |
| `DB_MAX_LIFETIME_MS` | `1800000` | Recycle connections after 30 minutes |
| `DB_IDLE_TIMEOUT_MS` | `600000` | Retire idle connections after 10 minutes |
| `SERVER_MAX_THREADS` | `50` | Tomcat worker ceiling: a burst queues instead of exhausting the host |
| `SERVER_ACCEPT_COUNT` | `100` | Pending-connection backlog |
| `SERVER_MAX_FORM_POST_SIZE` | `1MB` | Tomcat form-post ceiling |
| `SERVER_MAX_HEADER_SIZE` | `16KB` | Request header ceiling |
| `APP_MAX_BODY_BYTES` | `16384` | Request body ceiling; larger bodies are answered **413** before a controller runs |
| `APP_SUBMISSIONS_PER_MINUTE` | `12` | Per-caller `POST /complaints` limit; the excess is answered **429** |
| `APP_ANALYSIS_ENABLED` | `true` | Run the background analysis worker at all |
| `APP_ANALYSIS_CONCURRENCY` | `2` | Simultaneous AI calls (the queue is the database, this is the drain rate) |
| `APP_ANALYSIS_BATCH_SIZE` | `5` | Jobs claimed per poll |
| `APP_ANALYSIS_POLL_INTERVAL_MS` | `1500` | Poll cadence |
| `APP_ANALYSIS_MAX_ATTEMPTS` | `3` | Attempts before a job is `FAILED` and the complaint is `REVIEW_REQUIRED` |
| `APP_ANALYSIS_BASE_BACKOFF_MS` / `APP_ANALYSIS_MAX_BACKOFF_MS` | `2000` / `30000` | Jittered exponential retry backoff |
| `APP_ANALYSIS_LEASE_MS` | `120000` | A claim is requeued once this expires (worker died mid-analysis) |
| `APP_ANALYSIS_CANDIDATE_WINDOW` | `500` | Complaints compared per analysis for recurrence |
| `APP_SIMILARITY_CANDIDATE_WINDOW` | `500` | Complaints compared by `/complaints/{id}/similar` |
| `JPA_DDL_AUTO` | `none` | Keep schema controlled by SQL scripts |
| `JPA_BOOT_JDBC_METADATA_ACCESS` | `true` | Set `false` for DB-free test startup |
| `APP_CORS_ALLOWED_ORIGINS` | `http://localhost:50062,http://127.0.0.1:50062` | Allowed frontend origins |
| `PUBLIC_COMPLAINT_AI_KEY` | unset | Online AI key; never place it in frontend code or source control |
| `AI_BASE_URL` | `https://api.openai.com/v1` | OpenAI-compatible base URL |
| `AI_MODEL` | `gpt-4o-mini` | Model supported by selected provider |
| `AI_TIMEOUT_SECONDS` | `20` | AI request timeout |
| `APP_RESET_BASE_URL` | `http://localhost:50062` | Base URL the emailed reset link points at |
| `APP_RESET_MIN_INTERVAL_SECONDS` | `60` | Minimum seconds between reset requests for the same identity (in-process throttle) |
| `APP_EXPOSE_RESET_TOKEN` | `false` | Return the one-time token in the API response. **Off by default** — set `true` only on a local development box with no SMTP |
| `APP_RESET_OTP_ENABLED` | `false` | Opt-in alternative: recovery by emailed 6-digit code instead of the token link |
| `APP_MAIL_FROM` | `no-reply@localhost` | From address for reset emails |
| `APP_SMTP_HOST` | unset | SMTP host; email delivery is enabled only when this is set |
| `APP_SMTP_PORT` | `587` | SMTP port |
| `APP_SMTP_USERNAME` | unset | SMTP username, if the server requires authentication |
| `APP_SMTP_PASSWORD` | unset | SMTP password; supply from the environment only |
| `APP_SMTP_STARTTLS` | `true` | Require STARTTLS on the SMTP connection |
| `DEMO_SELFHEAL` | `true` | Set `false` to disable demo-account hash verification at startup |

### Password recovery configuration

Email delivery is off until `APP_SMTP_HOST` is set; the boot log states which
mode is active and never logs a token. With a host configured, a reset request
emails a link to `<APP_RESET_BASE_URL>/citizen-reset-password.html?token=…`
valid for 15 minutes and usable once. The token is **not** returned in an API
response in this mode: `APP_EXPOSE_RESET_TOKEN` is `false` by default, and only
an explicit `true` on a local box with no SMTP makes `/auth/password/forgot`
carry it. Only a SHA-256 hash of the token
is stored, exactly one token per account can be outstanding, a successful reset
revokes that account's sessions, and requests are throttled per identity
(`APP_RESET_MIN_INTERVAL_SECONDS`).

No online AI provider is assumed to be free or unlimited. Without a key, the mock provider supports local development/testing and must be clearly identified as mock output.

## Error handling

The global exception handler returns a consistent JSON error envelope. Invalid input returns 400, unauthenticated access returns 401, missing complaints return 404, AI failures return 502, and database/storage failures return 503. A submission that meets a database lock conflict is retried (up to 4 fresh transactions, only for Spring's `ConcurrencyFailureException` family, WARN-logged); if every attempt loses the race it also returns **503** with "Nothing was saved - please submit again in a moment.", never a false success. Unexpected failures are logged server-side with a generic client-facing message.

## Testing

```powershell
mvn -f backend/pom.xml test
```

The suite is DB-free by design (`DB_INIT_FAIL_TIMEOUT=-1` on the context tests,
Mockito for the service and web layers). Two live checks run against a real
backend + database:

```bash
bash tools/e2e_admin_check.sh        # full citizen → admin → officer → citizen lifecycle
bash tools/load_test_pipeline.sh     # concurrency, restart recovery, AI outage, guards, paging
```

`e2e_admin_check.sh` removes the rows it creates (set `MYSQL_CLI=…` so it can; with
the XAMPP CLI this server refuses to authenticate, use `tools/db_query.java`
instead). `load_test_pipeline.sh` always deletes only its own `LOADTEST-<pid>`
rows, prints measured p50/p95/p99 and leaves the rest of the register untouched.
The measured results and the limits behind them are documented in
`docs/13_PERFORMANCE_AND_RELIABILITY.md`.

## Migrations

Apply incremental schema changes before running the app:

```bash
mysql -u root < database/migrations/2026-10-06_add_officer_assignment.sql
mysql -u root < database/migrations/2026-10-12_admin_management.sql
mysql -u root < database/migrations/2026-10-13_async_analysis_pipeline.sql
```

All three are idempotent (they check `information_schema` first) and additive, and
the equivalent DDL is part of `database/schema_setup.sql` for fresh installs. **The
third one is required by the asynchronous pipeline:** without
`app_data.complaint_analysis_jobs` the worker has nowhere to claim work from and
`app_data.complaint_number_seq` must exist for reference numbers. Back up first —
see `database/export/README.md`.

## Known limitations

- Email delivery is opt-in; without `APP_SMTP_HOST` the local token flow is used and is not suitable for public deployment.
- `/api/health` is a liveness endpoint and does not guarantee that all database operations are healthy.
- `/api/complaints` is paged (`limit` default 200, hard maximum 500) and notification feeds are bounded server-side to the 100 most recently updated complaints. Text search uses `LIKE '%text%'`, which does not use an index; a full-text index is the next step if it becomes the measured bottleneck.
- Analysis runs asynchronously: a submission is stored and queued, then classified by the worker. Categories, priority and routing are therefore empty until analysis completes (status `PENDING_ANALYSIS`), and a permanent AI failure flags the complaint `REVIEW_REQUIRED` for a human instead of inventing a classification.
- Analysis throughput is capped by `APP_ANALYSIS_CONCURRENCY` (2 by default) with no request batching, and similarity compares only the most recent candidate window. Both limits are documented with measurements in `docs/13_PERFORMANCE_AND_RELIABILITY.md`.
- The submission rate limiter and the reset throttle are per-instance and in memory; they do not span multiple instances. Queue correctness with several instances sharing one database is by design (atomic claim), but only one instance has been measured.
- AI accuracy has not been benchmarked: pipeline measurements use the deterministic mock provider, and the real-provider test exercised only the failure path.
- Reset throttling is in-process and does not span multiple backend instances.
- The AI provider is the deterministic mock unless `PUBLIC_COMPLAINT_AI_KEY` is set, so AI output must not be presented as live analysis.
- SMTP sending has not been exercised against a real mail server here; only the configuration detection, the unconfigured fallback, the throttle and the delivery wiring are covered by tests.
- This is an academic prototype, not a production-ready public service.
