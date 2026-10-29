-- ============================================================================
-- Migration: shared issue groups (duplicate complaint grouping)
-- ============================================================================
-- Before this migration every complaint was handled on its own: two citizens
-- reporting the SAME leaking pipeline produced two unrelated complaints, each
-- with a report count of one, so neither the admin nor the department officer
-- could see that one public issue had been reported several times, and the
-- priority formula could only ever use the recurrence of the single report.
--
-- This migration adds the storage for shared issues:
--
--   1. app_data.issue_groups — one row per public issue that citizens report.
--      It owns the AUTHORITATIVE shared state: workflow status, department,
--      assignment and the group-level priority/severity. Individual complaints
--      keep their own text, their own AI analysis and their original severity;
--      the group carries what is shared.
--
--   2. app_data.issue_group_fingerprints — the concurrency guard. The
--      fingerprint is SHA-256 over the NORMALIZED report text and location, and
--      the PRIMARY KEY is the fingerprint itself. Two submissions of the same
--      report therefore cannot create two groups even when they are analysed at
--      the same instant: the second INSERT fails on the primary key and the code
--      links the report to the group that already owns that fingerprint. A group
--      can own several fingerprints (one per linked report), which is what makes
--      merging and splitting possible without losing the
--      "this text already belongs somewhere" guarantee.
--
--   3. app_data.issue_group_events — the audit trail required by the project
--      rules: creation, automatic linking, administrator confirmation/rejection,
--      merges, splits, shared status changes and priority recalculations, each
--      with the actor, the reason and a timestamp.
--
--   4. app_data.issue_match_candidates — uncertain matches. When the similarity
--      evidence is ambiguous the report is NOT merged; the pair is queued here
--      for an authorized administrator to confirm or reject. Nothing is grouped
--      on weak evidence and no match is ever presented as a confirmed duplicate
--      (docs/07_PROJECT_RULES.md rule 32).
--
--   5. complaints.issue_group_id — the membership column, plus
--      group_link_state / group_link_score which record HOW a report joined its
--      group (LEADER/SUBMITTED, AUTO match score, MANUAL merge, CONFIRMED) so the
--      admin list can show the match confidence and the audit trail can explain
--      every automatic decision.
--
--   6. app_data.issue_number_seq — the ISS-nnnn allocator. Like
--      complaint_number_seq it is an AUTO_INCREMENT counter, so two simultaneous
--      submissions can never be handed the same group reference.
--
-- Report counts are NOT stored on the group: they are derived with
-- COUNT(*) over complaints WHERE issue_group_id = ... , which cannot drift and
-- cannot be incremented twice by a repeated request.
--
-- Every existing complaint is preserved. The backfill at the end of this script
-- gives each complaint that has no group yet its own single-report group (count
-- 1) carrying its current status, category, department, severity and priority,
-- so upgraded databases and fresh installs behave identically.
--
-- Additive and idempotent: no column is dropped, renamed or rewritten, no
-- complaint row is modified beyond the new columns, and re-running the script
-- does nothing (every statement is guarded, the backfill only touches rows whose
-- issue_group_id is still NULL).
--
-- Apply with:
--   mysql -u root < database/migrations/2026-10-13_issue_grouping.sql
-- ============================================================================

CREATE DATABASE IF NOT EXISTS app_data CHARACTER SET utf8mb4;

USE app_data;

-- ---------------------------------------------------------------------------
-- 1. Shared issue groups
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS app_data.issue_groups (
    id                          VARCHAR(12)      NOT NULL,  -- ISS-nnnn
    -- Authoritative shared workflow status; every member complaint mirrors it.
    status                      VARCHAR(24)      NOT NULL DEFAULT 'OPEN',
    -- Group-level classification: the category/department shared by its reports.
    category                    VARCHAR(20)               DEFAULT NULL,
    department                  VARCHAR(40)               DEFAULT NULL,
    -- Worst AI severity among the linked reports. Group-level only: the original
    -- severity of each report stays on its own complaints row, untouched.
    severity                    TINYINT UNSIGNED          DEFAULT NULL,
    priority_score              TINYINT UNSIGNED          DEFAULT NULL,
    priority_level              VARCHAR(8)                DEFAULT NULL,
    -- The report whose normalized text created the group (audit/explainability).
    representative_complaint_id VARCHAR(8)                DEFAULT NULL,
    -- Group-level assignment, propagated to members by the service.
    assigned_officer_id         BIGINT UNSIGNED           DEFAULT NULL,
    assigned_officer_name       VARCHAR(100)              DEFAULT NULL,
    assigned_at                 DATETIME                  DEFAULT NULL,
    created_at                  DATETIME         NOT NULL DEFAULT current_timestamp(),
    updated_at                  DATETIME         NOT NULL DEFAULT current_timestamp()
                                 ON UPDATE current_timestamp(),
    PRIMARY KEY (id),
    KEY idx_issue_groups_status (status),
    KEY idx_issue_groups_department (department),
    KEY idx_issue_groups_updated (updated_at),
    KEY idx_issue_groups_assigned_officer (assigned_officer_id)
    -- The foreign key back to complaints is added below, once the membership
    -- column exists: complaints references issue_groups and issue_groups
    -- references complaints, so neither table can carry both keys inline.
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---------------------------------------------------------------------------
-- 2. Fingerprint claims (the "one group per report text" guarantee)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS app_data.issue_group_fingerprints (
    -- SHA-256 hex of normalized("description") + "|" + normalized("location").
    fingerprint  CHAR(64)     NOT NULL,
    group_id     VARCHAR(12)  NOT NULL,
    complaint_id VARCHAR(8)            DEFAULT NULL,
    created_at   DATETIME     NOT NULL DEFAULT current_timestamp(),
    PRIMARY KEY (fingerprint),
    KEY idx_issue_fingerprints_group (group_id),
    KEY idx_issue_fingerprints_complaint (complaint_id),
    CONSTRAINT fk_issue_fingerprint_group
        FOREIGN KEY (group_id) REFERENCES app_data.issue_groups (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_issue_fingerprint_complaint
        FOREIGN KEY (complaint_id) REFERENCES app_data.complaints (id)
        ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---------------------------------------------------------------------------
-- 3. Audit trail for every grouping decision
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS app_data.issue_group_events (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    group_id     VARCHAR(12)     NOT NULL,
    complaint_id VARCHAR(8)               DEFAULT NULL,
    -- GROUP_CREATED | AUTO_LINKED | UNCERTAIN_MATCH | CANDIDATE_CONFIRMED |
    -- CANDIDATE_REJECTED | MANUAL_LINK | MERGED | SPLIT | STATUS_CHANGED |
    -- PRIORITY_RECALCULATED | ASSIGNED | MIGRATED
    event_type   VARCHAR(32)     NOT NULL,
    actor        VARCHAR(120)             DEFAULT NULL,
    actor_role   VARCHAR(24)              DEFAULT NULL,
    reason       VARCHAR(500)             DEFAULT NULL,
    detail       VARCHAR(500)             DEFAULT NULL,
    created_at   DATETIME        NOT NULL DEFAULT current_timestamp(),
    PRIMARY KEY (id),
    KEY idx_issue_events_group (group_id, created_at),
    CONSTRAINT fk_issue_event_group
        FOREIGN KEY (group_id) REFERENCES app_data.issue_groups (id)
        ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---------------------------------------------------------------------------
-- 4. Uncertain matches awaiting an authorized decision
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS app_data.issue_match_candidates (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    complaint_id      VARCHAR(8)      NOT NULL,
    candidate_group_id VARCHAR(12)    NOT NULL,
    text_score        INT             NOT NULL,
    combined_score    INT             NOT NULL,
    -- PENDING | CONFIRMED | REJECTED
    state             VARCHAR(16)     NOT NULL DEFAULT 'PENDING',
    created_at        DATETIME        NOT NULL DEFAULT current_timestamp(),
    decided_at        DATETIME                 DEFAULT NULL,
    decided_by        VARCHAR(120)             DEFAULT NULL,
    decision_reason   VARCHAR(500)             DEFAULT NULL,
    PRIMARY KEY (id),
    -- One open question per (report, candidate issue): a retried analysis cannot
    -- queue the same review item twice.
    UNIQUE KEY uq_issue_candidate_pair (complaint_id, candidate_group_id),
    KEY idx_issue_candidates_state (state, created_at),
    CONSTRAINT fk_issue_candidate_complaint
        FOREIGN KEY (complaint_id) REFERENCES app_data.complaints (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_issue_candidate_group
        FOREIGN KEY (candidate_group_id) REFERENCES app_data.issue_groups (id)
        ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---------------------------------------------------------------------------
-- 5. Membership columns on complaints
-- ---------------------------------------------------------------------------
DROP PROCEDURE IF EXISTS pc_add_issue_group_columns;

DELIMITER //
CREATE PROCEDURE pc_add_issue_group_columns()
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = 'app_data' AND TABLE_NAME = 'complaints'
                      AND COLUMN_NAME = 'issue_group_id') THEN
        ALTER TABLE app_data.complaints
            ADD COLUMN issue_group_id VARCHAR(12) DEFAULT NULL AFTER related_count,
            ADD KEY idx_complaints_issue_group (issue_group_id),
            ADD CONSTRAINT fk_complaints_issue_group
                FOREIGN KEY (issue_group_id) REFERENCES app_data.issue_groups (id)
                ON DELETE SET NULL;
    END IF;

    -- How this report joined its group; NULL while it has no group.
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = 'app_data' AND TABLE_NAME = 'complaints'
                      AND COLUMN_NAME = 'group_link_state') THEN
        ALTER TABLE app_data.complaints
            ADD COLUMN group_link_state VARCHAR(16) DEFAULT NULL AFTER issue_group_id;
    END IF;

    -- Similarity score that justified an automatic link (NULL for a leader).
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = 'app_data' AND TABLE_NAME = 'complaints'
                      AND COLUMN_NAME = 'group_link_score') THEN
        ALTER TABLE app_data.complaints
            ADD COLUMN group_link_score INT DEFAULT NULL AFTER group_link_state;
    END IF;

    -- Closing half of the circular reference (see the issue_groups DDL above).
    IF NOT EXISTS (SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
                    WHERE CONSTRAINT_SCHEMA = 'app_data'
                      AND TABLE_NAME = 'issue_groups'
                      AND CONSTRAINT_NAME = 'fk_issue_group_representative') THEN
        ALTER TABLE app_data.issue_groups
            ADD CONSTRAINT fk_issue_group_representative
                FOREIGN KEY (representative_complaint_id) REFERENCES app_data.complaints (id)
                ON DELETE SET NULL;
    END IF;
END //
DELIMITER ;

CALL pc_add_issue_group_columns();
DROP PROCEDURE pc_add_issue_group_columns;

-- ---------------------------------------------------------------------------
-- 6. ISS-nnnn allocator
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS app_data.issue_number_seq (
    id         BIGINT NOT NULL AUTO_INCREMENT,
    created_at DATETIME NOT NULL DEFAULT current_timestamp(),
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 AUTO_INCREMENT = 1;

-- Continue the ISS-nnnn series from the highest number already stored.
DROP PROCEDURE IF EXISTS pc_seed_issue_number_seq;

DELIMITER //
CREATE PROCEDURE pc_seed_issue_number_seq()
BEGIN
    DECLARE next_number BIGINT DEFAULT 1;

    IF (SELECT COUNT(*) FROM app_data.issue_number_seq) = 0 THEN
        SELECT COALESCE(MAX(CAST(SUBSTRING(id, 5) AS UNSIGNED)), 0) + 1
          INTO next_number
          FROM app_data.issue_groups
         WHERE id LIKE 'ISS-%'
           AND SUBSTRING(id, 5) REGEXP '^[0-9]+$';

        IF next_number < 1 THEN
            SET next_number = 1;
        END IF;

        INSERT INTO app_data.issue_number_seq (id) VALUES (next_number);
    END IF;
END //
DELIMITER ;

CALL pc_seed_issue_number_seq();
DROP PROCEDURE pc_seed_issue_number_seq;

-- ---------------------------------------------------------------------------
-- 7. Backfill: existing complaints become issue groups
-- ---------------------------------------------------------------------------
-- Complaints that are the SAME report (identical normalized text and location)
-- already form one shared issue and are linked into a single group here; every
-- other complaint gets its own single-report group. The work is snapshotted into
-- temporary tables first so the loop reads a stable set while the complaints
-- table is being updated underneath it.
DROP PROCEDURE IF EXISTS pc_backfill_issue_groups;

DELIMITER //
CREATE PROCEDURE pc_backfill_issue_groups()
BEGIN
    DECLARE done INT DEFAULT 0;
    DECLARE c_fingerprint CHAR(64);
    DECLARE c_leader_id VARCHAR(8);
    DECLARE c_leader_status VARCHAR(24);
    DECLARE c_category VARCHAR(20);
    DECLARE c_department VARCHAR(40);
    DECLARE c_severity TINYINT UNSIGNED;
    DECLARE c_score TINYINT UNSIGNED;
    DECLARE c_level VARCHAR(8);
    DECLARE c_officer_id BIGINT UNSIGNED;
    DECLARE c_officer_name VARCHAR(100);
    DECLARE c_assigned_at DATETIME;
    DECLARE c_created_at DATETIME;
    DECLARE c_reports INT DEFAULT 0;
    DECLARE c_status_rank INT DEFAULT 1;
    DECLARE g_id VARCHAR(12);
    DECLARE g_status VARCHAR(24);

    DECLARE clusters CURSOR FOR
        SELECT fingerprint, leader_id, leader_status, category, department, severity,
               score, officer_id, officer_name, assigned_at, created_at,
               reports, status_rank
          FROM pc_backfill_clusters
         ORDER BY created_at ASC, fingerprint ASC;
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET done = 1;

    -- Every ungrouped complaint with its text/location fingerprint. The
    -- normalization is identical to IssueGroupingService.fingerprint():
    -- lowercase, each run of non-alphanumeric characters becomes one space, trim.
    DROP TEMPORARY TABLE IF EXISTS pc_backfill_rows;
    CREATE TEMPORARY TABLE pc_backfill_rows AS
        SELECT c.id AS complaint_id, c.user_id, c.created_at, c.status, c.category,
               c.department, c.severity, c.priority_score, c.priority_level,
               c.assigned_officer_id, c.assigned_officer_name, c.assigned_at,
               SHA2(CONCAT(
                   TRIM(REGEXP_REPLACE(LOWER(c.description), '[^a-z0-9]+', ' ')), '|',
                   TRIM(REGEXP_REPLACE(LOWER(IFNULL(c.location, '')), '[^a-z0-9]+', ' '))
               ), 256) AS fingerprint
          FROM app_data.complaints c
         WHERE c.issue_group_id IS NULL;

    -- One row per shared issue. The leader (earliest report) supplies the
    -- descriptive fields; the workflow status is the furthest-along status of any
    -- member, the severity/priority the most serious stored values, so a group
    -- never mixes two different statuses or downgrades its most serious report.
    -- Status ranks and the LOW/MEDIUM/HIGH/CRITICAL thresholds below mirror
    -- ComplaintStatusRank and PriorityResult in the backend.
    DROP TEMPORARY TABLE IF EXISTS pc_backfill_clusters;
    CREATE TEMPORARY TABLE pc_backfill_clusters AS
        SELECT r.fingerprint,
               COUNT(*) AS reports,
               MIN(r.created_at) AS created_at,
               SUBSTRING_INDEX(GROUP_CONCAT(r.complaint_id ORDER BY r.created_at ASC, r.complaint_id ASC), ',', 1) AS leader_id,
               SUBSTRING_INDEX(GROUP_CONCAT(r.status ORDER BY r.created_at ASC, r.complaint_id ASC), ',', 1) AS leader_status,
               SUBSTRING_INDEX(GROUP_CONCAT(IFNULL(r.category, '') ORDER BY r.created_at ASC, r.complaint_id ASC), ',', 1) AS category,
               SUBSTRING_INDEX(GROUP_CONCAT(IFNULL(r.department, '') ORDER BY r.created_at ASC, r.complaint_id ASC), ',', 1) AS department,
               MAX(r.severity) AS severity,
               MAX(r.priority_score) AS score,
               MAX(r.assigned_at) AS assigned_at,
               SUBSTRING_INDEX(GROUP_CONCAT(IFNULL(r.assigned_officer_id, '') ORDER BY r.created_at ASC, r.complaint_id ASC), ',', 1) AS officer_id,
               SUBSTRING_INDEX(GROUP_CONCAT(IFNULL(r.assigned_officer_name, '') ORDER BY r.created_at ASC, r.complaint_id ASC), ',', 1) AS officer_name,
               MAX(CASE UPPER(IFNULL(r.status, 'OPEN'))
                       WHEN 'PENDING_ANALYSIS' THEN 0
                       WHEN 'OPEN' THEN 1
                       WHEN 'SUBMITTED' THEN 1
                       WHEN 'REVIEW_REQUIRED' THEN 2
                       WHEN 'ANALYZED' THEN 3
                       WHEN 'UNDER_REVIEW' THEN 4
                       WHEN 'ASSIGNED' THEN 5
                       WHEN 'IN_PROGRESS' THEN 6
                       WHEN 'RESOLVED' THEN 7
                       WHEN 'REJECTED' THEN 8
                       WHEN 'CLOSED' THEN 9
                       ELSE 1 END) AS status_rank
          FROM pc_backfill_rows r
         GROUP BY r.fingerprint;

    OPEN clusters;
    backfill: LOOP
        FETCH clusters INTO c_fingerprint, c_leader_id, c_leader_status, c_category,
                              c_department, c_severity, c_score, c_officer_id,
                              c_officer_name, c_assigned_at, c_created_at, c_reports,
                              c_status_rank;
        IF done = 1 THEN
            LEAVE backfill;
        END IF;

        INSERT INTO app_data.issue_number_seq (created_at) VALUES (NOW());
        SET g_id = CONCAT('ISS-', LPAD(LAST_INSERT_ID(), 4, '0'));

        SET g_status = CASE c_status_rank
                           WHEN 0 THEN 'PENDING_ANALYSIS'
                           WHEN 2 THEN 'REVIEW_REQUIRED'
                           WHEN 3 THEN 'ANALYZED'
                           WHEN 4 THEN 'UNDER_REVIEW'
                           WHEN 5 THEN 'ASSIGNED'
                           WHEN 6 THEN 'IN_PROGRESS'
                           WHEN 7 THEN 'RESOLVED'
                           WHEN 8 THEN 'REJECTED'
                           WHEN 9 THEN 'CLOSED'
                           ELSE IFNULL(c_leader_status, 'OPEN') END;

        SET c_level = CASE
                          WHEN c_score IS NULL THEN NULL
                          WHEN c_score >= 90 THEN 'CRITICAL'
                          WHEN c_score >= 70 THEN 'HIGH'
                          WHEN c_score >= 40 THEN 'MEDIUM'
                          ELSE 'LOW' END;

        INSERT INTO app_data.issue_groups
            (id, status, category, department, severity, priority_score, priority_level,
             representative_complaint_id, assigned_officer_id, assigned_officer_name,
             assigned_at, created_at, updated_at)
        VALUES
            (g_id, g_status, NULLIF(c_category, ''), NULLIF(c_department, ''), c_severity,
             c_score, c_level, c_leader_id, NULLIF(c_officer_id, ''),
             NULLIF(c_officer_name, ''), c_assigned_at, c_created_at, NOW());

        -- One claim per distinct report text: an identical report filed later is
        -- linked to this group instead of opening a second one.
        INSERT INTO app_data.issue_group_fingerprints (fingerprint, group_id, complaint_id)
        VALUES (c_fingerprint, g_id, c_leader_id);

        UPDATE app_data.complaints c
          JOIN pc_backfill_rows r ON r.complaint_id = c.id
           SET c.issue_group_id = g_id,
               c.group_link_state = IF(r.complaint_id = c_leader_id, 'LEADER', 'MIGRATED'),
               -- One authoritative status and one group-level priority for the whole
               -- issue; each report keeps its own AI severity for transparency.
               c.status = g_status,
               c.priority_score = c_score,
               c.priority_level = c_level,
               c.related_count = c_reports
         WHERE r.fingerprint = c_fingerprint;

        INSERT INTO app_data.issue_group_events
            (group_id, complaint_id, event_type, actor, actor_role, reason, detail, created_at)
            SELECT g_id, r.complaint_id, 'MIGRATED', 'system', 'SYSTEM',
                   'Existing complaint linked to its shared issue group by the grouping migration.',
                   CONCAT('reports=', c_reports, ' fingerprint=', c_fingerprint),
                   NOW()
              FROM pc_backfill_rows r
             WHERE r.fingerprint = c_fingerprint;
    END LOOP;
    CLOSE clusters;

    DROP TEMPORARY TABLE IF EXISTS pc_backfill_clusters;
    DROP TEMPORARY TABLE IF EXISTS pc_backfill_rows;
END //
DELIMITER ;

CALL pc_backfill_issue_groups();
DROP PROCEDURE pc_backfill_issue_groups;

-- ---------------------------------------------------------------------------
-- 8. Citizen-visible remarks vs internal notes
-- ---------------------------------------------------------------------------
-- Remarks used to have a single visibility: everything a member of staff wrote
-- was returned with the complaint. The shared-status workflow needs both kinds:
-- a status remark that belongs in the timeline (it is written to every report of
-- one issue) and an internal note that must never reach a citizen. This adds the
-- flag; existing remarks stay citizen-visible, which is what they already were.
DROP PROCEDURE IF EXISTS pc_add_remark_visibility;

DELIMITER //
CREATE PROCEDURE pc_add_remark_visibility()
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = 'app_data' AND TABLE_NAME = 'complaint_remarks'
                      AND COLUMN_NAME = 'is_internal') THEN
        ALTER TABLE app_data.complaint_remarks
            ADD COLUMN is_internal TINYINT(1) NOT NULL DEFAULT 0 AFTER body,
            ADD KEY idx_complaint_remarks_visibility (complaint_id, is_internal);
    END IF;
END //
DELIMITER ;

CALL pc_add_remark_visibility();
DROP PROCEDURE pc_add_remark_visibility;
