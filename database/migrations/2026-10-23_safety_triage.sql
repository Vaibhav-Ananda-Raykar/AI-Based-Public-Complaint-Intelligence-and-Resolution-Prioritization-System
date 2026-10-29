-- ============================================================================
-- Migration: deterministic safety triage and separate review reason
-- ============================================================================
-- A complaint about a bridge close to collapse was stored as OTHER / LOW with
-- the generic mock-provider summary "Complaint recorded; details require manual
-- review." because nothing checked the citizen's text independently of the AI.
--
-- The code fix adds two pieces of data that must survive restarts and remain
-- distinct from the AI's own classification:
--
--   complaints.safety_override
--       NULL                       ordinary AI classification
--       STRUCTURAL_COLLAPSE        SafetyTriage confirmed collapse risk
--       ELECTRICAL_HAZARD          SafetyTriage confirmed live-conductor danger
--
--     A confirmed marker floors the priority at CRITICAL (score >= 90) in
--     RuleBasedPriority, including when the issue priority is recalculated from
--     its persisted reports. Keeping it in its own column means operators can
--     see WHY a report is critical without mistaking the floor for the AI's
--     own severity/safety judgement.
--
--   complaints.review_reason
--       Why a human must review the report (AI timeout/malformed/contradictory
--       response, or uncertain structural damage). It is displayed separately
--       from the complaint heading and the workflow status; the citizen's
--       description and the AI summary are never replaced by it.
--
-- Additive only: no column is dropped, renamed or rewritten and no existing row
-- is modified. Re-running the script is safe (information_schema guards).
--
-- Apply with:
--   mysql -u root < database/migrations/2026-10-23_safety_triage.sql
-- ============================================================================

CREATE DATABASE IF NOT EXISTS app_data CHARACTER SET utf8mb4;

USE app_data;

DROP PROCEDURE IF EXISTS pc_add_safety_triage_columns;

DELIMITER //
CREATE PROCEDURE pc_add_safety_triage_columns()
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = 'app_data'
                      AND TABLE_NAME = 'complaints'
                      AND COLUMN_NAME = 'safety_override') THEN
        ALTER TABLE app_data.complaints
            ADD COLUMN safety_override VARCHAR(32) DEFAULT NULL
            AFTER suggested_action;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = 'app_data'
                      AND TABLE_NAME = 'complaints'
                      AND COLUMN_NAME = 'review_reason') THEN
        ALTER TABLE app_data.complaints
            ADD COLUMN review_reason VARCHAR(300) DEFAULT NULL
            AFTER status;
    END IF;
END //
DELIMITER ;

CALL pc_add_safety_triage_columns();
DROP PROCEDURE pc_add_safety_triage_columns;
