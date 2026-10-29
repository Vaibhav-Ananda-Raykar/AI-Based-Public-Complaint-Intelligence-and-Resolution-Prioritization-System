package com.publiccomplaint.admin;

import com.publiccomplaint.api.UnauthorizedAccessException;
import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.auth.AuthSessionRepository;
import com.publiccomplaint.auth.CitizenUserRepository;
import com.publiccomplaint.auth.DepartmentEntity;
import com.publiccomplaint.auth.DepartmentRepository;
import com.publiccomplaint.auth.PasswordHasher;
import com.publiccomplaint.auth.StaffUserEntity;
import com.publiccomplaint.auth.StaffUserRepository;
import com.publiccomplaint.dto.AdminDtos.DepartmentDto;
import com.publiccomplaint.dto.AdminDtos.DepartmentRequest;
import com.publiccomplaint.dto.AdminDtos.StaffCreateRequest;
import com.publiccomplaint.dto.AdminDtos.StaffDto;
import com.publiccomplaint.dto.AdminDtos.StaffUpdateRequest;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Super Admin management service: the real, database-backed implementation
 * behind {@code /api/admin}. Departments and staff accounts are ordinary rows in
 * {@code staff_portal}; every mutation is validated server-side, runs in a
 * transaction, and is persisted so it survives a restart.
 *
 * <p>Deactivation, never deletion: an account or department is set to
 * {@code INACTIVE} so historical complaints, remarks, resolutions and officer
 * assignments keep resolving their references. Two guards prevent stranding live
 * work — deactivating a department that still has active officers, and
 * deactivating the last active administrator.</p>
 *
 * <p>Passwords are hashed with the project's PBKDF2 hasher and never returned.
 * Responses expose display fields and real usage counts only.</p>
 */
@Service
public class AdminService {

    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_INACTIVE = "INACTIVE";
    public static final String ROLE_OFFICER = "OFFICER";
    public static final String ROLE_ADMIN = "ADMIN";

    private static final String EMAIL_PATTERN = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$";
    private static final String MOBILE_PATTERN = "^[6-9]\\d{9}$";
    private static final String PASSWORD_PATTERN = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).{8,}$";
    private static final String DEPARTMENT_CODE_PATTERN = "^[A-Z][A-Z0-9_]{1,39}$";
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private static final String OFFICERS_PER_DEPARTMENT =
            "SELECT department, COUNT(*) FROM staff_portal.staff_users "
                    + "WHERE role = 'OFFICER' AND status = 'ACTIVE' AND department IS NOT NULL GROUP BY department";
    private static final String OPEN_COMPLAINTS_PER_DEPARTMENT =
            "SELECT department, COUNT(*) FROM app_data.complaints "
                    + "WHERE UPPER(status) NOT IN ('RESOLVED','CLOSED','REJECTED') AND department IS NOT NULL "
                    + "GROUP BY department";
    private static final String ALL_COMPLAINTS_PER_DEPARTMENT =
            "SELECT department, COUNT(*) FROM app_data.complaints "
                    + "WHERE department IS NOT NULL GROUP BY department";
    private static final String OPEN_ASSIGNMENTS_PER_OFFICER =
            "SELECT assigned_officer_id, COUNT(*) FROM app_data.complaints "
                    + "WHERE assigned_officer_id IS NOT NULL AND UPPER(status) NOT IN ('RESOLVED','CLOSED','REJECTED') "
                    + "GROUP BY assigned_officer_id";
    private static final String ALL_ASSIGNMENTS_PER_OFFICER =
            "SELECT assigned_officer_id, COUNT(*) FROM app_data.complaints "
                    + "WHERE assigned_officer_id IS NOT NULL GROUP BY assigned_officer_id";

    private final DepartmentRepository departments;
    private final StaffUserRepository staff;
    private final CitizenUserRepository citizens;
    private final AuthSessionRepository sessions;
    private final PasswordHasher hasher;
    private final JdbcTemplate jdbc;

    public AdminService(DepartmentRepository departments,
                        StaffUserRepository staff,
                        CitizenUserRepository citizens,
                        AuthSessionRepository sessions,
                        PasswordHasher hasher,
                        JdbcTemplate jdbc) {
        this.departments = departments;
        this.staff = staff;
        this.citizens = citizens;
        this.sessions = sessions;
        this.hasher = hasher;
        this.jdbc = jdbc;
    }

    /* ------------------------------------------------------------------
       Authorization
       ------------------------------------------------------------------ */

    /** Every administrative operation requires a signed-in ADMIN account. */
    static void requireAdmin(AccountPrincipal user) {
        if (user == null) {
            throw new UnauthorizedAccessException("Authentication required.");
        }
        if (!ROLE_ADMIN.equals(user.getRole())) {
            throw new UnauthorizedAccessException("Only administrators can manage accounts and departments.");
        }
    }

    /* ------------------------------------------------------------------
       Departments
       ------------------------------------------------------------------ */

    /** All departments with their real officer and complaint usage counts. */
    public List<DepartmentDto> listDepartments() {
        Map<String, Long> officers = countByKey(OFFICERS_PER_DEPARTMENT);
        Map<String, Long> openComplaints = countByKey(OPEN_COMPLAINTS_PER_DEPARTMENT);
        Map<String, Long> allComplaints = countByKey(ALL_COMPLAINTS_PER_DEPARTMENT);

        List<DepartmentDto> result = new ArrayList<>();
        for (DepartmentEntity d : departments.findAllByOrderByDisplayNameAsc()) {
            result.add(toDto(d, officers, openComplaints, allComplaints));
        }
        return result;
    }

    /** Creates one department row; the code is the immutable routing token. */
    @Transactional(rollbackFor = Exception.class)
    public DepartmentDto createDepartment(DepartmentRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("A department request is required.");
        }
        String code = request.code() == null ? null : request.code().trim().toUpperCase();
        if (code == null || !code.matches(DEPARTMENT_CODE_PATTERN)) {
            throw new IllegalArgumentException(
                    "Department code must be an uppercase token such as ROAD_DEPARTMENT (letters, digits, underscores).");
        }
        if (departments.existsById(code)) {
            throw new IllegalArgumentException("A department with code " + code + " already exists.");
        }
        String displayName = requireText(request.displayName(), "Display name is required.", 80);
        if (departments.existsByDisplayNameIgnoreCase(displayName)) {
            throw new IllegalArgumentException("A department named \"" + displayName + "\" already exists.");
        }
        DepartmentEntity entity = new DepartmentEntity();
        entity.setCode(code);
        entity.setDisplayName(displayName);
        entity.setDescription(trimToNull(request.description(), 200));
        entity.setStatus(normalizeStatus(request.status()));
        DepartmentEntity saved = departments.save(entity);
        return toDto(saved, Map.of(), Map.of(), Map.of());
    }

    /**
     * Updates display fields and/or the active status of one department. A
     * department is never deleted, so every existing officer and complaint
     * keeps its routing token; deactivating is refused while active officers
     * are still assigned to it.
     */
    @Transactional(rollbackFor = Exception.class)
    public DepartmentDto updateDepartment(String code, DepartmentRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("A department request is required.");
        }
        DepartmentEntity entity = resolveDepartment(code);
        if (entity == null) {
            throw new IllegalArgumentException("Unknown department: " + code);
        }
        if (request.displayName() != null && !request.displayName().isBlank()) {
            String displayName = requireText(request.displayName(), "Display name is required.", 80);
            if (!displayName.equalsIgnoreCase(entity.getDisplayName())
                    && departments.existsByDisplayNameIgnoreCase(displayName)) {
                throw new IllegalArgumentException("A department named \"" + displayName + "\" already exists.");
            }
            entity.setDisplayName(displayName);
        }
        if (request.description() != null) {
            entity.setDescription(trimToNull(request.description(), 200));
        }
        if (request.status() != null && !request.status().isBlank()) {
            String status = normalizeStatus(request.status());
            if (STATUS_INACTIVE.equals(status) && STATUS_ACTIVE.equals(entity.getStatus())) {
                long active = staff.countByDepartmentAndRoleAndStatus(entity.getCode(), ROLE_OFFICER, STATUS_ACTIVE);
                if (active > 0) {
                    throw new IllegalArgumentException("Reassign the " + active
                            + " active officer(s) in this department before deactivating it.");
                }
            }
            entity.setStatus(status);
        }
        DepartmentEntity saved = departments.save(entity);
        return toDto(saved,
                countByKey(OFFICERS_PER_DEPARTMENT),
                countByKey(OPEN_COMPLAINTS_PER_DEPARTMENT),
                countByKey(ALL_COMPLAINTS_PER_DEPARTMENT));
    }

    private DepartmentDto toDto(DepartmentEntity d, Map<String, Long> officers,
                                Map<String, Long> openComplaints, Map<String, Long> allComplaints) {
        return new DepartmentDto(
                d.getCode(),
                d.getDisplayName(),
                d.getDescription(),
                d.getStatus() == null ? STATUS_ACTIVE : d.getStatus(),
                officers.getOrDefault(d.getCode(), 0L),
                openComplaints.getOrDefault(d.getCode(), 0L),
                allComplaints.getOrDefault(d.getCode(), 0L));
    }

    /* ------------------------------------------------------------------
       Staff accounts
       ------------------------------------------------------------------ */

    /** Filtered staff directory (all filters optional). */
    public List<StaffDto> listStaff(String role, String department, String status, String search) {
        String roleFilter = blankToNull(role);
        if (roleFilter != null && !ROLE_OFFICER.equalsIgnoreCase(roleFilter)
                && !ROLE_ADMIN.equalsIgnoreCase(roleFilter)) {
            throw new IllegalArgumentException("Unknown role filter: " + role);
        }
        DepartmentEntity departmentFilter = department == null || department.isBlank()
                ? null : resolveDepartment(department);
        if (department != null && !department.isBlank() && departmentFilter == null) {
            return List.of();
        }

        List<StaffUserEntity> rows = staff.search(
                roleFilter == null ? null : roleFilter.toUpperCase(),
                departmentFilter == null ? null : departmentFilter.getCode(),
                blankToNull(status) == null ? null : normalizeStatus(status),
                blankToNull(search));

        Map<String, String> departmentLabels = departmentLabelMap();
        Map<Long, Long> assignedOpen = countByOfficer(OPEN_ASSIGNMENTS_PER_OFFICER);
        Map<Long, Long> assignedTotal = countByOfficer(ALL_ASSIGNMENTS_PER_OFFICER);

        List<StaffDto> result = new ArrayList<>();
        for (StaffUserEntity row : rows) {
            result.add(toDto(row, departmentLabels, assignedOpen, assignedTotal));
        }
        return result;
    }

    /** Creates an officer or administrator account with a hashed password. */
    @Transactional(rollbackFor = Exception.class)
    public StaffDto createStaff(StaffCreateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("A staff request is required.");
        }
        String fullName = requireText(request.fullName(), "Full name is required.", 100);
        String email = requireEmail(request.email());
        String mobile = normalizeMobile(request.mobile());
        requireUniqueStaffEmail(email, null);
        requireUniqueMobile(mobile, null);
        requireStrongPassword(request.password());

        String role = normalizeRole(request.role());
        String department = role.equals(ROLE_ADMIN) ? null : requireActiveDepartment(request.department());

        StaffUserEntity entity = new StaffUserEntity();
        entity.setFullName(fullName);
        entity.setEmail(email);
        entity.setMobile(mobile);
        entity.setPasswordHash(hasher.hash(request.password()));
        entity.setRole(role);
        entity.setDepartment(department);
        entity.setDesignation(trimToNull(request.designation(), 80));
        entity.setStatus(STATUS_ACTIVE);
        StaffUserEntity saved = staff.save(entity);
        return toDto(saved, departmentLabelMap(), Map.of(), Map.of());
    }

    /**
     * Updates one staff account. Only the supplied fields change; the role is
     * immutable so existing complaint authorizations cannot be silently
     * rewritten. Deactivating the last active administrator is refused, and
     * deactivating an account or changing its password revokes that account's
     * live sessions.
     */
    @Transactional(rollbackFor = Exception.class)
    public StaffDto updateStaff(Long id, StaffUpdateRequest request) {
        if (id == null) {
            throw new IllegalArgumentException("A staff id is required.");
        }
        if (request == null) {
            throw new IllegalArgumentException("A staff request is required.");
        }
        StaffUserEntity entity = staff.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown staff account: " + id));

        if (request.fullName() != null && !request.fullName().isBlank()) {
            entity.setFullName(requireText(request.fullName(), "Full name is required.", 100));
        }
        if (request.email() != null && !request.email().isBlank()) {
            String email = requireEmail(request.email());
            if (!email.equalsIgnoreCase(entity.getEmail())) {
                requireUniqueStaffEmail(email, entity.getId());
                entity.setEmail(email);
            }
        }
        if (request.mobile() != null) {
            String mobile = normalizeMobile(request.mobile());
            if (mobile == null) {
                entity.setMobile(null);
            } else if (!mobile.equals(entity.getMobile())) {
                requireUniqueMobile(mobile, entity.getId());
                entity.setMobile(mobile);
            }
        }
        if (request.designation() != null) {
            entity.setDesignation(trimToNull(request.designation(), 80));
        }
        if (request.department() != null && !request.department().isBlank()) {
            if (ROLE_ADMIN.equals(entity.getRole())) {
                throw new IllegalArgumentException("Administrator accounts are not assigned to a department.");
            }
            entity.setDepartment(requireActiveDepartment(request.department()));
        }
        boolean revokeSessions = false;
        if (request.status() != null && !request.status().isBlank()) {
            String status = normalizeStatus(request.status());
            if (STATUS_INACTIVE.equals(status) && ROLE_ADMIN.equals(entity.getRole())) {
                long activeAdmins = staff.countByRoleAndStatus(ROLE_ADMIN, STATUS_ACTIVE);
                if (activeAdmins <= 1) {
                    throw new IllegalArgumentException(
                            "The last active administrator cannot be deactivated. Create another administrator first.");
                }
            }
            if (!status.equals(entity.getStatus()) && STATUS_INACTIVE.equals(status)) {
                revokeSessions = true;
            }
            entity.setStatus(status);
        }
        if (request.password() != null && !request.password().isBlank()) {
            requireStrongPassword(request.password());
            entity.setPasswordHash(hasher.hash(request.password()));
            revokeSessions = true;
        }
        StaffUserEntity saved = staff.save(entity);
        if (revokeSessions) {
            sessions.deleteByAccountIdAndAccountRole(saved.getId(), saved.getRole());
        }
        return toDto(saved, departmentLabelMap(),
                countByOfficer(OPEN_ASSIGNMENTS_PER_OFFICER),
                countByOfficer(ALL_ASSIGNMENTS_PER_OFFICER));
    }

    private StaffDto toDto(StaffUserEntity s, Map<String, String> departmentLabels,
                           Map<Long, Long> assignedOpen, Map<Long, Long> assignedTotal) {
        String department = s.getDepartment();
        String label = department == null ? null
                : departmentLabels.getOrDefault(department, prettifyCode(department));
        return new StaffDto(
                s.getId(),
                s.getFullName(),
                s.getEmail(),
                s.getMobile(),
                s.getRole(),
                s.getDepartment(),
                label,
                s.getDesignation(),
                s.getStatus(),
                s.getCreatedAt() == null ? null : s.getCreatedAt().format(ISO),
                s.getUpdatedAt() == null ? null : s.getUpdatedAt().format(ISO),
                /* A detached row (no assigned id yet) has no assignment counts. */
                s.getId() == null ? 0L : assignedOpen.getOrDefault(s.getId(), 0L),
                s.getId() == null ? 0L : assignedTotal.getOrDefault(s.getId(), 0L));
    }

    private Map<String, String> departmentLabelMap() {
        Map<String, String> labels = new HashMap<>();
        for (DepartmentEntity d : departments.findAll()) {
            labels.put(d.getCode(), d.getDisplayName());
        }
        return labels;
    }

    /* ------------------------------------------------------------------
       Validation helpers
       ------------------------------------------------------------------ */

    /**
     * Resolves a department reference against the real directory, so
     * "Road Department", "ROAD" and ROAD_DEPARTMENT all reach the same row and
     * a token like GENERAL_ADMINISTRATION is preserved verbatim (it does not
     * end in _DEPARTMENT).
     */
    private DepartmentEntity resolveDepartment(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String raw = value.trim().toUpperCase().replaceAll("\\s+", "_").replace('-', '_');
        DepartmentEntity exact = departments.findById(raw).orElse(null);
        if (exact != null) {
            return exact;
        }
        String withSuffix = raw.endsWith("_DEPARTMENT") ? raw : raw + "_DEPARTMENT";
        return departments.findById(withSuffix).orElse(null);
    }

    private String requireActiveDepartment(String value) {
        DepartmentEntity department = resolveDepartment(value);
        if (department == null) {
            throw new IllegalArgumentException("Unknown department: " + value);
        }
        if (!STATUS_ACTIVE.equals(department.getStatus())) {
            throw new IllegalArgumentException("Department " + department.getCode() + " is not active.");
        }
        return department.getCode();
    }

    private void requireUniqueStaffEmail(String email, Long selfId) {
        if (staff.findByEmailIgnoreCase(email)
                .filter(existing -> !Objects.equals(existing.getId(), selfId))
                .isPresent()) {
            throw new IllegalArgumentException("A staff account with this email already exists.");
        }
        if (citizens.existsByEmailIgnoreCase(email)) {
            throw new IllegalArgumentException("A citizen account with this email already exists.");
        }
    }

    private void requireUniqueMobile(String mobile, Long selfId) {
        if (mobile == null) {
            return;
        }
        if (staff.findByMobile(mobile)
                .filter(existing -> !Objects.equals(existing.getId(), selfId))
                .isPresent()) {
            throw new IllegalArgumentException("A staff account with this mobile number already exists.");
        }
        if (citizens.existsByMobile(mobile)) {
            throw new IllegalArgumentException("A citizen account with this mobile number already exists.");
        }
    }

    private static void requireStrongPassword(String password) {
        if (password == null || !password.matches(PASSWORD_PATTERN)) {
            throw new IllegalArgumentException(
                    "Password must be at least 8 characters and include uppercase, lowercase and a digit.");
        }
    }

    private static String requireEmail(String value) {
        String email = value == null ? null : value.trim().toLowerCase();
        if (email == null || email.isBlank() || email.length() > 120 || !email.matches(EMAIL_PATTERN)) {
            throw new IllegalArgumentException("Enter a valid email address.");
        }
        return email;
    }

    private static String normalizeMobile(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String mobile = value.replaceAll("\\s|-", "");
        if (!mobile.matches(MOBILE_PATTERN)) {
            throw new IllegalArgumentException("Enter a valid 10-digit mobile number starting with 6 to 9.");
        }
        return mobile;
    }

    private static String requireText(String value, String message, int maxLength) {
        String text = value == null ? null : value.trim();
        if (text == null || text.isEmpty()) {
            throw new IllegalArgumentException(message);
        }
        if (text.length() > maxLength) {
            throw new IllegalArgumentException("Value must be " + maxLength + " characters or fewer.");
        }
        return text;
    }

    private static String trimToNull(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        if (text.isEmpty()) {
            return null;
        }
        if (text.length() > maxLength) {
            throw new IllegalArgumentException("Value must be " + maxLength + " characters or fewer.");
        }
        return text;
    }

    private static String normalizeRole(String value) {
        String role = value == null ? "" : value.trim().toUpperCase();
        if (!ROLE_OFFICER.equals(role) && !ROLE_ADMIN.equals(role)) {
            throw new IllegalArgumentException("Role must be OFFICER or ADMIN.");
        }
        return role;
    }

    private static String normalizeStatus(String value) {
        if (value == null || value.isBlank()) {
            return STATUS_ACTIVE;
        }
        String status = value.trim().toUpperCase();
        if (!STATUS_ACTIVE.equals(status) && !STATUS_INACTIVE.equals(status)) {
            throw new IllegalArgumentException("Status must be ACTIVE or INACTIVE.");
        }
        return status;
    }

    private static String prettifyCode(String code) {
        String[] parts = code.split("_");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1).toLowerCase());
        }
        return out.toString();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /* ------------------------------------------------------------------
       Count helpers
       ------------------------------------------------------------------ */

    /** First column = key, second column = count, for every grouped row. */
    private Map<String, Long> countByKey(String sql) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(sql)) {
            Object[] values = row.values().toArray();
            if (values.length < 2 || values[0] == null) {
                continue;
            }
            counts.put(String.valueOf(values[0]), asLong(values[1]));
        }
        return counts;
    }

    /** First column = officer id, second column = count, for every grouped row. */
    private Map<Long, Long> countByOfficer(String sql) {
        Map<Long, Long> counts = new LinkedHashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(sql)) {
            Object[] values = row.values().toArray();
            if (values.length < 2 || !(values[0] instanceof Number key)) {
                continue;
            }
            counts.put(key.longValue(), asLong(values[1]));
        }
        return counts;
    }

    private static long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
