package com.publiccomplaint.dto;

import java.util.List;

/**
 * Request/response payloads for the Super Admin management API
 * ({@code /api/admin}). Administrative responses deliberately expose only
 * account display fields — never a password hash, token, or other credential
 * material. Counts are computed by the service from real rows so the UI can
 * explain the consequences of a deactivation instead of guessing.
 */
public final class AdminDtos {

    private AdminDtos() {
    }

    /* ------------------------------------------------------------------
       Departments
       ------------------------------------------------------------------ */

    /** One department directory row plus the real usage counts behind it. */
    public record DepartmentDto(
            String code,
            String displayName,
            String description,
            String status,
            long officerCount,
            long openComplaintCount,
            long totalComplaintCount) {
    }

    /** Response envelope for the department endpoints. */
    public record DepartmentListResponse(
            boolean success,
            String message,
            List<DepartmentDto> departments) {
    }

    /**
     * Create/update body for a department. On create, {@code code} is required;
     * on update it is taken from the path and ignored here.
     */
    public record DepartmentRequest(
            String code,
            String displayName,
            String description,
            String status) {
    }

    /* ------------------------------------------------------------------
       Staff accounts (officers + admins)
       ------------------------------------------------------------------ */

    /** One staff account read from staff_portal.staff_users (no credentials). */
    public record StaffDto(
            Long id,
            String fullName,
            String email,
            String mobile,
            String role,
            String department,
            String departmentLabel,
            String designation,
            String status,
            String createdAt,
            String updatedAt,
            long openAssignedCount,
            long totalAssignedCount) {
    }

    /** Response envelope for the staff endpoints. */
    public record StaffListResponse(
            boolean success,
            String message,
            List<StaffDto> staff) {
    }

    /**
     * Create body for a staff account. {@code password} is the initial password
     * (hashed with the project's PBKDF2 hasher before storage); it is never
     * echoed back.
     */
    public record StaffCreateRequest(
            String fullName,
            String email,
            String mobile,
            String password,
            String role,
            String department,
            String designation) {
    }

    /**
     * Update body. Every field is optional; a blank/null value means "leave
     * unchanged" so a caller can patch one field. {@code password}, when
     * supplied, replaces the stored hash and revokes that account's sessions.
     */
    public record StaffUpdateRequest(
            String fullName,
            String email,
            String mobile,
            String department,
            String designation,
            String status,
            String password) {
    }

    /** Response envelope for create/update (returns the stored row). */
    public record StaffResponse(
            boolean success,
            String message,
            StaffDto staff) {
    }

    /** Response envelope for create/update of a department. */
    public record DepartmentResponse(
            boolean success,
            String message,
            DepartmentDto department) {
    }
}
