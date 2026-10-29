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
  `assigned_officer_id` bigint(20) unsigned DEFAULT NULL,
  `assigned_officer_name` varchar(100) DEFAULT NULL,
  `assigned_at` datetime DEFAULT NULL,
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
  KEY `idx_complaints_department` (`department`),
  KEY `idx_complaints_assigned_officer` (`assigned_officer_id`)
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
