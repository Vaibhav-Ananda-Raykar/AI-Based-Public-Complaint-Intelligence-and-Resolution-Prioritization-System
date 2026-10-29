# AI-Based Public Complaint Intelligence and Resolution Prioritization System

A lightweight academic prototype for reporting civic issues, extracting structured complaint information with AI, calculating a transparent rule-based priority, and managing resolution through citizen, department-officer, and super-admin portals.

**Course:** ML2303 — Object Oriented Programming  
**Status:** Existing web application + retained Java domain/AI modules; not a production government service.

## Architecture

- **Frontend:** Static HTML, CSS, vanilla JavaScript, and locally vendored Bootstrap. No Node build step.
- **REST backend:** Java 17+ and Spring Boot 3.5.x (`backend/`).
- **Persistence:** MySQL/MariaDB across the `citizen_portal`, `staff_portal`, and `app_data` schemas.
- **AI:** Optional OpenAI-compatible Chat Completions provider. A deterministic mock provider supports offline development/tests.
- **Priority:** Calculated by deterministic Java rules after validated AI extraction; AI does not choose the final priority score.
- **Legacy domain layer:** `src/` contains the shared complaint model, AI abstractions, validator, department assignment, similarity detector, priority engine, and JSON store. The Maven backend compiles these sources directly so the business logic is not duplicated.

See [`PROJECT_CONTEXT.md`](PROJECT_CONTEXT.md) for the concise AI handoff, [`CODE_STRUCTURE_GUIDE.md`](CODE_STRUCTURE_GUIDE.md) for a guided tour of the code (module map, complaint lifecycle, AI/priority flow, and where each OOP concept is used), and [`docs/08_FINAL_STRUCTURE_AND_WORKFLOW.md`](docs/08_FINAL_STRUCTURE_AND_WORKFLOW.md) for the web application's workflow.

## Portals

- **Citizen:** Register/login, submit a complaint, review its AI analysis, track status, read/post comments on their own complaints, and follow real notifications.
- **Department Officer:** View department-scoped complaints, update allowed workflow fields, add staff remarks/resolution details, and work the department's notification feed.
- **Super Admin:** Review complaints, correct category/priority/routing, assign active officers, view system statistics, and administer departments and staff accounts (create, edit, reassign, activate/deactivate, reset password) against real database rows.

Department and staff administration, notifications for all three roles, and password recovery are backed by real APIs; see the known limitations in `PROJECT_CONTEXT.md` (email delivery is opt-in, and `/api/complaints` is unpaginated).

## Requirements

- Java 17 or newer
- Maven 3.9+ (or another compatible Maven 3.x installation)
- MySQL/MariaDB on port 3306 (the current local setup uses WAMP)
- Python 3 for the no-cache static frontend server

## First-time setup (Windows)

1. Start WAMP and confirm MySQL is running on port `3306`.
2. **Back up existing databases first.** `database/schema_setup.sql` provisions/rebuilds the three application schemas and can destroy existing data. Run it only when a fresh setup is intended.
3. Review `database/DEMO_ACCOUNTS.md` for the local demonstration accounts. Do not use these credentials outside a local academic demo.
4. Configure the environment variables below if the defaults do not match your setup.
5. Run `start_project.bat`, or start the services manually as described below.

## Run manually

Backend (from the project root):

```powershell
mvn -f backend/pom.xml spring-boot:run
```

Frontend (in a second terminal, from the project root):

```powershell
python tools/noserve.py
```

Open `http://localhost:50062/landing.html`. Backend health is available at `http://localhost:8080/api/health`.

The frontend must be served over HTTP; do not open pages with `file://` when testing API calls.

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `8080` | Backend HTTP port |
| `DB_URL` | `jdbc:mysql://localhost:3306/app_data` | JDBC connection URL |
| `DB_USERNAME` | `root` | Database user for local development |
| `DB_PASSWORD` | empty | Database password; configure securely if required |
| `DB_CONNECTION_TIMEOUT` | `5000` | Maximum wait for a DB connection, in milliseconds |
| `DB_INIT_FAIL_TIMEOUT` | `1500` | Fail-fast connection initialization timeout |
| `APP_CORS_ALLOWED_ORIGINS` | `http://localhost:50062,http://127.0.0.1:50062` | Comma-separated allowed frontend origins |
| `PUBLIC_COMPLAINT_AI_KEY` | unset | Secret API key for the online AI provider |
| `AI_BASE_URL` | `https://api.openai.com/v1` | OpenAI-compatible API base URL |
| `AI_MODEL` | `gpt-4o-mini` | Model name supported by the selected provider |
| `AI_TIMEOUT_SECONDS` | `20` | Online AI request timeout |
| `APP_RESET_BASE_URL` | `http://localhost:50062` | Base URL the emailed reset link points at |
| `APP_RESET_MIN_INTERVAL_SECONDS` | `60` | Minimum seconds between reset requests for the same identity |
| `APP_EXPOSE_RESET_TOKEN` | `false` | Return the one-time token in the API response. **Off by default**: an explicit local-development opt-in for a machine with no SMTP — never enable it on a shared or public deployment |
| `APP_RESET_OTP_ENABLED` | `false` | Opt-in alternative recovery by emailed 6-digit code; the shipped mechanism is the one-time token link |
| `APP_MAIL_FROM` | `no-reply@localhost` | From address for reset emails |
| `APP_SMTP_HOST` | unset | SMTP host; password-reset email delivery is enabled only when set |
| `APP_SMTP_PORT` | `587` | SMTP port |
| `APP_SMTP_USERNAME` / `APP_SMTP_PASSWORD` | unset | SMTP credentials, when the server requires authentication |
| `APP_SMTP_STARTTLS` | `true` | Require STARTTLS on the SMTP connection |
| `DEMO_SELFHEAL` | `true` | Set `false` to disable demo-account hash verification at startup |

Never place real secrets in source code or commit them. Online AI usage may incur cost and is subject to the chosen provider's limits. Without an API key, the mock provider supports local development; clearly distinguish mock results from live AI analysis when demonstrating the project.

## Tests and checks

Backend tests:

```powershell
mvn -f backend/pom.xml test
```

Legacy plain-Java smoke tests (PowerShell):

```powershell
New-Item -ItemType Directory -Force bin, bin-test | Out-Null
javac -encoding UTF-8 -d bin -cp "lib/minimal-json-0.9.5.jar" (Get-ChildItem -Recurse src -Filter *.java).FullName
javac -encoding UTF-8 -d bin-test -cp "bin;lib/minimal-json-0.9.5.jar" (Get-ChildItem -Recurse test -Filter *.java).FullName
```

Live end-to-end check of the integrated workflow (needs the backend running and
`MYSQL_CLI` pointing at a usable `mysql` client), in Git Bash:

```bash
MYSQL_CLI="/c/xampp/mysql/bin/mysql -u root -P 3306" bash tools/e2e_admin_check.sh
```

It exercises admin management and role guards, the citizen → admin → officer →
citizen workflow, notification scoping and read state, and password recovery —
creating and then removing its own rows.

Frontend checks:

```powershell
Get-ChildItem frontend/js -Filter *.js | ForEach-Object { node --check $_.FullName }
python tools/i18n_build.py --check
```

## Database migrations

Apply incremental schema changes to an existing database before starting the
backend (both files are idempotent):

```bash
mysql -u root < database/migrations/2026-10-06_add_officer_assignment.sql
mysql -u root < database/migrations/2026-10-12_admin_management.sql
mysql -u root < database/migrations/2026-10-13_async_analysis_pipeline.sql
mysql -u root < database/migrations/2026-10-13_issue_grouping.sql
mysql -u root < database/migrations/2026-10-15_password_reset_otp.sql
mysql -u root < database/migrations/2026-10-23_safety_triage.sql
```

`schema_setup.sql` is for fresh installs only — it recreates the schemas and can
destroy existing data.

## Project contents

- `frontend/` — portal pages, shared design system, theme/localization scripts, local Bootstrap assets.
- `backend/` — Spring Boot REST APIs, authentication, database entities/repositories, notifications, tests.
- `src/` and `test/` — reusable classic Java domain/AI logic and plain-Java smoke tests.
- `database/` — schema setup, migration, export scripts, and demo-account guide.
- `docs/` — PRD, SRS, SDD, OOP design, AI integration, TDD, project rules, final workflow, localization.
- `tools/` — static server and localization utilities.
- `lib/` — minimal-json JAR required by the legacy plain-Java build.

## Academic and deployment note

This project is an academic prototype. Before any real public deployment, it needs production-grade account provisioning, secure password recovery delivery, operational monitoring, privacy/data-retention policy, deployment configuration, and a broader security review.
