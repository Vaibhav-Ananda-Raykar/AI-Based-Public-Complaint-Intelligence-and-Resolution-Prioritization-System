package com.publiccomplaint.auth;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * JPA mapping of {@code staff_portal.password_reset_otps}: one row per
 * outstanding 6-digit recovery code.
 *
 * <p>{@code otpHash} holds a PBKDF2 hash produced by the project's
 * {@link PasswordHasher}, never the code itself. A six-digit code has only a
 * million candidates, so storing a fast digest would let anyone who read this
 * table recover live codes; the same 120k-iteration hash used for account
 * passwords makes that brute force expensive instead.</p>
 *
 * <p>The account is referenced by id plus role snapshot (no cross-schema
 * foreign key, exactly like {@link PasswordResetTokenEntity}); the role selects
 * the account schema when the code is redeemed.</p>
 */
@Entity
@Table(name = "password_reset_otps", catalog = "staff_portal")
public class PasswordResetOtpEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    /** CITIZEN | OFFICER | ADMIN — selects the schema the account lives in. */
    @Column(name = "account_role", nullable = false, length = 24)
    private String accountRole;

    /** PBKDF2 hash of the code (salt$key), never the code. */
    @Column(name = "otp_hash", nullable = false, length = 255)
    private String otpHash;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    /**
     * Set by a conditional UPDATE whose affected-row count is checked, so a code
     * can only ever be redeemed once even under concurrent verification.
     */
    @Column(name = "consumed_at")
    private LocalDateTime consumedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist void prePersist() { createdAt = LocalDateTime.now(); }

    public Long getId() { return id; }
    public Long getAccountId() { return accountId; }
    public void setAccountId(Long v) { accountId = v; }
    public String getAccountRole() { return accountRole; }
    public void setAccountRole(String v) { accountRole = v; }
    public String getOtpHash() { return otpHash; }
    public void setOtpHash(String v) { otpHash = v; }
    public int getAttempts() { return attempts; }
    public void setAttempts(int v) { attempts = v; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int v) { maxAttempts = v; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime v) { expiresAt = v; }
    public LocalDateTime getConsumedAt() { return consumedAt; }
    public void setConsumedAt(LocalDateTime v) { consumedAt = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
