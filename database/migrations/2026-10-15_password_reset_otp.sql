-- ============================================================================
-- Migration: email OTP password recovery (replaces the reset *token* as the
--            preferred, user-facing verification step)
-- ============================================================================
-- Until now the forgot-password flow had one mechanism: a 32-byte random token,
-- stored only as a SHA-256 hash in staff_portal.password_reset_tokens. It is
-- single-use and expires in 15 minutes, so it is safe — but the citizen has to
-- carry a long opaque string from an email into the reset form, and with email
-- delivery unconfigured the token was simply printed on screen.
--
-- This migration adds the storage for the preferred mechanism, a short numeric
-- one-time code:
--
--   staff_portal.password_reset_otps — one row per outstanding code.
--
--     otp_hash      PBKDF2 hash of the 6-digit code (never the code itself).
--                   A 6-digit code has only 10^6 candidates, so a plain digest
--                   would be brute-forced in milliseconds by anyone who read
--                   the table; the project's existing PasswordHasher (120k
--                   PBKDF2 iterations, 16-byte salt) makes that attempt
--                   expensive instead. It is the SAME hasher used for account
--                   passwords — no second scheme, no new dependency.
--     attempts      verification attempts spent on this row.
--     max_attempts  ceiling; a row that reaches it is consumed, so a code can
--                   never be guessed indefinitely.
--     expires_at    short window (5 minutes by default).
--     consumed_at   set by a conditional UPDATE that returns the affected row
--                   count, which is what makes redemption single-use even when
--                   two requests verify the same code at the same moment.
--
-- The account is referenced by (account_id, account_role) with no cross-schema
-- foreign key, exactly like password_reset_tokens: citizen accounts live in
-- citizen_portal.citizen_users and staff accounts in staff_portal.staff_users,
-- and the role snapshot selects which one.
--
-- Why a new table instead of extra columns on password_reset_tokens: the two
-- mechanisms have different lifecycles on purpose. A successful OTP
-- verification MINTS a reset token, so the code and the token it authorises
-- must be able to exist side by side. They stay two tables, and the existing
-- token table is untouched — the old link/token flow keeps working as the
-- fallback the brief requires.
--
-- Additive only: one new table, no column dropped, renamed or rewritten, and
-- no existing row modified. Re-running the script is safe.
--
-- Apply with:
--   mysql -u root < database/migrations/2026-10-15_password_reset_otp.sql

USE staff_portal;

CREATE TABLE IF NOT EXISTS password_reset_otps (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    account_id   BIGINT UNSIGNED NOT NULL,
    account_role VARCHAR(24)     NOT NULL,
    otp_hash     VARCHAR(255)    NOT NULL,
    attempts     INT             NOT NULL DEFAULT 0,
    max_attempts INT             NOT NULL DEFAULT 5,
    expires_at   DATETIME        NOT NULL,
    consumed_at  DATETIME        DEFAULT NULL,
    created_at   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    -- One account has at most a handful of live codes; this index serves the
    -- "latest live challenge for this account" lookup and the invalidation
    -- delete when a new code is requested.
    KEY idx_otp_account (account_id, account_role),
    -- Housekeeping: lets expired rows be swept without a full scan.
    KEY idx_otp_expires (expires_at)
) ENGINE = InnoDB;
