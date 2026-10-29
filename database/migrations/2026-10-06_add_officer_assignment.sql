-- ============================================================================
-- Migration: officer assignment on complaints
-- ============================================================================
-- The admin workflow assigns a complaint to a department, and originally the
-- department was the finest granularity the schema could express. The complete
-- Citizen -> Admin -> Officer workflow also assigns a *specific* officer, so
-- the register needs somewhere to store that choice. This migration adds
-- exactly that and nothing else:
--
--   assigned_officer_id   -> staff_portal.staff_users.id (cross-schema pointer,
--                            no FK: the two schemas cannot reference each other,
--                            the same rule auth_sessions.account_id follows)
--   assigned_officer_name -> denormalized display name, like
--                            complaint_remarks.author_name / resolution_by
--   assigned_at           -> when the assignment was made
--
-- The equivalent DDL is already part of database/schema_setup.sql, which stays
-- the authoritative script for fresh installs; this file exists so an already
-- populated database can be upgraded in place without dropping data.
--
-- MariaDB 10.4 does not support "ADD COLUMN IF NOT EXISTS", so the procedure
-- below checks information_schema first; re-running the script is therefore
-- safe. Apply with:
--   mysql -u root < database/migrations/2026-10-06_add_officer_assignment.sql
-- ============================================================================

USE app_data;

DROP PROCEDURE IF EXISTS pc_add_officer_assignment_columns;

DELIMITER //
CREATE PROCEDURE pc_add_officer_assignment_columns()
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = 'app_data'
                      AND TABLE_NAME = 'complaints'
                      AND COLUMN_NAME = 'assigned_officer_id') THEN
        ALTER TABLE app_data.complaints
            ADD COLUMN assigned_officer_id BIGINT UNSIGNED DEFAULT NULL
                AFTER status,
            ADD COLUMN assigned_officer_name VARCHAR(100) DEFAULT NULL
                AFTER assigned_officer_id,
            ADD COLUMN assigned_at DATETIME DEFAULT NULL
                AFTER assigned_officer_name;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA = 'app_data'
                      AND TABLE_NAME = 'complaints'
                      AND INDEX_NAME = 'idx_complaints_assigned_officer') THEN
        ALTER TABLE app_data.complaints
            ADD KEY idx_complaints_assigned_officer (assigned_officer_id);
    END IF;
END //
DELIMITER ;

CALL pc_add_officer_assignment_columns();
DROP PROCEDURE pc_add_officer_assignment_columns;
