package com.publiccomplaint.auth;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * JPA mapping of {@code staff_portal.staff_users}: one row per staff account
 * (OFFICER of one department, or ADMIN). Staff authentication lives in its own
 * schema, separate from citizen self-service accounts
 * ({@code citizen_portal.citizen_users}).
 */
@Entity
@Table(name = "staff_users", catalog = "staff_portal")
public class StaffUserEntity implements AccountPrincipal {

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

    /** OFFICER or ADMIN. */
    @Column(nullable = false, length = 24)
    private String role;

    /** Officer department (canonical token, e.g. WATER_DEPARTMENT); null for admins. */
    @Column(name = "department", length = 40)
    private String department;

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";

    @Column(name = "designation", length = 80)
    private String designation;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist void prePersist() { var n = LocalDateTime.now(); if (createdAt == null) createdAt = n; updatedAt = n; }
    @PreUpdate void preUpdate() { updatedAt = LocalDateTime.now(); }

    @Override public Long getId() { return id; }
    /** Setter for tests/assemblers that need a detached row with a known id. */
    public void setId(Long v) { id = v; }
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
    @Override public String getDepartment() { return department; }
    public void setDepartment(String v) { department = v; }
    @Override public String getStatus() { return status; }
    public void setStatus(String v) { status = v; }
    public String getDesignation() { return designation; }
    public void setDesignation(String v) { designation = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
