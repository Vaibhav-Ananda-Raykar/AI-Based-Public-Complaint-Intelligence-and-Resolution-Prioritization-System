# Software Test Audit

**Started:** 2026-10-18  
**Project:** Public Complaint Intelligence  
**Scope:** Existing application audit; no database reset or schema provisioning.

## Requirements checklist

| Area | Audit requirement | Status |
|---|---|---|
| Discovery | Frontend, backend, DB, AI, auth, dependencies, commands, routes and tests | Complete; see findings below |
| Build/startup | Clean backend suite, local frontend/backend startup, health and DB connection | PASS for suite/startup/health; see `TEST_RESULTS.md` |
| Citizen portal | Auth/session, validation, submission/analysis, history, comments/shared issues, notifications/profile/settings/recovery | Partial; automated coverage exists, live workflows not run |
| Officer portal | Department authorization, assigned issues, status/remarks/history, notifications, unauthorized access | Partial; automated coverage and anonymous denial checked, live workflow not run |
| Super Admin | Review, assignment/staff/departments, filters, overrides, analytics, issue links | Partial; automated coverage exists, live CRUD not run |
| Backend/database | Validation/errors, SQL/data integrity, roles/privacy, transactions/concurrency, restart persistence, AI failure, grouping/counts | Partial; test suite and connectivity pass; persistent workflow/restart checks not run |
| Password recovery | Enumeration, tokens/codes, expiry/reuse/rate limit/delivery/change/invalidation | Partial; automated tests only; no live mail/reset flow |
| UI/responsiveness | Navigation/actions/forms, table alignment/scrolling, notification feed, all portals at practical widths | Partial; 77 navigation and 48 structural checks pass; visual/browser responsiveness not run |
| End to end | Synthetic citizen-to-admin-to-officer-to-citizen workflow and failure/authorization cases | BLOCKED; existing DB is not a dedicated test environment |
| Repairs | Fix confirmed root causes and retest after each repair | No confirmed application defect; Hibernate compatibility warning needs targeted follow-up |
| Final verification | Repeat build/tests and report evidence, limitations, and completion status | Complete for executed checks; broader functional verification remains open |

## Initial findings

- Frontend: static HTML/CSS, vanilla JavaScript, vendored Bootstrap; no frontend build step.
- Backend: Java 17+, Spring Boot 3.5.4, Maven (`backend/pom.xml`).
- Persistence: MySQL/MariaDB across `citizen_portal`, `staff_portal`, and `app_data`; JPA plus JDBC.
- AI: optional OpenAI-compatible Chat Completions provider; deterministic mock supports offline use. Priority is calculated by Java rules after extraction.
- Authentication: bearer sessions, password hashing, role and ownership/department checks in backend.
- Commands documented: `mvn -f backend/pom.xml test`, `mvn -f backend/pom.xml spring-boot:run`, `python tools/noserve.py`, frontend `node --check`, `python tools/i18n_build.py --check`; live checks are provided under `tools/`.
- Important data safety constraint: `database/schema_setup.sql` can rebuild/drop schema objects/data. It will not be run as part of this audit.
- Runtime detected: Java 17.0.12, Maven 3.9.16, Python 3.13.1, Node 24.12.0. The MySQL-compatible client was found at `C:\xampp\mysql\bin\mysql.exe` (not on PATH).
- Current database product: MariaDB 10.4.32; expected schemas are present. Hibernate starts with a warning because the configured `MySQLDialect` reads the compatibility version as 5.5.5.
- Current optional services: no `PUBLIC_COMPLAINT_AI_KEY` and no `APP_SMTP_HOST`; live AI classification and SMTP delivery are unavailable in this environment.
- Browser automation: Python Playwright and Selenium are not installed; no rendered desktop/tablet/mobile geometry was verified.
- Existing documentation reports previous successful tests, but those are historical evidence only and do not establish this audit's result.

## Evidence log

Executed results and limitations are recorded in [`TEST_RESULTS.md`](TEST_RESULTS.md).
