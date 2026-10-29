package com.publiccomplaint.auth;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * JPA mapping of {@code staff_portal.auth_sessions}: one row per issued
 * bearer token. Sessions reference the account by id plus role snapshot
 * (CITIZEN accounts live in citizen_portal, OFFICER/ADMIN in staff_portal),
 * which avoids a cross-schema foreign key while keeping department-scoped
 * authorization possible without re-reading the account row.
 */
@Entity
@Table(name = "auth_sessions", catalog = "staff_portal")
public class AuthSessionEntity {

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

    @Column(name = "account_department", length = 40)
    private String accountDepartment;

    @Column(name = "account_name", length = 100)
    private String accountName;

    @Column(name = "account_email", length = 120)
    private String accountEmail;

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
    public String getAccountDepartment() { return accountDepartment; }
    public void setAccountDepartment(String v) { accountDepartment = v; }
    public String getAccountName() { return accountName; }
    public void setAccountName(String v) { accountName = v; }
    public String getAccountEmail() { return accountEmail; }
    public void setAccountEmail(String v) { accountEmail = v; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime v) { expiresAt = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
