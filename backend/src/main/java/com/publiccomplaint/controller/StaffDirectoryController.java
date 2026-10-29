package com.publiccomplaint.controller;

import com.publiccomplaint.api.UnauthorizedAccessException;
import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.auth.AuthService;
import com.publiccomplaint.auth.AuthToken;
import com.publiccomplaint.auth.StaffUserEntity;
import com.publiccomplaint.auth.StaffUserRepository;
import com.publiccomplaint.dto.ComplaintDtos.OfficerDto;
import com.publiccomplaint.dto.ComplaintDtos.OfficersResponse;
import java.util.ArrayList;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only officer directory backing the admin "Assign Officer" picker.
 *
 * <p>This is the staff directory only — it deliberately does not duplicate any
 * complaint API. The admin selects a real ACTIVE officer row from
 * {@code staff_portal.staff_users}, and the complaint API persists that id on
 * the complaint (see {@code ComplaintApiService.update}).</p>
 *
 * <p>Scope: admins may list any department (or all departments); an officer may
 * only list their own department; citizens get 401. Nothing is fabricated — an
 * empty department simply returns an empty list with a real {@code success}
 * envelope.</p>
 */
@RestController
@RequestMapping("/api/staff")
public class StaffDirectoryController {

    private final StaffUserRepository staff;
    private final AuthService auth;

    public StaffDirectoryController(StaffUserRepository staff, AuthService auth) {
        this.staff = staff;
        this.auth = auth;
    }

    private AccountPrincipal current(String header) {
        AccountPrincipal u = auth.authenticate(AuthToken.fromAuthorizationHeader(header));
        if (u == null) {
            throw new UnauthorizedAccessException("Authentication required.");
        }
        return u;
    }

    /** Lists assignable officers, optionally restricted to one department. */
    @GetMapping("/officers")
    public OfficersResponse officers(@RequestHeader(value = "Authorization", required = false) String header,
                                     @RequestParam(required = false) String department) {
        AccountPrincipal user = current(header);
        String role = user.getRole();
        String requested = normalize(department);

        if ("CITIZEN".equals(role)) {
            throw new UnauthorizedAccessException("Citizens cannot list staff accounts.");
        }

        String effective;
        if ("OFFICER".equals(role)) {
            /* An officer may only see the roster of their own department. */
            String own = canonicalDepartment(user.getDepartment());
            if (own == null || (requested != null && !own.equals(canonicalDepartment(requested)))) {
                return new OfficersResponse(true, "No officers in scope.", List.of());
            }
            effective = own;
        } else {
            effective = requested == null ? null : canonicalDepartment(requested);
        }

        List<StaffUserEntity> rows = effective == null
                ? staff.findByRoleAndStatusOrderByFullNameAsc("OFFICER", "ACTIVE")
                : staff.findByRoleAndDepartmentAndStatusOrderByFullNameAsc("OFFICER", effective, "ACTIVE");

        List<OfficerDto> result = new ArrayList<>();
        for (StaffUserEntity row : rows) {
            result.add(new OfficerDto(row.getId(), row.getFullName(), row.getEmail(),
                    row.getDepartment(), row.getDesignation()));
        }
        return new OfficersResponse(true, "Officers retrieved successfully.", result);
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Canonical token: a bare name gains the _DEPARTMENT suffix, an existing
     *  underscore-separated token (e.g. GENERAL_ADMINISTRATION) is preserved. */
    private static String canonicalDepartment(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String canonical = value.trim().toUpperCase()
                .replaceAll("\\s+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
        return canonical.contains("_") ? canonical : canonical + "_DEPARTMENT";
    }
}
