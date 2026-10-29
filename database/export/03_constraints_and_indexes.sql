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
--   · idx_complaints_assigned_officer (assigned_officer_id)
-- app_data.complaint_comments
--   PRIMARY (id) · idx_complaint_comments_complaint (complaint_id, created_at)
--   · idx_complaint_comments_user (user_id)
-- app_data.complaint_remarks
--   PRIMARY (id) · idx_complaint_remarks_complaint (complaint_id, created_at)
-- app_data.notification_reads
--   PRIMARY (account_id, account_role, notification_id)
--   · idx_notification_reads_account (account_id, account_role)
