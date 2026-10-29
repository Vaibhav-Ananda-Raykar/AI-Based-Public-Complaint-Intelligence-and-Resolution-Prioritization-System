# API and Configuration Reference

Contracts below are taken from the controllers and DTO records in
`backend/src/main/java/com/publiccomplaint/` (`AuthController`, `ComplaintController`,
`StaffDirectoryController`, `admin/AdminController`, `notification/NotificationController`,
`dto/ComplaintDtos`, `dto/AdminDtos`). Base URL for local development:
`http://localhost:8080/api`.

## 1. Authentication

A session is a random bearer token; the server stores only its SHA-256 hash with an expiry.
Send it on every protected call:

```
Authorization: Bearer <token>
```

| Method | Path | Auth | Body | Success |
|---|---|---|---|---|
| POST | `/auth/register` | none | `{fullName, email, mobile?, password}` | **201** `AuthResponse` (signed in immediately) |
| POST | `/auth/login` | none | `{identity, password}` — `identity` is email **or** mobile | **200** `AuthResponse` |
| POST | `/auth/logout` | bearer | — | **204**, session revoked |
| GET | `/auth/me` | bearer | — | **200** `AuthResponse` with `token: null` |
| POST | `/auth/password/forgot` | none | `{identity}` | **200** `{success, message, resetToken}` |
| POST | `/auth/password/reset` | none | `{token, newPassword}` | **204**, sessions revoked |

`AuthResponse` = `{success, message, token, user}` where
`user` = `{id, fullName, email, mobile, role, department}` and `role` ∈ `CITIZEN | OFFICER | ADMIN`.

Registration validation (server-side, independent of the browser): name 1–100 characters; valid
email; mobile 10 digits starting 6–9 (spaces/dashes ignored); password ≥ 8 characters containing
an uppercase letter, a lowercase letter and a digit.

`resetToken` is non-null **only** while `APP_EXPOSE_RESET_TOKEN=true` and no notifier is
configured. That flag is **off by default** (`false`), so a normal response never carries a
credential in any mode; the `true` setting is an explicit local-development opt-in for a box
without SMTP. The response is otherwise uniform, so
`/auth/password/forgot` cannot be used to discover which identities have accounts. Reset tokens
are single-use, expire after 15 minutes, and only their SHA-256 hash is stored.

## 2. Complaints

| Method | Path | Auth | Notes |
|---|---|---|---|
| POST | `/complaints` | bearer | `{description, location?}` → **201**. Persist-first: validation → store → queue analysis, in one transaction. The response contains the stored complaint and `analysisStatus: "PENDING_ANALYSIS"`; the AI provider is called by the background worker, never by this request. |
| GET | `/complaints` | bearer | Query: `search`, `status`, `category`, `department`, `priority`, `limit`, `offset`. Scope: citizens see only their own; officers only their department; admins everything. **Paged**: `limit` defaults to 200 and is clamped to 500, `offset` is snapped down to a page boundary, and the response carries `total` (matching rows in the database). |
| GET | `/complaints/{id}` | bearer | **401** for another citizen's complaint or a complaint outside an officer's department. |
| PATCH | `/complaints/{id}` | bearer (staff only; citizens **401**) | Partial update, see below. |
| GET | `/complaints/{id}/similar` | bearer | Same scope checks as detail. |
| GET | `/complaints/{id}/comments` | bearer | Citizens only their own complaint. |
| POST | `/complaints/{id}/comments` | bearer (citizens) | `{body}` → **201** |
| GET | `/complaints/stats` | **none** | Aggregates computed from stored rows. |

### `PATCH /complaints/{id}` body

```jsonc
{
  "status": "IN_PROGRESS",          // status transition
  "category": "WATER",              // ADMIN only
  "priority": "HIGH",               // ADMIN only
  "department": "WATER_DEPARTMENT", // ADMIN only (routing)
  "remark": "text",                 // staff remark
  "remarkBy": "ignored",            // attribution comes from the account
  "resolution": "text",             // resolution note
  "resolutionBy": "ignored",
  "assignedOfficerId": 3            // ADMIN only; 0 clears the assignment
}
```

Assigning moves the complaint to `ASSIGNED` unless a `status` is sent in the same request
(verified: clearing with `0` then re-assigning produced `ASSIGNED` for the same officer).
Officers may send only `status`, `remark` and `resolution`; an attempt to change
classification, priority, routing or assignment is refused with **401**. Remark/resolution
attribution is always the authenticated account (`remarkBy`/`resolutionBy` are ignored), so a
client cannot attribute work to someone else.

### `ComplaintDto` (inside `complaints[]`)

`id, description, location, status, createdAt, updatedAt, analyzedAt, category, problemType,
analysisLocation, severity, urgency, safetyRisk, affectedPeople, department, summary,
suggestedAction, priorityScore, priorityLevel, relatedCount, remarks[], resolution,
assignedOfficerId, assignedOfficerName, assignedAt, citizenName, issueGroupId, issueStatus,
reportCount, reporterCount, issueLinkState, issueLinkScore, safetyOverride, reviewReason`

- `remarks[]` = `{id, by, text, date}`; `resolution` = `{text, by, date}` or `null`.
- `priorityScore`/`priorityLevel` are the **deterministic Java** result, never an AI-invented
  number.
- `citizenName` is resolved from `citizen_portal.citizen_users` per read (one lookup per page, not per row).
- `status` values include the asynchronous pipeline states: `PENDING_ANALYSIS` (stored, waiting for the worker — no category/priority yet) and `REVIEW_REQUIRED` (analysis failed permanently or the text reports uncertain structural damage; an administrator classifies it). Because a submission is answered before analysis, `category`, `priorityScore` and `department` are `null` until the status changes.
- `safetyOverride` is `null` for an ordinary AI classification, or `STRUCTURAL_COLLAPSE` /
  `ELECTRICAL_HAZARD` when the deterministic safety triage confirmed an imminent hazard and
  floored the priority at `CRITICAL` (score ≥ 90). It is **not** AI output; see
  `docs/14_SAFETY_TRIAGE.md`.
- `reviewReason` explains why a report is in the review workflow (AI timeout, malformed or
  contradictory response, or uncertain structural damage). It is displayed separately from the
  complaint heading (`description`) and from `status`; it is never used as a title or summary.

### Other shapes

- `StatsResponse` = `{success, message, total, analyzed, open, byStatus[], byCategory[], byPriority[]}`
  with each aggregate row `{name, count}`.
- `SimilarResponse` = `{success, message, complaints: [{id, description, location, category,
  status, createdAt, textScore, combinedScore}]}`. Similarity is a signal, never a confirmed
  duplicate.
- `CommentsResponse` = `{success, message, comments: [{id, complaintId, userId, authorName,
  body, createdAt}]}`.

## 2b. Analysis queue (admin)

| Method | Path | Auth | Notes |
|---|---|---|---|
| GET | `/admin/analysis/queue` | ADMIN | Durable queue state read from `app_data.complaint_analysis_jobs`: `{success, message, queue:{pending, processing, completed, failed, processedByThisProcess, failedByThisProcess, workerEnabled, provider, model}}`. Citizen and officer sessions get **401**. |

`pending` is the real backlog (it survives a restart, because the queue is a table).
The endpoint is the operational counterpart of `docs/13_PERFORMANCE_AND_RELIABILITY.md`.

## 2c. Abuse guards (all endpoints)

| Condition | Response |
|---|---|
| Request body larger than `APP_MAX_BODY_BYTES` (default 16384) | **413** with the shared error shape, before any controller runs |
| More than `APP_SUBMISSIONS_PER_MINUTE` (default 12) `POST /complaints` from one caller within a minute | **429** with the shared error shape |

Both are per-instance and in memory, and they are abuse guards, not quotas.

`POST /complaints` also survives a database lock conflict. Storing a report writes the shared-issue
claim for its text as well, so two simultaneous submissions of the same report can deadlock in
InnoDB; the submission transaction is re-run up to **4** times (only for Spring's
`ConcurrencyFailureException` family — InnoDB deadlock 1213, lock wait timeout 1205 — 20 ms ×
attempt pause, each retry logged at WARN) and if every attempt loses the race the caller gets
**503** with `"Nothing was saved - please submit again in a moment."` rather than a 500. Because
every attempt is a complete transaction, a retry can neither duplicate nor lose the report, and no
other error is ever retried. See `docs/13_PERFORMANCE_AND_RELIABILITY.md` §5.4.

## 3. Staff directory

| Method | Path | Auth | Scope |
|---|---|---|---|
| GET | `/staff/officers?department=CODE` | bearer | Admin: any or all departments. Officer: own department only (anything else returns an empty list). Citizen: **401**. |

Returns `{success, message, officers: [{id, fullName, email, department, designation}]}` — only
ACTIVE officer rows, which is what the admin assignment picker uses.

## 4. Notifications

| Method | Path | Auth | Notes |
|---|---|---|---|
| GET | `/notifications` | bearer | Derived from stored complaint events, scoped by role: citizen = own complaints; officer = own department plus personally assigned work; admin = system-wide queue. |
| POST | `/notifications/read` | bearer | `{ids, read}` — `ids` is one id, a comma-separated list, or `"__ALL__"`; `read:false` clears the receipt. Returns the refreshed list. |

Returns `{success, message, notifications: [{id, type, title, body, time, unread, link}]}`.
Read state is stored per **account + role** in `app_data.notification_reads`, so it survives
restarts and one account can never read or alter another account's receipts. Feeds are bounded
to the 100 most recently updated complaints; nothing is invented, and the endpoint never
creates notification rows of its own.

## 5. Admin management (`/api/admin`) — ADMIN only

Every route requires an active `ADMIN` session; citizens, officers and anonymous callers receive
**401**. Responses never contain password hashes, tokens or credential material.

| Method | Path | Body | Success |
|---|---|---|---|
| GET | `/admin/departments` | — | **200** `{success, message, departments[]}` |
| POST | `/admin/departments` | `{code, displayName, description?}` | **201** `{success, message, department}` |
| PATCH | `/admin/departments/{code}` | `{displayName?, description?, status?}` | **200** |
| GET | `/admin/staff` | Query: `role`, `department`, `status`, `search` | **200** `{success, message, staff[]}` |
| POST | `/admin/staff` | `{fullName, email, mobile?, password, role, department?, designation?}` | **201** `{success, message, staff}` |
| PATCH | `/admin/staff/{id}` | `{fullName?, email?, mobile?, department?, designation?, status?, password?}` | **200** |

- `DepartmentDto` = `{code, displayName, description, status, officerCount,
  openComplaintCount, totalComplaintCount}` — the counts are real, computed from stored rows.
- `StaffDto` = `{id, fullName, email, mobile, role, department, departmentLabel, designation,
  status, createdAt, updatedAt, openAssignedCount, totalAssignedCount}`.
- **Create:** the department code is an uppercase routing token, validated strictly and unique;
  a duplicate or malformed code is rejected (**400**). A weak password, a duplicate email or an
  OFFICER without a department is rejected (**400**).
- **Update:** every field is optional — blank/null means *leave unchanged*, so a single field can
  be patched. Supplying `password` replaces the hash **and revokes that account's sessions**.
- **Deactivation replaces deletion** everywhere: department and account rows are retained so
  complaints, remarks, resolutions and officer assignments keep their references.
- Guards: a department with active officers cannot be deactivated, and the **last active
  administrator cannot be deactivated** (both **400**).

## 6. Errors

Failures use one envelope:

```json
{ "success": false, "message": "Human-readable reason.", "status": 400, "error": "Bad Request" }
```

Validation failures add per-field detail in `fields`.

| Status | Meaning |
|---|---|
| 400 | Invalid input, failed validation, duplicate record, or a refused administrative change (deactivation guards, weak password) |
| 401 | Missing/invalid/expired session, or an authorization refusal (wrong role, another citizen's complaint, another department's complaint) |
| 404 | Unknown complaint, department or staff id; unknown API path |
| 500 | Unexpected server error (generic client message; details are logged server-side only) |
| 502 | The configured AI provider failed |
| 503 | Database/storage unavailable, **or** a submission that lost the lock-conflict retry (the message says nothing was saved and invites a retry) |

Note that this project intentionally returns **401** for authorization failures (wrong role or
wrong ownership) as well as for a missing session; the automated end-to-end scripts assert that
behaviour.

## 7. Configuration reference

| Variable | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `8080` | HTTP port |
| `DB_URL` | `jdbc:mysql://localhost:3306/app_data` | JDBC URL (all three schemas must share one server) |
| `DB_USERNAME` / `DB_PASSWORD` | `root` / empty | Local credentials |
| `DB_INIT_FAIL_TIMEOUT` | `1500` | Startup connection fail-fast |
| `DB_CONNECTION_TIMEOUT` | `5000` | Hikari wait, ms |
| `DB_POOL_MAX` / `DB_POOL_MIN_IDLE` | `10` / `2` | Hikari pool bounds |
| `DB_MAX_LIFETIME_MS` / `DB_IDLE_TIMEOUT_MS` / `DB_LEAK_DETECTION_MS` | `1800000` / `600000` / `20000` | Connection recycling and leak logging |
| `SERVER_MAX_THREADS` / `SERVER_ACCEPT_COUNT` | `50` / `100` | Tomcat worker and backlog bounds |
| `SERVER_MAX_FORM_POST_SIZE` / `SERVER_MAX_HEADER_SIZE` | `1MB` / `16KB` | Tomcat request ceilings |
| `APP_MAX_BODY_BYTES` | `16384` | Body ceiling; larger requests get **413** |
| `APP_SUBMISSIONS_PER_MINUTE` | `12` | Per-caller submission limit; the excess gets **429** |
| `APP_ANALYSIS_ENABLED` | `true` | Run the analysis worker |
| `APP_ANALYSIS_CONCURRENCY` | `2` | Simultaneous AI calls |
| `APP_ANALYSIS_BATCH_SIZE` / `APP_ANALYSIS_POLL_INTERVAL_MS` | `5` / `1500` | Jobs claimed per poll, poll cadence |
| `APP_ANALYSIS_MAX_ATTEMPTS` | `3` | Attempts before a job is `FAILED` (complaint becomes `REVIEW_REQUIRED`) |
| `APP_ANALYSIS_BASE_BACKOFF_MS` / `APP_ANALYSIS_MAX_BACKOFF_MS` | `2000` / `30000` | Jittered exponential backoff |
| `APP_ANALYSIS_LEASE_MS` | `120000` | Claim expiry before the job is requeued |
| `APP_ANALYSIS_CANDIDATE_WINDOW` / `APP_SIMILARITY_CANDIDATE_WINDOW` | `500` | Similarity candidate windows |
| `JPA_DDL_AUTO` | `none` | Keep schema owned by SQL scripts |
| `JPA_BOOT_JDBC_METADATA_ACCESS` | `true` | Set `false` for DB-free test startup |
| `APP_CORS_ALLOWED_ORIGINS` | `http://localhost:50062,http://127.0.0.1:50062` | Allowed browser origins — never widen this to `*` |
| `PUBLIC_COMPLAINT_AI_KEY` | unset | Online AI key; server-side only. Unset ⇒ deterministic mock provider |
| `AI_BASE_URL` | `https://api.openai.com/v1` | OpenAI-compatible endpoint |
| `AI_MODEL` | `gpt-4o-mini` | Model name |
| `AI_TIMEOUT_SECONDS` | `20` | AI request timeout |
| `APP_SMTP_HOST` | unset | Enables emailed reset links; unset ⇒ local token flow |
| `APP_SMTP_PORT` | `587` | SMTP port |
| `APP_SMTP_USERNAME` / `APP_SMTP_PASSWORD` | unset | SMTP credentials from the environment |
| `APP_SMTP_STARTTLS` | `true` | Require STARTTLS |
| `APP_MAIL_FROM` | `no-reply@localhost` | Sender address |
| `APP_RESET_BASE_URL` | `http://localhost:50062` | Base URL of the emailed reset link |
| `APP_RESET_MIN_INTERVAL_SECONDS` | `60` | Per-identity throttle (in-process) |
| `APP_EXPOSE_RESET_TOKEN` | `false` | Return the token in the API response. Off by default; `true` only on a local box with no SMTP |
| `APP_RESET_OTP_ENABLED` | `false` | Opt-in recovery by emailed 6-digit code (shipped mechanism: the token link) |
| `DEMO_SELFHEAL` | `true` | Verify demo-account hashes at startup |

No secret may be placed in frontend code, `application.properties`, or source control.

## 8. Database objects the API writes

| Schema | Table | Written by |
|---|---|---|
| `citizen_portal` | `citizen_users` | `/auth/register` |
| `staff_portal` | `staff_users` | `/api/admin/staff` |
| `staff_portal` | `departments` | `/api/admin/departments` |
| `staff_portal` | `auth_sessions` | login / logout / admin password change |
| `staff_portal` | `password_reset_tokens` | forgot / reset |
| `app_data` | `complaints` | submit, officer/admin updates, assignment |
| `app_data` | `complaint_remarks` | staff remarks |
| `app_data` | `complaint_comments` | citizen comments |
| `app_data` | `notification_reads` | `/api/notifications/read` |
| `app_data` | `complaint_analysis_jobs` | submit (enqueue, same transaction as the complaint), the analysis worker (claim/retry/complete), startup recovery |
| `app_data` | `complaint_number_seq` | reference-number allocation on submit (`AUTO_INCREMENT`, seeded by the 2026-10-13 migration) |

`app_data.complaints.id` is the `CMP-####` reference shown to users. Migrations live in
`database/migrations/` and are idempotent; the schema is never created or altered by the
application at runtime (`JPA_DDL_AUTO=none`).
