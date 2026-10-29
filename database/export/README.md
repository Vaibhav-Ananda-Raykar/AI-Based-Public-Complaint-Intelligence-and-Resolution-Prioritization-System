# Database Export — Public Complaint Intelligence & Resolution Prioritization System

> **Current-state note — 2026-10-10.** The provenance line just below is a record of the
> server this export was *dumped from* on 2026-10-04 (XAMPP MariaDB 10.4.32). The server
> actually owning port 3306 on 2026-10-10 is **MySQL Community Server 9.1.0** (WAMP's
> install), holding the same three schemas (`citizen_portal`, `staff_portal`, `app_data`) —
> the application runs unchanged against it, so the exports and `schema_setup.sql` are
> version-agnostic across both. Re-checked 2026-10-10: file 2 has exactly **10**
> `CREATE TABLE` statements and file 5 exactly **42** seed rows (9 departments, 4 citizen +
> 5 staff accounts, 11 complaints, 5 comments, 8 remarks), matching the table further down
> and the live `schema_setup.sql`. Note that the *live* tables no longer hold those exact
> row counts — testing has since added and removed complaint rows (9 complaints on
> 2026-10-10) — but this export describes the seed files, which are unchanged.

Generated **2026-10-04** from the live database server (verified running:
**MariaDB 10.4.32** on port **3306**, XAMPP-style install; the project is also
compatible with WAMP's MySQL 8.x — see "MySQL version" below).

## Databases in this system

| Database          | Tables | Purpose |
|-------------------|--------|---------|
| `app_data`        | 6      | Complaints register, comments, department remarks, notification read receipts. **This is the backend's primary JDBC database.** The 2026-10-13 migration adds two more tables here: `complaint_analysis_jobs` (the durable analysis queue) and `complaint_number_seq` (the `CMP-nnnn` reference counter). |
| `citizen_portal`  | 1      | Citizen accounts |
| `staff_portal`    | 5      | Officer/admin accounts, departments lookup, auth sessions, password-reset tokens, demo-password overrides |
| `public_complaint`| 0      | **Legacy** — exists on the server, empty, no longer referenced by the backend. Kept for compatibility only. |

The backend connects to `jdbc:mysql://localhost:3306/app_data` (root / empty
password by default) and reaches the other two schemas with fully-qualified
table names (`citizen_portal.citizen_users`, `staff_portal.staff_users`, …),
so **all three databases must live on the same MySQL/MariaDB server**.

## Files and execution order

| # | File | Contents |
|---|------|----------|
| 1 | `01_create_databases.sql` | `CREATE DATABASE IF NOT EXISTS` for the 3 app schemas (+ legacy `public_complaint`), utf8mb4 |
| 2 | `02_create_tables.sql`    | All 10 tables, verbatim DDL from the live server (columns, types, defaults, PKs, unique keys, indexes, AUTO_INCREMENT counters). FK constraints deferred to file 3 |
| 3 | `03_constraints_and_indexes.sql` | The 4 foreign keys (`ALTER TABLE … ADD CONSTRAINT`) + index inventory |
| 4 | `04_triggers_and_procedures.sql` | Documents that no views/triggers/procedures/functions/events exist (verified; nothing to create) |
| 5 | `05_initial_data.sql`     | 42 rows: 9 departments (required lookup data), 4 citizen + 5 staff **documented development demo accounts**, 11 sample complaints, 5 comments, 8 remarks. **No sessions, tokens or read receipts** |
| 6 | `06_complete_database_backup.sql` | **One-file backup** = 1+2+3+4+5 concatenated. Independently executable — import just this file to recreate everything |

Run 1 → 2 → 3 → 4 → 5 (or just import file 6).

## Import via phpMyAdmin (WAMP/XAMPP)

1. Start WAMP/XAMPP so MySQL/MariaDB is running (port **3306**).
2. Open `http://localhost/phpmyadmin` and sign in (default `root`, empty password).
3. Choose **Import** from the top menu (do **not** select a specific database first —
   the scripts create their own databases; phpMyAdmin needs no selected DB for file 6).
4. Choose `06_complete_database_backup.sql` → **Go**.
   (Importing the numbered files individually works too, in the order above.
   If phpMyAdmin refuses without a selected database, select any database or
   create a scratch one — the scripts fully qualify every name.)
5. Refresh — you should see `citizen_portal`, `staff_portal`, `app_data`
   (and the empty legacy `public_complaint`).

## Import via MySQL command line

```bat
:: from the folder containing these files (adjust mysql.exe path for WAMP:
:: C:\wamp64\bin\mysql\mysql8.x.x\bin\mysql.exe — or C:\xampp\mysql\bin\mysql.exe)
mysql -u root -P 3306 --default-character-set=utf8mb4 < 06_complete_database_backup.sql

:: or the numbered files in order:
mysql -u root -P 3306 --default-character-set=utf8mb4 < 01_create_databases.sql
mysql -u root -P 3306 --default-character-set=utf8mb4 < 02_create_tables.sql
mysql -u root -P 3306 --default-character-set=utf8mb4 < 03_constraints_and_indexes.sql
mysql -u root -P 3306 --default-character-set=utf8mb4 < 05_initial_data.sql
```

If `root` has a password, add `-p` (you will be prompted).

**Re-importing over an existing installation:** file 6 uses `CREATE TABLE`
(no `IF NOT EXISTS`), so it intentionally **errors instead of overwriting**
existing tables. To rebuild from scratch, drop the databases first — drop
`app_data` before `citizen_portal` (the cross-database foreign key
`app_data.complaints.user_id → citizen_portal.citizen_users.id` blocks
dropping the parent first), or disable checks for the drop:

```sql
SET FOREIGN_KEY_CHECKS=0;
DROP DATABASE IF EXISTS app_data;
DROP DATABASE IF EXISTS citizen_portal;
DROP DATABASE IF EXISTS staff_portal;
DROP DATABASE IF EXISTS public_complaint;
SET FOREIGN_KEY_CHECKS=1;
```

## MySQL version

* Generated and verified on **MariaDB 10.4.32** (the server actually used by
  this project).
* **WAMP MySQL 8.x is supported**: the DDL uses only standard features. The
  MariaDB display widths (`bigint(20)`, `int(10)`, `tinyint(3)`) are
  deprecated in MySQL 8.0.17+ but still accepted (harmless warnings).
  `DEFAULT current_timestamp()` is valid MySQL 8 syntax.
* MariaDB 10.4+ and MySQL 8.x both satisfy the application; do not use
  MySQL 5.x (the JDBC driver is `com.mysql.cj` 9.x).

## Default database / required configuration

The backend defaults (in `backend/src/main/resources/application.properties`)
need **no changes** after importing file 6:

* `spring.datasource.url=jdbc:mysql://localhost:3306/app_data` (default)
* `spring.datasource.username=root`, `spring.datasource.password=` (empty)
* `spring.jpa.hibernate.ddl-auto=none` — the schema is owned by these scripts

Override via environment variables if your MySQL uses another port/user
(`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`). No other configuration changes are
required; tables are created **only** by these scripts.

## Backing up a live installation (before a schema change)

`database/migrations/*.sql` are additive and idempotent, but take a dump first:
they alter a database that already holds real complaints.

```bash
# 1. Dump every schema the application uses (data + structure).
mysqldump -u root --databases app_data citizen_portal staff_portal \
          --default-character-set=utf8mb4 --routines --single-transaction \
          > backup_$(date +%Y%m%d_%H%M%S).sql

# 2. Apply the migrations in order.
mysql -u root < database/migrations/2026-10-06_add_officer_assignment.sql
mysql -u root < database/migrations/2026-10-12_admin_management.sql
mysql -u root < database/migrations/2026-10-13_async_analysis_pipeline.sql

# 3. Restore (only if the change has to be undone).
mysql -u root < backup_YYYYMMDD_HHMMSS.sql
```

What must be in a backup of the asynchronous pipeline: `app_data.complaints`
(the register), `app_data.complaint_analysis_jobs` (the analysis queue **and its
outcome**: `status`, `attempts`, `last_error`, `provider`, `model`, `duration_ms`)
and `app_data.complaint_number_seq` (the reference-number counter — restoring it
prevents already-used `CMP-nnnn` references from being handed out again).

If the queue is restored while the worker is running, nothing is lost: a
`PROCESSING` row whose lease has expired is requeued automatically, and every
`PROCESSING` row is requeued at startup. Restoring a backup taken while work was
in flight therefore re-analyses those complaints rather than stranding them.

This server's XAMPP `mysql` client cannot authenticate (its bundled client
library lacks the server's authentication plugin), so the verification scripts
read rows through `tools/db_query.java` and the JDBC driver the application uses
instead; `mysqldump` from a matching client install works as usual.

## What is deliberately NOT in the export

`staff_portal.auth_sessions`, `staff_portal.password_reset_tokens`,
`staff_portal.demo_password_overrides` and `app_data.notification_reads` are
exported as **empty tables** (structure only) — they hold per-user runtime
data (session token hashes, one-time tokens, read receipts). The seed rows in
`05_initial_data.sql` are the documented development demo accounts
(`database/DEMO_ACCOUNTS.md`: citizens `Citizen@123`, officers `Officer@123`,
admin `Admin@123` — stored as PBKDF2-SHA256 hashes). **Do not use them in
production.**

## Restoring on another computer (summary)

1. Install WAMP (MySQL 8) or XAMPP (MariaDB 10.4+); start the database service.
2. Import `06_complete_database_backup.sql` through phpMyAdmin (or the CLI command above).
3. Copy/clone the application project; run the backend
   (`mvn spring-boot:run` in `backend/`) — defaults already point at
   `localhost:3306/app_data`.
4. Log in with a documented demo account to confirm; the backend's
   `DemoAccountInitializer` verifies the demo seeds on every boot and logs
   `Demo accounts verified: all 9 logins match database/DEMO_ACCOUNTS.md`.
