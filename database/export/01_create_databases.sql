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
