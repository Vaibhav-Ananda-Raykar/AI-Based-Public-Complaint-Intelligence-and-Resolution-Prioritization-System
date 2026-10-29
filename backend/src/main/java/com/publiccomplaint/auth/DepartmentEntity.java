package com.publiccomplaint.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * JPA mapping of {@code staff_portal.departments}: the department directory the
 * application routes complaints to. Codes are the canonical tokens produced by
 * {@code DepartmentAssigner} (for example {@code ROAD_DEPARTMENT}) and are the
 * values stored on {@code staff_users.department} and
 * {@code complaints.department}, so a code is a stable reference and is never
 * rewritten once rows point at it.
 *
 * <p>{@code status} was added by
 * {@code database/migrations/2026-10-12_admin_management.sql}. A department is
 * deactivated rather than deleted, so every existing officer account and
 * historical complaint keeps resolving its department.</p>
 */
@Entity
@Table(name = "departments", catalog = "staff_portal")
public class DepartmentEntity {

    @Id
    @Column(name = "code", length = 40, nullable = false, updatable = false)
    private String code;

    @Column(name = "display_name", nullable = false, length = 80)
    private String displayName;

    @Column(name = "description", length = 200)
    private String description;

    /** ACTIVE | INACTIVE — deactivation keeps every historical reference intact. */
    @Column(name = "status", nullable = false, length = 16)
    private String status = "ACTIVE";

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
