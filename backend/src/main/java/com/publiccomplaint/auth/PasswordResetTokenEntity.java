package com.publiccomplaint.auth;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * JPA mapping of {@code staff_portal.password_reset_tokens}: one row per
 * outstanding one-time reset token. References the account by id plus role
 * snapshot (no cross-schema foreign key); the role selects the account schema
 * when the token is redeemed.
 */
@Entity
@Table(name = "password_reset_tokens", catalog = "staff_portal")
public class PasswordResetTokenEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    /** CITIZEN | OFFICER | ADMIN — selects the schema the account lives in. */
    @Column(name = "account_role", nullable = false, length = 24)
    private String accountRole;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist void prePersist() { createdAt = LocalDateTime.now(); }

    public Long getId() { return id; }
    public String getTokenHash() { return tokenHash; }
    public void setTokenHash(String v) { tokenHash = v; }
    public Long getAccountId() { return accountId; }
    public void setAccountId(Long v) { accountId = v; }
    public String getAccountRole() { return accountRole; }
    public void setAccountRole(String v) { accountRole = v; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime v) { expiresAt = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
