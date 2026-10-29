package com.publiccomplaint.auth;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * Persisted record of a user-chosen password for one of the 9 documented demo
 * accounts ({@code database/DEMO_ACCOUNTS.md}). The forgot-password flow
 * writes the new hash here (see {@code AuthService#resetPassword}) so
 * {@link DemoAccountInitializer} restores the user's own password — not the
 * seeded demo literal — when it finds a drifted hash at startup.
 *
 * <p>Without this row the startup self-heal treated every user-chosen demo
 * password as drift and silently reverted it, so a password reset only worked
 * until the next backend restart ("reset fixes it, restart breaks it").</p>
 */
@Entity
@Table(name = "demo_password_overrides", catalog = "staff_portal")
public class DemoPasswordOverrideEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Email of the demo account this override belongs to (unique). */
    @Column(name = "account_email", nullable = false, unique = true, length = 120)
    private String accountEmail;

    /** The PBKDF2 hash the user chose through the password-reset flow. */
    @Column(name = "password_hash", nullable = false, length = 512)
    private String passwordHash;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist void prePersist() { if (updatedAt == null) updatedAt = LocalDateTime.now(); }
    @PreUpdate void preUpdate() { updatedAt = LocalDateTime.now(); }

    public Long getId() { return id; }
    public String getAccountEmail() { return accountEmail; }
    public void setAccountEmail(String v) { accountEmail = v; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String v) { passwordHash = v; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
