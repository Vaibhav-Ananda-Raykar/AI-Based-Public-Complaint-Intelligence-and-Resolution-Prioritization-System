-- ============================================================================
-- Migration: durable asynchronous complaint analysis pipeline
-- ============================================================================
-- Before this migration a complaint was analysed inside the HTTP request:
--
--   POST /api/complaints -> validate -> AI call -> priority -> INSERT -> 201
--
-- The complaint row did not exist until after the AI provider answered, so a
-- slow provider held the request open, and a crash or restart during the AI
-- call lost the submission entirely (the citizen saw an error for a complaint
-- that was never stored).
--
-- This migration adds the storage for the persist-first pipeline:
--
--   1. app_data.complaint_analysis_jobs — the durable job queue. One row per
--      complaint (PRIMARY KEY on complaint_id makes enqueueing idempotent).
--      A worker claims a row with a conditional UPDATE, so two workers can
--      never process the same complaint. MariaDB 10.4 has no SELECT ... FOR
--      UPDATE SKIP LOCKED, hence the claim-by-UPDATE design.
--
--         status       PENDING | PROCESSING | COMPLETED | FAILED
--         attempts     how many times a worker tried (bounded by max_attempts)
--         next_attempt_at  backoff gate; a job is only due when this has passed
--         lease_until  claim expiry; an expired lease means the worker died, so
--                      the job is requeued instead of being stuck forever
--         last_error   last failure reason (truncated, never a stack trace)
--         provider/model/duration_ms  what analysed it and how long it took
--
--   2. app_data.complaint_number_seq — concurrency-safe CMP-nnnn allocator.
--      The old code derived the next id from MAX(existing ids); two requests
--      submitting at the same moment would compute the same id and one INSERT
--      would fail on the primary key. An AUTO_INCREMENT counter is atomic, so
--      simultaneous submissions never collide.
--
--   3. Two indexes on app_data.complaints justified by EXPLAIN: every list and
--      staff feed sorts by created_at or updated_at, which previously forced a
--      filesort over the whole table.
--
-- Additive only: no column is dropped, renamed or rewritten, and no existing
-- row is modified. Re-running the script is safe (information_schema guards).
-- Apply with:
--   mysql -u root < database/migrations/2026-10-13_async_analysis_pipeline.sql
-- ============================================================================

CREATE DATABASE IF NOT EXISTS app_data CHARACTER SET utf8mb4;

-- The guard procedures below are created in (and CALLed from) the current
-- database, so one must be selected. Tables are still fully qualified.
USE app_data;

-- ---------------------------------------------------------------------------
-- 1. Durable analysis job queue
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS app_data.complaint_analysis_jobs (
    complaint_id    VARCHAR(8)   NOT NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    attempts        INT          NOT NULL DEFAULT 0,
    max_attempts    INT          NOT NULL DEFAULT 3,
    next_attempt_at DATETIME     NOT NULL DEFAULT current_timestamp(),
    lease_until     DATETIME     NULL,
    last_error      VARCHAR(500) NULL,
    provider        VARCHAR(64)  NULL,
    model           VARCHAR(64)  NULL,
    duration_ms     BIGINT       NULL,
    created_at      DATETIME     NOT NULL DEFAULT current_timestamp(),
    updated_at      DATETIME     NOT NULL DEFAULT current_timestamp()
                                 ON UPDATE current_timestamp(),
    PRIMARY KEY (complaint_id),
    KEY idx_analysis_jobs_due (status, next_attempt_at),
    KEY idx_analysis_jobs_lease (status, lease_until),
    CONSTRAINT fk_analysis_job_complaint
        FOREIGN KEY (complaint_id) REFERENCES app_data.complaints (id)
        ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---------------------------------------------------------------------------
-- 2. Concurrency-safe complaint number allocator
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS app_data.complaint_number_seq (
    id         BIGINT NOT NULL AUTO_INCREMENT,
    created_at DATETIME NOT NULL DEFAULT current_timestamp(),
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 AUTO_INCREMENT = 1;

-- Continue the CMP-nnnn series from the highest number already stored, so ids
-- never repeat after an upgrade. The seed row MUST be a real value larger than
-- every existing id, so it is set from MAX() when the table is still empty.
DROP PROCEDURE IF EXISTS pc_seed_complaint_number_seq;

DELIMITER //
CREATE PROCEDURE pc_seed_complaint_number_seq()
BEGIN
    DECLARE next_number BIGINT DEFAULT 1;

    IF (SELECT COUNT(*) FROM app_data.complaint_number_seq) = 0 THEN
        SELECT COALESCE(MAX(CAST(SUBSTRING(id, 5) AS UNSIGNED)), 0) + 1
          INTO next_number
          FROM app_data.complaints
         WHERE id LIKE 'CMP-%'
           AND SUBSTRING(id, 5) REGEXP '^[0-9]+$';

        IF next_number < 1 THEN
            SET next_number = 1;
        END IF;

        INSERT INTO app_data.complaint_number_seq (id) VALUES (next_number);
    END IF;
END //
DELIMITER ;

CALL pc_seed_complaint_number_seq();
DROP PROCEDURE pc_seed_complaint_number_seq;

-- ---------------------------------------------------------------------------
-- 3. Indexes justified by the read patterns (see docs/13_PERFORMANCE_AND_RELIABILITY.md)
-- ---------------------------------------------------------------------------
DROP PROCEDURE IF EXISTS pc_add_complaint_sort_indexes;

DELIMITER //
CREATE PROCEDURE pc_add_complaint_sort_indexes()
BEGIN
    -- ORDER BY created_at DESC: complaint lists, citizen history, search.
    IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA = 'app_data'
                      AND TABLE_NAME = 'complaints'
                      AND INDEX_NAME = 'idx_complaints_created') THEN
        ALTER TABLE app_data.complaints
            ADD KEY idx_complaints_created (created_at);
    END IF;

    -- ORDER BY updated_at DESC: the staff notification feeds
    -- (recentAll / recentByDepartment) sort on this column.
    IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA = 'app_data'
                      AND TABLE_NAME = 'complaints'
                      AND INDEX_NAME = 'idx_complaints_updated') THEN
        ALTER TABLE app_data.complaints
            ADD KEY idx_complaints_updated (updated_at);
    END IF;
END //
DELIMITER ;

CALL pc_add_complaint_sort_indexes();
DROP PROCEDURE pc_add_complaint_sort_indexes;
