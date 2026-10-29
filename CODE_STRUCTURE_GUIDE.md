# Code Structure Guide

A map of the code for a reader who has to explain it in a viva: what each part
does, how one complaint travels through the system, and where the concepts the
course covers actually live in the source.

Every path and class name below exists in this repository. Nothing here is
aspirational.

---

## 1. The four parts of the project

| Part | Path | What it is |
|---|---|---|
| Static frontend | `frontend/` | 29 HTML pages, shared CSS, vanilla JavaScript. No build step. |
| REST backend | `backend/src/main/java/com/publiccomplaint/` | Spring Boot 3.5 application (Java 17+). |
| Domain / AI modules | `src/com/publiccomplaint/` | Plain Java: model, AI integration, validator, department assignment, similarity, priority, JSON store. Compiled by Maven into the backend, and also used by the legacy smoke tests. |
| Database | `database/` | `schema_setup.sql` plus dated migrations. |

The backend depends on `src/` rather than copying it: `backend/pom.xml` adds
`../src` as an extra source directory, and `config/LegacyModulesConfig.java`
exposes the plain-Java classes (`AIAnalyzer`, `RuleBasedPriority`,
`DepartmentAssigner`, `SimilarityDetector`, ...) as Spring beans. That is why
the AI and priority rules exist exactly once.

---

## 2. Backend packages

| Package | Main classes | Responsibility |
|---|---|---|
| `auth` | `AuthController`, `AuthService`, `PasswordHasher`, `AccountService`, `AccountPrincipal`, `CitizenUserEntity`, `StaffUserEntity`, `AuthSessionEntity`, `PasswordResetTokenEntity`, `PasswordResetOtpEntity`, `PasswordResetNotifier`/`SmtpPasswordResetNotifier`, `ResetRequestThrottle`, `RecoveryVerificationLimiter`, `DemoAccountInitializer` | Login, sessions, roles, password recovery. |
| `controller` | `ComplaintController`, `StaffDirectoryController`, `HealthController` | Citizen/officer/admin complaint HTTP endpoints, officer directory. |
| `api` | `ComplaintApiService`, `ComplaintDtoMapper`, `UnauthorizedAccessException`, `TooManyRequestsException` | Complaint business rules, DTO mapping, refusal types. |
| `analysis` | `AnalysisWorker`, `AnalysisJobEntity`, `AnalysisJobRepository`, `AnalysisResultWriter`, `ComplaintNumberAllocator` | Durable AI job queue and the writing of analysis results. |
| `issue` | `IssueGroupingService`, `IssueQueryService`, `IssueController`, `IssueGroupEntity`, `IssueMatchCandidateEntity`, `IssueGroupFingerprintEntity` | Shared issues: fingerprinting, similarity matching, merge/split, shared status. |
| `notification` | `NotificationService`, `NotificationController`, `NotificationReadEntity` | Per-account notification feed derived from real complaint events. |
| `admin` | `AdminController`, `AdminService` | Department and staff administration (Super Admin only). |
| `storage` | `ComplaintEntity`, `ComplaintRepository`, `MysqlComplaintStore`, `ComplaintRemarkEntity`, `ComplaintEntityMapper` | Persistence of complaints and remarks. |
| `dto` | `ComplaintDtos`, `IssueDtos`, `AdminDtos` | Request/response records; the JSON contract. |
| `config` | `RequestGuardFilter`, `WebCorsConfig`, `LegacyModulesConfig` | CORS, request guards, bean wiring for the plain-Java modules. |
| `exception` | `GlobalExceptionHandler` | One place that turns exceptions into HTTP status + JSON message. |

---

## 3. How a complaint travels from the browser to the database

1. **The form** — `frontend/citizen-submit-complaint.html` validates the text
   locally, then calls `pcApi.submitComplaint(description, location)`.
2. **The request** — `frontend/js/auth-api.js` adds the bearer token and sends
   `POST /api/complaints` (base URL `http://localhost:8080/api`).
3. **Authentication** — `ComplaintController.current(header)` resolves the
   caller through `AuthService.authenticate(AuthToken.fromAuthorizationHeader(header))`
   and refuses anonymous calls with `UnauthorizedAccessException`.
4. **Validation** — `ComplaintApiService.submit()` runs the shared
   `ComplaintValidator.validateAndNormalize()`, so the web API and the legacy
   console workflow produce identical messages for empty/too short/too long text.
5. **Reference number** — `ComplaintNumberAllocator.nextReference()` takes the
   next value from a database counter (never `MAX(id) + 1`), producing
   `CMP-0001` style ids.
6. **Persistence** — a `ComplaintEntity` row is saved with status
   `PENDING_ANALYSIS`; the complaint's analysis job and its issue membership are
   written in the same `@Transactional` call, so a crash cannot store a
   complaint without its job or its issue.
7. **Issue membership** — `IssueGroupingService.claimForSubmission()` puts an
   identical report (same normalized text + location) into the existing issue
   immediately; a paraphrase stays on its own issue until the AI has produced a
   category.
8. **Return** — the API answers `201` with the stored complaint and
   `analysisStatus = PENDING_ANALYSIS`. The citizen is told analysis is running,
   not given a half-filled record.

`ComplaintController.submitWithDeadlockRetry()` retries the *whole* transaction
on `ConcurrencyFailureException` (at most `SUBMIT_ATTEMPTS = 4` times), because
the retry must happen outside the transaction boundary.

---

## 4. How AI analysis and priority calculation work

The provider is never called inside the HTTP request. `AnalysisWorker.poll()`
runs in the background:

1. Claim a `PENDING` job from `app_data.complaint_analysis_jobs` (leases, attempts and
   backoff live on the job row).
2. `AIAnalyzer.analyze(text)` → `AIProvider` (`OnlineAIProvider` when
   `PUBLIC_COMPLAINT_AI_KEY` is set, otherwise `MockAIProvider`).
3. `AIResponseParser.parse(rawResponse)` validates the JSON and maps it onto
   `AIAnalysisResult`. Category, urgency, safety risk, severity and affected
   people must be valid enum values; unknown values are rejected rather than
   guessed.
4. `RuleBasedPriority.calculatePriority(analysis, citizenReports)` computes the
   score in Java — the AI never chooses the final priority. Weights are public
   constants: severity 30, safety risk 25, urgency 20, affected people 15,
   relations 10 (`WEIGHT_*` in `src/com/publiccomplaint/priority/RuleBasedPriority.java`).
5. `DepartmentAssigner.resolveDepartment(analysis)` chooses the department from
   the validated category/description.
6. `AnalysisResultWriter` saves the analysis onto the row and
   `IssueGroupingService.applyAnalysisResult()` performs the grouping
   consequences in one transaction: strong match → join that issue; ambiguous
   match → queue an `IssueMatchCandidateEntity` for admin review; then
   `recomputeGroupPriority()` recalculates the issue priority from its persisted
   reports.
7. On failure the job is retried with growing backoff
   (`APP_ANALYSIS_BASE_BACKOFF_MS`, `APP_ANALYSIS_MAX_BACKOFF_MS`) until
   `maxAttempts`; then it is marked failed and a human sees it in
   `AdminController` → `GET /api/admin/analysis/queue`.

---

## 5. How admin assignment reaches the officer portal

1. Admin opens `frontend/admin-complaint-detail.html` and picks an officer; the
   list comes from `GET /api/staff/officers?department=...`
   (`StaffDirectoryController` → real `ACTIVE` rows in
   `staff_portal.staff_users`).
2. Saving sends `PATCH /api/complaints/{id}` to `ComplaintController`, handled by
   `ComplaintApiService.update(...)`.
3. The service stores the assignment, then calls
   `IssueGroupingService.propagateAssignment(...)` so every report of the same
   issue shows the same officer, and `propagateStatus(...)` for the status that
   came with it.
4. The officer portal reads the same rows through `GET /api/complaints`; the
   server scopes an officer's list to their own department
   (`OfficerDepartmentScopeTests` pins this behaviour), so assignment is also an
   authorisation boundary, not only a display value.
5. The bell in every portal is fed by `GET /api/notifications`, and the officer's
   feed is derived from these assignment/status events.

---

## 6. Shared issues and notifications

**Shared issues.** `IssueGroupingService` (package `issue`) owns them:

- `fingerprint(description, location)` — normalized text + location, used to
  recognise identical reports.
- `decideMatch()` — read-only similarity decision (`STRONG`, `UNCERTAIN`,
  `NONE`) using `SimilarityDetector.compareComponents()`; text overlap dominates,
  and a shared category alone is not enough.
- `merge()` / `split()` — administrator actions from `IssueController`
  (`POST /api/issues/merge`, `POST /api/issues/{id}/split`).
- `recomputeGroupPriority()` — one priority per issue, counted from distinct
  citizen accounts so repeat reporting by one person cannot inflate it.

**Notifications.** `NotificationService` derives the feed from real rows (status,
analysis, remarks, resolution) instead of storing copies of sentences.
`notification_reads` stores only which notification ids an account has read, so
read state survives restarts and other tabs. `frontend/js/auth-guard.js` wires
the same bell markup on every page, and `js/design-system.js` renders it.

---

## 7. Where authentication and authorisation are enforced

| Concern | Where |
|---|---|
| Password hashing (PBKDF2-HMAC-SHA256, 120 000 iterations, per-password salt) | `auth/PasswordHasher.java` |
| Login, session issue/revoke | `auth/AuthService.java`, `auth/AuthSessionEntity.java` |
| Bearer parsing | `auth/AuthToken.java` |
| "Who is calling?" on every protected endpoint | `ComplaintController.current()`, `IssueController`, `AdminController` |
| Admin-only actions | `AdminService.requireAdmin(AccountPrincipal)` |
| Officer department scope | `ComplaintApiService` list/update rules, pinned by `OfficerDepartmentScopeTests` |
| Citizen privacy (own complaints only) | `ComplaintController` / `ComplaintApiService` filters |
| Recovery token/code rules, throttling and failure budget | `AuthService`, `ResetRequestThrottle`, `RecoveryVerificationLimiter` |
| One JSON error shape for every failure | `exception/GlobalExceptionHandler.java` |
| Browser-side portal guard (never a security boundary) | `frontend/js/auth-guard.js`, `frontend/js/auth-api.js` |

The frontend guard only decides *which page to show*. Every rule above is
re-checked on the server.

---

## 8. Frontend structure

| File | Role |
|---|---|
| `js/design-system.js` | `window.pc`: badges, toasts, pagination, sidebar, notification dropdown, `pc.escapeHtml`, `pc.formatDate`, `pc.labelize`, `pc.labelFromEnum`, `pc.detailItem`, department labels. |
| `js/i18n.js` + `locales/{en,hi,mr}.json` | Translation engine; `pc.i18n.t(key, params, fallback)`. English text is the in-code fallback. |
| `js/auth-api.js` | `window.pcApi`: every backend call, one storage slot per portal (`pc.auth.citizen` / `pc.auth.officer` / `pc.auth.admin`). |
| `js/auth-guard.js` | Portal guard, header user slots, shared notification bell, sign-out intercept. |
| `js/theme.js`, `js/theme-init.js` | Light/dark theme, applied before first paint. |
| `js/notifications-page.js` | Full notification list page. |
| `js/sample-data.js` | Offline demo data used by the landing/demo views. |

Each portal page keeps its own small inline script for that page's rendering.
Shared behaviour belongs in `design-system.js` — for example the detail panels of
`citizen-`, `officer-` and `admin-complaint-detail.html` all call
`pc.detailItem()` instead of carrying three copies of the same helper.

---

## 9. How to run and test

```powershell
# 1. Database (once): back up first, then provision the three schemas
mysql -u root < database/schema_setup.sql

# 2. Backend  -> http://localhost:8080/api/health
mvn -f backend/pom.xml spring-boot:run

# 3. Frontend -> http://localhost:50062/landing.html  (no-cache static server)
python tools/noserve.py
```

`start_project.bat` starts both. Demo logins are in
`database/DEMO_ACCOUNTS.md`; they are local demonstration accounts only.

```powershell
# Backend tests (unit + web + pipeline)
mvn -f backend/pom.xml test

# Legacy plain-Java smoke tests
New-Item -ItemType Directory -Force bin, bin-test | Out-Null
javac -encoding UTF-8 -d bin -cp "lib/minimal-json-0.9.5.jar" (Get-ChildItem -Recurse src -Filter *.java).FullName
javac -encoding UTF-8 -d bin-test -cp "bin;lib/minimal-json-0.9.5.jar" (Get-ChildItem -Recurse test -Filter *.java).FullName
java -cp "bin;bin-test;lib/minimal-json-0.9.5.jar" com.publiccomplaint.priority.PriorityEngineSmokeTest
```

Other checks in `tools/`: `e2e_portal_navigation.py` (every page loads for every
role), `e2e_admin_check.sh`, `e2e_issue_grouping_check.sh`,
`e2e_password_otp_check.sh`, `i18n_scan.py`, `i18n_build.py`,
`table_alignment_probe.py`, `load_test_pipeline.sh`.

---

## 10. Where the OOP concepts actually are

Use these when the viva asks for a concept — each one exists because the
application needed it, not to demonstrate a pattern.

| Concept | Real example |
|---|---|
| Encapsulation | `storage/ComplaintEntity.java` keeps columns private behind getters/setters; `PasswordHasher` keeps `ITERATIONS`, `KEY_BITS`, `deriveKey()` and `encode()` private. |
| Abstraction (interface) | `ai/AIProvider.java` (one method, `complete(...)`), `priority/PriorityStrategy.java`, `storage/ComplaintStore.java`, `auth/PasswordResetNotifier.java`. |
| Polymorphism | `AIAnalyzer` works with any `AIProvider`: `OnlineAIProvider` for the real API, `MockAIProvider` for offline tests; `RuleBasedPriority implements PriorityStrategy`. |
| Inheritance | `UserEntity implements AccountPrincipal` as a compatibility view over `CitizenUserEntity` / `StaffUserEntity`, which both implement `AccountPrincipal`. |
| Records / immutable data | DTOs in `dto/ComplaintDtos.java`, `dto/IssueDtos.java`, `dto/AdminDtos.java`; request/response records in `AuthController`; `IssueGroupingService.MatchDecision`, `PriorityUpdate`. |
| Enums with behaviour | `model/Category.java`, `model/Urgency.java`, `model/SafetyRisk.java`, `model/PriorityLevel.java`, `model/ComplaintStatus.java`; `MatchDecision.Kind`. |
| Exception handling | Checked `AIException`, `ValidationException`, `StorageException`; runtime `UnauthorizedAccessException`, `TooManyRequestsException`; `GlobalExceptionHandler` maps them to status codes. |
| Collections | `Map<String, SimilarMatch>` and `LinkedHashMap` in `IssueGroupingService.decideMatch()`, `Set<String>` for read notification ids, `List<NotificationDto>` for the feed, one batched query in `AccountService.citizenNames()`. |
| Generics | Spring Data repositories (`ComplaintRepository extends JpaRepository<ComplaintEntity, String>`), `Optional<AccountPrincipal>`, `Map<Long, String>`. |
| Concurrency | `AnalysisWorker` background polling with job leases; striped `synchronized` locks in `IssueGroupingService.claimForSubmission()`; atomic counter in `ComplaintNumberAllocator`. |
| Transaction boundaries | `@Transactional` on `ComplaintApiService.submit()`, `IssueGroupingService.applyAnalysisResult()`, `AuthService.resetPassword()`. |
| Layering | Controller (HTTP) → service (rules) → repository (SQL/JPA) → entity; DTOs at the edge, never entities in JSON. |

---

## 11. Reading order for a newcomer

1. `frontend/citizen-submit-complaint.html` — what a user does.
2. `controller/ComplaintController.java` — what the browser calls.
3. `api/ComplaintApiService.java` — what the system decides.
4. `analysis/AnalysisWorker.java` — what happens after the request returns.
5. `src/com/publiccomplaint/priority/RuleBasedPriority.java` — the priority rules.
6. `issue/IssueGroupingService.java` — duplicates and shared issues.
7. `auth/AuthService.java` — sessions and recovery.
8. `notification/NotificationService.java` — what each portal is told.

`IssueGroupingService` is deliberately the longest class: it is the single owner
of shared-issue rules, and splitting it into several beans would spread one
transaction across objects. Read it by its section comments (`Submission`,
`Analysis`, `Group priority and shared status`, `Merge/split`), not top to
bottom.
