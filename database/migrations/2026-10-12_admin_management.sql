-- ============================================================================
-- Migration: admin department management (department status)
-- ============================================================================
-- The Super Admin portal could previously only *display* the department
-- directory; there was no way to add a department or to retire one that is no
-- longer in use, because staff_portal.departments had no mutable state beyond
-- its display fields.
--
-- This migration adds exactly one column:
--
--   status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'   -- ACTIVE | INACTIVE
--
-- Deactivation is used instead of deletion so that every historical reference
-- keeps resolving: staff_users.department has a foreign key to
-- departments.code, and complaints.department stores the same token. Removing a
-- row would break those references, so the API never deletes department rows.
--
-- The equivalent DDL is already part of database/schema_setup.sql, which stays
-- the authoritative script for fresh installs; this file exists so an already
-- populated database can be upgraded in place without dropping data.
--
-- MariaDB 10.4 does not support "ADD COLUMN IF NOT EXISTS", so the procedure
-- below checks information_schema first; re-running the script is therefore
-- safe. Apply with:
--   mysql -u root < database/migrations/2026-10-12_admin_management.sql
-- ============================================================================

USE staff_portal;

DROP PROCEDURE IF EXISTS pc_add_department_status;

DELIMITER //
CREATE PROCEDURE pc_add_department_status()
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = 'staff_portal'
                      AND TABLE_NAME = 'departments'
                      AND COLUMN_NAME = 'status') THEN
        ALTER TABLE staff_portal.departments
            ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'
                AFTER description;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA = 'staff_portal'
                      AND TABLE_NAME = 'departments'
                      AND INDEX_NAME = 'idx_departments_status') THEN
        ALTER TABLE staff_portal.departments
            ADD KEY idx_departments_status (status);
    END IF;
END //
DELIMITER ;

CALL pc_add_department_status();
DROP PROCEDURE pc_add_department_status;
