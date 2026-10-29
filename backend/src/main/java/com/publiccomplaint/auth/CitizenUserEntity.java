package com.publiccomplaint.auth;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * JPA mapping of {@code citizen_portal.citizen_users}: one row per citizen
 * self-service account created through the public registration flow. Citizen
 * authentication lives in its own schema, separate from staff accounts
 * ({@code staff_portal.staff_users}).
 */
@Entity
@Table(name = "citizen_users", catalog = "citizen_portal")
public class CitizenUserEntity implements AccountPrincipal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Column(nullable = false, unique = true, length = 120)
    private String email;

    @Column(unique = true, length = 15)
    private String mobile;

    @Column(name = "password_hash", nullable = false, length = 512)
    private String passwordHash;

    /** Always CITIZEN; kept as a column so the principal contract is uniform. */
    @Column(nullable = false, length = 24)
    private String role = "CITIZEN";

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";

    @Column(name = "ward", length = 60)
    private String ward;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist void prePersist() { var n = LocalDateTime.now(); if (createdAt == null) createdAt = n; updatedAt = n; }
    @PreUpdate void preUpdate() { updatedAt = LocalDateTime.now(); }

    @Override public Long getId() { return id; }
    @Override public String getFullName() { return fullName; }
    public void setFullName(String v) { fullName = v; }
    @Override public String getEmail() { return email; }
    public void setEmail(String v) { email = v; }
    @Override public String getMobile() { return mobile; }
    public void setMobile(String v) { mobile = v; }
    @Override public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String v) { passwordHash = v; }
    @Override public String getRole() { return role; }
    public void setRole(String v) { role = v; }
    /** Citizens have no department; kept null so the principal contract is uniform. */
    @Override public String getDepartment() { return null; }
    @Override public String getStatus() { return status; }
    public void setStatus(String v) { status = v; }
    public String getWard() { return ward; }
    public void setWard(String v) { ward = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
