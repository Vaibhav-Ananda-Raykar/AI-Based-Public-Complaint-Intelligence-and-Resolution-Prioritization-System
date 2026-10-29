-- ============================================================================
-- 06_complete_database_backup.sql — AI-Based Public Complaint Intelligence
--                                 and Resolution Prioritization System
-- ----------------------------------------------------------------------------
-- ONE-FILE, INDEPENDENTLY EXECUTABLE database recreation.
-- Equivalent to running 01 -> 02 -> 03 -> 04 -> 05 in order.
-- Generated from the LIVE server (MariaDB 10.4.32, port 3306) on 2026-10-04.
-- Databases: citizen_portal (1 table), staff_portal (5), app_data (4),
--            public_complaint (legacy, empty). 10 tables, 4 foreign keys,
--            42 seed rows (departments + documented dev demo accounts +
--            sample complaints/comments/remarks). No sessions, tokens,
--            read receipts or other sensitive runtime data included.
-- Import via phpMyAdmin OR: mysql -u root -P 3306 < 06_complete_database_backup.sql
-- See README.md in this folder for full instructions.
-- ============================================================================

SET NAMES utf8mb4;

-- ============================================================================
-- 01_create_databases.sql — AI-Based Public Complaint Intelligence &
--                           Resolution Prioritization System
-- ---------------------------------------------------------------------------
-- Creates the databases used by the application. Run FIRST (before 02).
--
-- Discovered on the live server (MariaDB 10.4.32, port 3306, 2026-10-04):
--   citizen_portal  — citizen accounts           (1 table)
--   staff_portal    — staff/admin accounts, auth (5 tables)
--   app_data        — complaints + comments/remarks, notification reads (4 tables)
--   public_complaint — LEGACY schema, exists on the server but is EMPTY and no
--                      longer referenced by the backend. Created here only so
--                      older tooling that still names it keeps working.
--                      Safe to skip this one statement if not wanted.
--
-- The backend's primary JDBC URL is:
--   jdbc:mysql://localhost:3306/app_data   (root / empty password by default)
-- and it reaches the other two schemas with fully-qualified table names
-- (citizen_portal.citizen_users, staff_portal.staff_users, ...), so all
-- three databases MUST exist on the same MySQL/MariaDB server instance.
--
-- Charset: the live tables are utf8mb4 / utf8mb4_general_ci — match them.
-- Safe to re-run (IF NOT EXISTS). Existing databases are NOT modified.
-- ============================================================================

SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS `citizen_portal`
  CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

CREATE DATABASE IF NOT EXISTS `staff_portal`
  CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

CREATE DATABASE IF NOT EXISTS `app_data`
  CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

-- Legacy, empty, no longer used by the backend (kept for compatibility):
CREATE DATABASE IF NOT EXISTS `public_complaint`
  CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

-- ============================================================================
-- 02_create_tables.sql — table structures (verbatim from the live server)
-- ---------------------------------------------------------------------------
-- Run SECOND (after 01_create_databases.sql).
--
-- Every CREATE TABLE below is copied from `SHOW CREATE TABLE` on the live
-- MariaDB 10.4.32 server (2026-10-04), with exactly two mechanical changes:
--   * schema names are prefixed (citizen_portal. / staff_portal. / app_data.)
--     so the script works regardless of the connection's default database;
--   * FOREIGN KEY constraints are MOVED to 03_constraints_and_indexes.sql so
--     table creation never depends on statement order. Everything else —
--     column names/types/defaults, primary keys, unique keys, secondary
--     indexes, AUTO_INCREMENT counters, ENGINE/CHARSET/COLLATE — is verbatim.
--
-- Tables (10):
--   citizen_portal.citizen_users
--   staff_portal.auth_sessions
--   staff_portal.demo_password_overrides
--   staff_portal.departments
--   staff_portal.password_reset_tokens
--   staff_portal.staff_users
--   app_data.complaint_comments
--   app_data.complaint_remarks
--   app_data.complaints
--   app_data.notification_reads
--
-- Note for MySQL 8 (WAMP): the display widths shown by MariaDB
-- (bigint(20), int(10), tinyint(3)) are accepted by MySQL 8 (deprecated but
-- harmless) and are kept verbatim for exact fidelity.
-- ============================================================================

SET NAMES utf8mb4;

-- ---------------------------------------------------------------------------
-- citizen_portal.citizen_users — citizen accounts
-- ---------------------------------------------------------------------------
CREATE TABLE `citizen_portal`.`citizen_users` (
  `id` bigint(20) unsigned NOT NULL AUTO_INCREMENT,
  `full_name` varchar(100) NOT NULL,
  `email` varchar(120) NOT NULL,
  `mobile` varchar(15) DEFAULT NULL,
  `password_hash` varchar(512) NOT NULL,
  `role` varchar(24) NOT NULL DEFAULT 'CITIZEN',
  `status` varchar(16) NOT NULL DEFAULT 'ACTIVE',
  `ward` varchar(60) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  `updated_at` datetime NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp(),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_citizen_email` (`email`),
  UNIQUE KEY `uq_citizen_mobile` (`mobile`),
  KEY `idx_citizen_status` (`status`)
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ---------------------------------------------------------------------------
-- staff_portal.departments — department lookup (FK target of staff_users)
-- ---------------------------------------------------------------------------
CREATE TABLE `staff_portal`.`departments` (
  `code` varchar(40) NOT NULL,
  `display_name` varchar(80) NOT NULL,
  `description` varchar(200) DEFAULT NULL,
  PRIMARY KEY (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ---------------------------------------------------------------------------
-- staff_portal.staff_users — officer + admin accounts
-- ---------------------------------------------------------------------------
CREATE TABLE `staff_portal`.`staff_users` (
  `id` bigint(20) unsigned NOT NULL AUTO_INCREMENT,
  `full_name` varchar(100) NOT NULL,
  `email` varchar(120) NOT NULL,
  `mobile` varchar(15) DEFAULT NULL,
  `password_hash` varchar(512) NOT NULL,
  `role` varchar(24) NOT NULL,
  `department` varchar(40) DEFAULT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'ACTIVE',
  `designation` varchar(80) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  `updated_at` datetime NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp(),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_staff_email` (`email`),
  UNIQUE KEY `uq_staff_mobile` (`mobile`),
  KEY `idx_staff_role` (`role`),
  KEY `fk_staff_department` (`department`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ---------------------------------------------------------------------------
-- staff_portal.auth_sessions — server-side session store (token hashes only)
-- ---------------------------------------------------------------------------
CREATE TABLE `staff_portal`.`auth_sessions` (
  `id` bigint(20) unsigned NOT NULL AUTO_INCREMENT,
  `token_hash` varchar(64) NOT NULL,
  `account_id` bigint(20) unsigned NOT NULL,
  `account_role` varchar(24) NOT NULL,
  `account_department` varchar(40) DEFAULT NULL,
  `account_name` varchar(100) DEFAULT NULL,
  `account_email` varchar(120) DEFAULT NULL,
  `expires_at` datetime NOT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_session_token` (`token_hash`),
  KEY `idx_session_account` (`account_id`,`account_role`),
  KEY `idx_session_expires` (`expires_at`)
) ENGINE=InnoDB AUTO_INCREMENT=207 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ---------------------------------------------------------------------------
-- staff_portal.password_reset_tokens — one-time reset tokens (hashed)
-- ---------------------------------------------------------------------------
CREATE TABLE `staff_portal`.`password_reset_tokens` (
  `id` bigint(20) unsigned NOT NULL AUTO_INCREMENT,
  `token_hash` varchar(64) NOT NULL,
  `account_id` bigint(20) unsigned NOT NULL,
  `account_role` varchar(24) NOT NULL,
  `expires_at` datetime NOT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_reset_token` (`token_hash`),
  KEY `idx_reset_account` (`account_id`,`account_role`)
) ENGINE=InnoDB AUTO_INCREMENT=19 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ---------------------------------------------------------------------------
-- staff_portal.demo_password_overrides — preserves user-chosen demo passwords
-- across backend restarts (DemoAccountInitializer self-heal)
-- ---------------------------------------------------------------------------
CREATE TABLE `staff_portal`.`demo_password_overrides` (
  `id` bigint(20) unsigned NOT NULL AUTO_INCREMENT,
  `account_email` varchar(120) NOT NULL,
  `password_hash` varchar(512) NOT NULL,
  `updated_at` datetime NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp(),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_override_email` (`account_email`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ---------------------------------------------------------------------------
-- app_data.complaints — the core complaint register
-- ---------------------------------------------------------------------------
CREATE TABLE `app_data`.`complaints` (
  `id` varchar(8) NOT NULL,
  `user_id` bigint(20) unsigned DEFAULT NULL,
  `description` text NOT NULL,
  `category` varchar(20) DEFAULT NULL,
  `problem_type` varchar(100) DEFAULT NULL,
  `analysis_location` varchar(200) DEFAULT NULL,
  `location` varchar(200) NOT NULL DEFAULT '',
  `severity` tinyint(3) unsigned DEFAULT NULL,
  `urgency` varchar(12) DEFAULT NULL,
  `safety_risk` varchar(8) DEFAULT NULL,
  `affected_people` int(10) unsigned DEFAULT NULL,
  `department` varchar(40) DEFAULT NULL,
  `summary` varchar(500) DEFAULT NULL,
  `suggested_action` varchar(500) DEFAULT NULL,
  `priority_score` tinyint(3) unsigned DEFAULT NULL,
  `priority_level` varchar(8) DEFAULT NULL,
  `related_count` int(10) unsigned NOT NULL DEFAULT 0,
  `status` varchar(24) NOT NULL DEFAULT 'OPEN',
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  `updated_at` datetime NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp(),
  `analyzed_at` datetime DEFAULT NULL,
  `resolution_text` varchar(1000) DEFAULT NULL,
  `resolution_by` varchar(120) DEFAULT NULL,
  `resolution_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_complaints_user_created` (`user_id`,`created_at`),
  KEY `idx_complaints_status` (`status`),
  KEY `idx_complaints_category` (`category`),
  KEY `idx_complaints_department` (`department`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ---------------------------------------------------------------------------
-- app_data.complaint_comments — citizen comments on complaints
-- ---------------------------------------------------------------------------
CREATE TABLE `app_data`.`complaint_comments` (
  `id` bigint(20) unsigned NOT NULL AUTO_INCREMENT,
  `complaint_id` varchar(8) NOT NULL,
  `user_id` bigint(20) unsigned DEFAULT NULL,
  `body` text NOT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  PRIMARY KEY (`id`),
  KEY `idx_complaint_comments_complaint` (`complaint_id`,`created_at`),
  KEY `idx_complaint_comments_user` (`user_id`)
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ---------------------------------------------------------------------------
-- app_data.complaint_remarks — department remarks on complaints
-- ---------------------------------------------------------------------------
CREATE TABLE `app_data`.`complaint_remarks` (
  `id` bigint(20) unsigned NOT NULL AUTO_INCREMENT,
  `complaint_id` varchar(8) NOT NULL,
  `author_name` varchar(120) DEFAULT NULL,
  `body` text NOT NULL,
  `created_at` datetime NOT NULL DEFAULT current_timestamp(),
  PRIMARY KEY (`id`),
  KEY `idx_complaint_remarks_complaint` (`complaint_id`,`created_at`)
) ENGINE=InnoDB AUTO_INCREMENT=10 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ---------------------------------------------------------------------------
-- app_data.notification_reads — citizen read receipts for derived
-- notifications (per account + derived notification id)
-- ---------------------------------------------------------------------------
CREATE TABLE `app_data`.`notification_reads` (
  `account_id` bigint(20) unsigned NOT NULL,
  `account_role` varchar(24) NOT NULL,
  `notification_id` varchar(100) NOT NULL,
  `read_at` datetime NOT NULL DEFAULT current_timestamp(),
  PRIMARY KEY (`account_id`,`account_role`,`notification_id`),
  KEY `idx_notification_reads_account` (`account_id`,`account_role`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- ============================================================================
-- 03_constraints_and_indexes.sql — foreign keys + index inventory
-- ---------------------------------------------------------------------------
-- Run THIRD (after 02_create_tables.sql).
--
-- All secondary indexes (KEY / UNIQUE KEY) are created inline by
-- 02_create_tables.sql exactly as the live server defines them. The only
-- statements needed here are the FOREIGN KEY constraints, which 02
-- deliberately defers so that table-creation order never matters.
--
-- Foreign keys discovered on the live server (4 total):
--   1. staff_portal.staff_users.department
--        -> staff_portal.departments.code              (RESTRICT, in-db)
--   2. app_data.complaints.user_id
--        -> citizen_portal.citizen_users.id            (ON DELETE SET NULL,
--                                                       CROSS-DATABASE FK)
--   3. app_data.complaint_comments.complaint_id
--        -> app_data.complaints.id                     (ON DELETE CASCADE)
--   4. app_data.complaint_remarks.complaint_id
--        -> app_data.complaints.id                     (ON DELETE CASCADE)
--
-- Deliberately NO foreign keys (matches the live server):
--   staff_portal.auth_sessions.account_id,
--   staff_portal.password_reset_tokens.account_id,
--   app_data.notification_reads.account_id
--     -> these reference citizen_portal.citizen_users.id OR
--        staff_portal.staff_users.id depending on account_role
--        (polymorphic), so the relationship is enforced by the application,
--        not the schema. auth_sessions/password_reset_tokens rows are also
--        short-lived and removed by the app.
-- ============================================================================

SET NAMES utf8mb4;

-- 1. staff_users.department -> departments.code (each FK reuses the index of
--    the same name created by 02)
ALTER TABLE `staff_portal`.`staff_users`
  ADD CONSTRAINT `fk_staff_department`
  FOREIGN KEY (`department`) REFERENCES `staff_portal`.`departments` (`code`);

-- 2. complaints.user_id -> citizen_portal.citizen_users.id (CROSS-DATABASE)
ALTER TABLE `app_data`.`complaints`
  ADD CONSTRAINT `fk_complaints_citizen`
  FOREIGN KEY (`user_id`) REFERENCES `citizen_portal`.`citizen_users` (`id`)
  ON DELETE SET NULL;

-- 3. complaint_comments.complaint_id -> complaints.id
ALTER TABLE `app_data`.`complaint_comments`
  ADD CONSTRAINT `fk_comments_complaint`
  FOREIGN KEY (`complaint_id`) REFERENCES `app_data`.`complaints` (`id`)
  ON DELETE CASCADE;

-- 4. complaint_remarks.complaint_id -> complaints.id
ALTER TABLE `app_data`.`complaint_remarks`
  ADD CONSTRAINT `fk_remarks_complaint`
  FOREIGN KEY (`complaint_id`) REFERENCES `app_data`.`complaints` (`id`)
  ON DELETE CASCADE;

-- ============================================================================
-- Index inventory (for reference — created by 02, listed here for review)
-- ============================================================================
-- citizen_portal.citizen_users
--   PRIMARY (id) · UNIQUE uq_citizen_email (email) · UNIQUE uq_citizen_mobile (mobile)
--   · idx_citizen_status (status)
-- staff_portal.departments
--   PRIMARY (code)
-- staff_portal.staff_users
--   PRIMARY (id) · UNIQUE uq_staff_email (email) · UNIQUE uq_staff_mobile (mobile)
--   · idx_staff_role (role) · fk_staff_department (department) [FK index]
-- staff_portal.auth_sessions
--   PRIMARY (id) · UNIQUE uq_session_token (token_hash)
--   · idx_session_account (account_id, account_role) · idx_session_expires (expires_at)
-- staff_portal.password_reset_tokens
--   PRIMARY (id) · UNIQUE uq_reset_token (token_hash)
--   · idx_reset_account (account_id, account_role)
-- staff_portal.demo_password_overrides
--   PRIMARY (id) · UNIQUE uq_override_email (account_email)
-- app_data.complaints
--   PRIMARY (id) · idx_complaints_user_created (user_id, created_at)
--   · idx_complaints_status (status) · idx_complaints_category (category)
--   · idx_complaints_department (department)
-- app_data.complaint_comments
--   PRIMARY (id) · idx_complaint_comments_complaint (complaint_id, created_at)
--   · idx_complaint_comments_user (user_id)
-- app_data.complaint_remarks
--   PRIMARY (id) · idx_complaint_remarks_complaint (complaint_id, created_at)
-- app_data.notification_reads
--   PRIMARY (account_id, account_role, notification_id)
--   · idx_notification_reads_account (account_id, account_role)

-- ============================================================================
-- 04_triggers_and_procedures.sql
-- ---------------------------------------------------------------------------
-- Run FOURTH (optional — file is intentionally near-empty).
--
-- VERIFIED on the live server (2026-10-04): the application databases
-- citizen_portal, staff_portal, app_data (and the legacy public_complaint)
-- contain NO triggers, NO stored procedures, NO stored functions, NO views
-- and NO scheduled events. All logic lives in the Java backend
-- (Spring Boot, spring.jpa.hibernate.ddl-auto=none — the database schema is
-- owned by these SQL scripts).
--
-- Verification queries used (return zero rows on the live server):
--
--   SELECT TRIGGER_SCHEMA, TRIGGER_NAME
--     FROM information_schema.TRIGGERS
--    WHERE TRIGGER_SCHEMA IN ('citizen_portal','staff_portal','app_data','public_complaint');
--
--   SELECT ROUTINE_SCHEMA, ROUTINE_NAME, ROUTINE_TYPE
--     FROM information_schema.ROUTINES
--    WHERE ROUTINE_SCHEMA IN ('citizen_portal','staff_portal','app_data','public_complaint');
--
--   SELECT TABLE_SCHEMA, TABLE_NAME
--     FROM information_schema.VIEWS
--    WHERE TABLE_SCHEMA IN ('citizen_portal','staff_portal','app_data','public_complaint');
--
--   SELECT EVENT_SCHEMA, EVENT_NAME
--     FROM information_schema.EVENTS
--    WHERE EVENT_SCHEMA IN ('citizen_portal','staff_portal','app_data','public_complaint');
--
-- Nothing to create — file kept so the execution order is complete and the
-- absence of server-side logic is explicitly documented.
-- ============================================================================
-- (no statements)

-- ============================================================================
-- 05_initial_data.sql — reference + development sample data (42 rows)
-- Exported verbatim from the live server 2026-10-04. Excludes sensitive
-- runtime tables (auth_sessions, password_reset_tokens,
-- demo_password_overrides, notification_reads). Demo credentials:
--   citizens Citizen@123 · officers Officer@123 · admin Admin@123
--   (PBKDF2 hashes only; development accounts documented in
--    database/DEMO_ACCOUNTS.md — do NOT use in production)
-- ============================================================================

SET NAMES utf8mb4;

-- 1. Departments (required reference/lookup data — FK target)

INSERT INTO staff_portal.departments (code, display_name, description) VALUES ('DRAINAGE_DEPARTMENT', 'Drainage & Storm Water', 'Choked drains, waterlogging and storm water overflow.');
INSERT INTO staff_portal.departments (code, display_name, description) VALUES ('ELECTRICAL_DEPARTMENT', 'Electricity & Street Lighting', 'Streetlights, exposed cabling and public electrical fixtures.');
INSERT INTO staff_portal.departments (code, display_name, description) VALUES ('GENERAL_ADMINISTRATION', 'General Administration', 'Issues outside the scope of a specialized department.');
INSERT INTO staff_portal.departments (code, display_name, description) VALUES ('PARK_DEPARTMENT', 'Parks & Recreation', 'Park upkeep, benches, play equipment and green spaces.');
INSERT INTO staff_portal.departments (code, display_name, description) VALUES ('PUBLIC_SAFETY_DEPARTMENT', 'Public Safety', 'Unsafe structures, hazards and public safety risks.');
INSERT INTO staff_portal.departments (code, display_name, description) VALUES ('ROAD_DEPARTMENT', 'Road & Infrastructure', 'Potholes, damaged carriageways, footpaths and road safety works.');
INSERT INTO staff_portal.departments (code, display_name, description) VALUES ('TRAFFIC_DEPARTMENT', 'Traffic Management', 'Signage, signals, unmarked speed breakers and road furniture.');
INSERT INTO staff_portal.departments (code, display_name, description) VALUES ('WASTE_DEPARTMENT', 'Waste Management', 'Garbage collection, littering and public bin maintenance.');
INSERT INTO staff_portal.departments (code, display_name, description) VALUES ('WATER_DEPARTMENT', 'Water & Sewerage', 'Pipeline leaks, supply interruptions and water quality issues.');

-- 2. Citizen demo accounts (development-only, documented in database/DEMO_ACCOUNTS.md)

INSERT INTO citizen_portal.citizen_users (id, full_name, email, mobile, password_hash, role, status, ward, created_at, updated_at) VALUES (1, 'Arjun Mehta', 'arjun.mehta@example.com', '9820011234', 'ABv8guZofEZDSqKxh4MXJA==$JbsbiHX4t8DqCe4QSuG8yGje/0YoUReh1fI1QpQqoGA=', 'CITIZEN', 'ACTIVE', 'Ward 4 - Shivaji Nagar', '2026-09-19 10:15:00', '2026-10-04 09:54:06');
INSERT INTO citizen_portal.citizen_users (id, full_name, email, mobile, password_hash, role, status, ward, created_at, updated_at) VALUES (2, 'Priya Nair', 'priya.nair@example.com', '9845522331', '8PDerHrejlHlEcEUcCbMFA==$GGc5AEvC3sHen9dqNACIkz1cnSkK7YsoQOITU6KA1/U=', 'CITIZEN', 'ACTIVE', 'Ward 7 - Model Colony', '2026-09-20 18:42:00', '2026-09-20 18:42:00');
INSERT INTO citizen_portal.citizen_users (id, full_name, email, mobile, password_hash, role, status, ward, created_at, updated_at) VALUES (3, 'Rohan Deshpande', 'rohan.deshpande@example.com', '9730115426', 'V/CBAoGujka4IyQ28JgqVw==$YiGSxmfdWNPVvCzPUzfkpcSKxCrBb5Pfk4POfwUMH7g=', 'CITIZEN', 'ACTIVE', 'Ward 2 - Market Road', '2026-09-21 09:05:00', '2026-09-21 09:05:00');
INSERT INTO citizen_portal.citizen_users (id, full_name, email, mobile, password_hash, role, status, ward, created_at, updated_at) VALUES (4, 'Meera Joshi', 'meera.joshi@example.com', '9764437890', 'voWO/Lmwqk8X9cMl+VjqXQ==$rnOjwZwXXYdvoHensWVwmWMT5Rz4AdVBZkeJz0UwlgM=', 'CITIZEN', 'ACTIVE', 'Ward 9 - Sector 4', '2026-09-22 20:31:00', '2026-09-22 20:31:00');

-- 3. Officer + admin demo accounts (development-only)

INSERT INTO staff_portal.staff_users (id, full_name, email, mobile, password_hash, role, department, status, designation, created_at, updated_at) VALUES (1, 'S. Verma', 's.verma@portal.example.com', '9900112233', 'xOcQVW5b8TIOD+Yce9C+DQ==$mtwLhL8ckZRfpc5ZHdNn6UZAu2goGS5EgyjQHkd+w3Y=', 'ADMIN', NULL, 'ACTIVE', 'Municipal Commissioner', '2026-09-15 09:00:00', '2026-10-02 12:23:55');
INSERT INTO staff_portal.staff_users (id, full_name, email, mobile, password_hash, role, department, status, designation, created_at, updated_at) VALUES (2, 'K. Sharma', 'k.sharma@roaddept.example.com', '9811022445', 'RII8l+1LkztEc97V2WHHYw==$KX6fIpl32HdeN+Vr7/Dejm0+/KN3KXBbKyYMCIqQj08=', 'OFFICER', 'ROAD_DEPARTMENT', 'ACTIVE', 'Junior Engineer', '2026-09-15 09:05:00', '2026-10-04 09:54:08');
INSERT INTO staff_portal.staff_users (id, full_name, email, mobile, password_hash, role, department, status, designation, created_at, updated_at) VALUES (3, 'R. Menon', 'r.menon@waterdept.example.com', '9812345678', 'j4vRI1U18l6Wc1ltIrkHuQ==$QO0VdpvU1Qt5MnM6LGRGFuA8aszdLBXUZrqfWDBfC+0=', 'OFFICER', 'WATER_DEPARTMENT', 'ACTIVE', 'Section Officer', '2026-09-15 09:10:00', '2026-10-01 19:03:43');
INSERT INTO staff_portal.staff_users (id, full_name, email, mobile, password_hash, role, department, status, designation, created_at, updated_at) VALUES (4, 'P. Iyer', 'p.iyer@electricaldept.example.com', '9822033551', 'uCif7fluMRt10YjmrVXRBw==$5G+H4/KM3jW98bge8QvG+ivtdD4oo1vcORNJwpiWWbc=', 'OFFICER', 'ELECTRICAL_DEPARTMENT', 'ACTIVE', 'Lines Supervisor', '2026-09-15 09:15:00', '2026-09-15 09:15:00');
INSERT INTO staff_portal.staff_users (id, full_name, email, mobile, password_hash, role, department, status, designation, created_at, updated_at) VALUES (5, 'D. Kaur', 'd.kaur@wastedept.example.com', '9834044662', '7VUuB+hW6WXYM/ix88qtcw==$7xH1tGzD8YGshhPAtUypFx5jY2SyufaANu4VWhElGLU=', 'OFFICER', 'WASTE_DEPARTMENT', 'ACTIVE', 'Sanitation Inspector', '2026-09-15 09:20:00', '2026-09-15 09:20:00');

-- 4. Development sample complaints (CMP-0001..CMP-0011, every lifecycle status)

INSERT INTO app_data.complaints (id, user_id, description, category, problem_type, analysis_location, location, severity, urgency, safety_risk, affected_people, department, summary, suggested_action, priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at, resolution_text, resolution_by, resolution_at) VALUES ('CMP-0001', 1, 'A large pothole has opened on the main road near the Shivaji Nagar bus stop. It is nearly a foot wide and fills with water whenever it rains, making it hard for two-wheelers to pass safely during evening traffic.', 'ROAD', 'POTHOLE', 'Shivaji Nagar Bus Stop', 'Shivaji Nagar Main Road, Ward 4', 8, 'HIGH', 'HIGH', 150, 'ROAD_DEPARTMENT', 'Deep pothole on the main road near the bus stop posing a traffic safety risk.', 'Cordon off the stretch and schedule asphalt repair within 48 hours.', 76, 'HIGH', 1, 'ASSIGNED', '2026-09-25 08:40:00', '2026-10-01 15:37:28', '2026-09-25 08:41:00', NULL, NULL, NULL);
INSERT INTO app_data.complaints (id, user_id, description, category, problem_type, analysis_location, location, severity, urgency, safety_risk, affected_people, department, summary, suggested_action, priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at, resolution_text, resolution_by, resolution_at) VALUES ('CMP-0002', 2, 'Water is leaking continuously from a joint in the pipeline outside Model Colony gate number 2. The leakage has been running for two days and the footpath has started to erode.', 'WATER', 'PIPELINE_LEAK', 'Model Colony Gate 2', 'Model Colony, Ward 7', 6, 'MEDIUM', 'MEDIUM', 80, 'WATER_DEPARTMENT', 'Continuous pipeline leakage eroding the footpath outside Model Colony gate 2.', 'Dispatch the repair crew to replace the leaking joint and restore the footpath.', 58, 'MEDIUM', 0, 'RESOLVED', '2026-09-22 09:10:00', '2026-09-26 16:45:00', '2026-09-22 09:11:00', 'Leaking joint replaced and the eroded footpath section re-concreted. Supply pressure verified normal after the repair.', 'R. Menon', '2026-09-26 16:45:00');
INSERT INTO app_data.complaints (id, user_id, description, category, problem_type, analysis_location, location, severity, urgency, safety_risk, affected_people, department, summary, suggested_action, priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at, resolution_text, resolution_by, resolution_at) VALUES ('CMP-0003', 4, 'The streetlight poles along Sector 4 market lane have been off for the past week. The entire stretch goes dark after 7 pm and shopkeepers have reported chain-snatching incidents near the pharmacy.', 'STREETLIGHT', 'STREETLIGHT_OUTAGE', 'Sector 4 Market Lane', 'Sector 4 Market Lane, Ward 9', 7, 'HIGH', 'MEDIUM', 200, 'ELECTRICAL_DEPARTMENT', 'Streetlight outage along the market lane creating a night-time safety risk.', 'Inspect the feeder line and replace the failed lamps along the stretch.', 71, 'HIGH', 0, 'UNDER_REVIEW', '2026-09-26 19:05:00', '2026-09-27 10:15:00', '2026-09-26 19:06:00', NULL, NULL, NULL);
INSERT INTO app_data.complaints (id, user_id, description, category, problem_type, analysis_location, location, severity, urgency, safety_risk, affected_people, department, summary, suggested_action, priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at, resolution_text, resolution_by, resolution_at) VALUES ('CMP-0004', 3, 'The public garbage bins near the Market Road vegetable mandi have not been emptied for four days. Waste has spilled onto the footpath and stray cattle are scattering it across the junction every morning.', 'WASTE', 'GARBAGE_NOT_COLLECTED', 'Market Road Vegetable Mandi', 'Market Road, Ward 2', 6, 'MEDIUM', 'MEDIUM', 120, 'WASTE_DEPARTMENT', 'Missed garbage collection at the mandi causing overflow and litter on the junction.', 'Deploy an additional collection trip and clear the spilled waste.', 62, 'MEDIUM', 0, 'ASSIGNED', '2026-09-27 07:55:00', '2026-09-28 09:30:00', '2026-09-27 07:56:00', NULL, NULL, NULL);
INSERT INTO app_data.complaints (id, user_id, description, category, problem_type, analysis_location, location, severity, urgency, safety_risk, affected_people, department, summary, suggested_action, priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at, resolution_text, resolution_by, resolution_at) VALUES ('CMP-0005', 1, 'The storm water drain on the road leading to Shivaji Nagar school is completely choked with construction debris. Rainwater is spilling onto the road and into the school gate during every shower.', 'DRAINAGE', 'DRAINED_CHOKED', 'Shivaji Nagar School Approach Road', 'Shivaji Nagar, Ward 4', 7, 'HIGH', 'MEDIUM', 180, 'DRAINAGE_DEPARTMENT', 'Choked storm water drain flooding the school approach road during rain.', 'De-silt the drain and remove construction debris from the catchment pit.', 73, 'HIGH', 1, 'ANALYZED', '2026-09-27 17:25:00', '2026-09-27 17:26:00', '2026-09-27 17:26:00', NULL, NULL, NULL);
INSERT INTO app_data.complaints (id, user_id, description, category, problem_type, analysis_location, location, severity, urgency, safety_risk, affected_people, department, summary, suggested_action, priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at, resolution_text, resolution_by, resolution_at) VALUES ('CMP-0006', 2, 'The public drinking water tap near the Model Colony park wall has been dripping continuously for over a week. The water is being wasted around the clock and the pavement below has turned slippery.', 'WATER', 'TAP_LEAK', 'Model Colony Park Wall', 'Model Colony, Ward 7', 3, 'LOW', 'LOW', 25, 'WATER_DEPARTMENT', 'Dripping public tap wasting water near the colony park wall.', 'Replace the tap washer and check the valve seat for wear.', 28, 'LOW', 0, 'ANALYZED', '2026-09-28 08:20:00', '2026-09-28 08:21:00', '2026-09-28 08:21:00', NULL, NULL, NULL);
INSERT INTO app_data.complaints (id, user_id, description, category, problem_type, analysis_location, location, severity, urgency, safety_risk, affected_people, department, summary, suggested_action, priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at, resolution_text, resolution_by, resolution_at) VALUES ('CMP-0007', 3, 'The speed breaker near the Market Road school entrance has lost its paint and markings, and vehicles speed over it without slowing down. Children crossing in the morning are at risk.', 'TRAFFIC', 'UNMARKED_SPEED_BREAKER', 'Market Road School Entrance', 'Market Road, Ward 2', 6, 'MEDIUM', 'MEDIUM', 100, 'TRAFFIC_DEPARTMENT', 'Unmarked speed breaker near the school entrance failing to slow traffic.', 'Repaint and add reflective markings; consider a speed table redesign.', 54, 'MEDIUM', 1, 'REJECTED', '2026-09-28 12:40:00', '2026-09-29 10:05:00', '2026-09-28 12:41:00', NULL, NULL, NULL);
INSERT INTO app_data.complaints (id, user_id, description, category, problem_type, analysis_location, location, severity, urgency, safety_risk, affected_people, department, summary, suggested_action, priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at, resolution_text, resolution_by, resolution_at) VALUES ('CMP-0008', 4, 'The construction hoarding around the dug-up footpath in Sector 4 has become unstable and is tilting over the walkway. Pedestrians, especially school children, pass under it every day.', 'PUBLIC_SAFETY', 'UNSAFE_HOARDING', 'Sector 4 Footpath Worksite', 'Sector 4, Ward 9', 9, 'CRITICAL', 'HIGH', 300, 'PUBLIC_SAFETY_DEPARTMENT', 'Unstable construction hoarding overhanging the Sector 4 footpath.', 'Emergency stabilization of the hoarding and immediate pedestrian diversion.', 91, 'CRITICAL', 0, 'CLOSED', '2026-09-23 14:10:00', '2026-09-29 09:50:00', '2026-09-23 14:11:00', 'Hoarding braces reinforced and the site handed back to the contractor with a safety notice issued. Footpath reopened after inspection.', 'S. Verma', '2026-09-29 09:50:00');
INSERT INTO app_data.complaints (id, user_id, description, category, problem_type, analysis_location, location, severity, urgency, safety_risk, affected_people, department, summary, suggested_action, priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at, resolution_text, resolution_by, resolution_at) VALUES ('CMP-0009', 2, 'Two benches in the Model Colony park near the children play area have broken slats and one has an exposed nail. Families have stopped using that corner of the park.', NULL, NULL, NULL, 'Model Colony Park, Ward 7', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 0, 'OPEN', '2026-09-29 08:15:00', '2026-09-29 08:15:00', NULL, NULL, NULL, NULL);
INSERT INTO app_data.complaints (id, user_id, description, category, problem_type, analysis_location, location, severity, urgency, safety_risk, affected_people, department, summary, suggested_action, priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at, resolution_text, resolution_by, resolution_at) VALUES ('CMP-0010', 2, 'The streetlight near the community park has been out for three nights. The stretch is completely dark after 7pm and residents feel unsafe walking home.', 'STREETLIGHT', 'BROKEN_LIGHT', 'Park Road', 'Model Town, Phase 2 near community park', 5, 'MEDIUM', 'MEDIUM', 30, 'ELECTRICAL_DEPARTMENT', 'Streetlight not working, leaving the road dark at night.', 'Repair the streetlight fixture.', 35, 'LOW', 0, 'ANALYZED', '2026-09-30 18:44:23', '2026-09-30 18:44:23', '2026-09-30 18:44:23', NULL, NULL, NULL);
INSERT INTO app_data.complaints (id, user_id, description, category, problem_type, analysis_location, location, severity, urgency, safety_risk, affected_people, department, summary, suggested_action, priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at, resolution_text, resolution_by, resolution_at) VALUES ('CMP-0011', 2, 'The municipal garbage bin at the sector 7 market has not been emptied for four days. Waste is spilling onto the footpath and attracting stray animals.', 'WASTE', 'UNCOLLECTED_GARBAGE', 'Market Street', 'Sector 7 Market, near bus stand', 6, 'MEDIUM', 'MEDIUM', 80, 'WASTE_DEPARTMENT', 'Garbage not collected for several days.', 'Schedule waste collection for the area.', 43, 'MEDIUM', 1, 'IN_PROGRESS', '2026-10-01 16:50:48', '2026-10-01 16:59:45', '2026-10-01 16:50:48', NULL, NULL, NULL);

-- 5. Sample citizen comments

INSERT INTO app_data.complaint_comments (id, complaint_id, user_id, body, created_at) VALUES (1, 'CMP-0001', 1, 'The pothole gets worse every evening when trucks take this route. Two school autos have already skidded near it this week.', '2026-09-25 19:30:00');
INSERT INTO app_data.complaint_comments (id, complaint_id, user_id, body, created_at) VALUES (2, 'CMP-0001', 1, 'Thank you for the site inspection. Requesting a timeline for the asphalt work.', '2026-09-28 18:05:00');
INSERT INTO app_data.complaint_comments (id, complaint_id, user_id, body, created_at) VALUES (3, 'CMP-0002', 2, 'Water supply is normal again and the footpath has been re-laid. Thank you for the quick repair.', '2026-09-26 20:15:00');
INSERT INTO app_data.complaint_comments (id, complaint_id, user_id, body, created_at) VALUES (4, 'CMP-0010', 2, 'Additional detail: the pole number is MT-114, near the park gate.', '2026-09-30 18:45:22');
INSERT INTO app_data.complaint_comments (id, complaint_id, user_id, body, created_at) VALUES (5, 'CMP-0011', 2, 'Bin number is WM-77, next to the vegetable vendors.', '2026-10-01 16:57:11');

-- 6. Sample department remarks

INSERT INTO app_data.complaint_remarks (id, complaint_id, author_name, body, created_at) VALUES (1, 'CMP-0001', 'K. Sharma - Road Department', 'Site inspection completed. The damaged section has been marked for repair and the asphalt work order has been raised with the maintenance team.', '2026-09-26 11:40:00');
INSERT INTO app_data.complaint_remarks (id, complaint_id, author_name, body, created_at) VALUES (2, 'CMP-0002', 'R. Menon - Water Department', 'Leak isolated and the repair crew scheduled for the next morning slot.', '2026-09-23 10:20:00');
INSERT INTO app_data.complaint_remarks (id, complaint_id, author_name, body, created_at) VALUES (3, 'CMP-0002', 'R. Menon - Water Department', 'Joint replaced and supply pressure verified. Marking the complaint resolved.', '2026-09-26 16:40:00');
INSERT INTO app_data.complaint_remarks (id, complaint_id, author_name, body, created_at) VALUES (4, 'CMP-0003', 'P. Iyer - Electrical Department', 'Feeder inspection is scheduled. Awaiting the lamp stock indent approval.', '2026-09-27 10:15:00');
INSERT INTO app_data.complaint_remarks (id, complaint_id, author_name, body, created_at) VALUES (5, 'CMP-0004', 'D. Kaur - Waste Department', 'Missed trips traced to the vehicle breakdown on 26 Sep. An additional collection trip has been arranged.', '2026-09-28 09:30:00');
INSERT INTO app_data.complaint_remarks (id, complaint_id, author_name, body, created_at) VALUES (6, 'CMP-0007', 'S. Verma - General Administration', 'Rejected after field verification: the speed breaker lies on a private society road handed over to the builder, outside municipal maintenance jurisdiction. The complainant has been advised to approach the society office.', '2026-09-29 10:05:00');
INSERT INTO app_data.complaint_remarks (id, complaint_id, author_name, body, created_at) VALUES (7, 'CMP-0001', 'K. Sharma · ROAD_DEPARTMENT', 'Regression sweep: site visit scheduled for Tuesday; contractor notified.', '2026-09-30 18:24:43');
INSERT INTO app_data.complaint_remarks (id, complaint_id, author_name, body, created_at) VALUES (8, 'CMP-0011', 'D. Kaur', 'Collection truck dispatched for pickup this evening.', '2026-10-01 16:59:45');
