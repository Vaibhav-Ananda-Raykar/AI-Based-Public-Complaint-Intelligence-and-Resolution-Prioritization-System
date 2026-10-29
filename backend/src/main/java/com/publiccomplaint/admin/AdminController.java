package com.publiccomplaint.admin;

import com.publiccomplaint.analysis.AnalysisWorker;
import com.publiccomplaint.api.UnauthorizedAccessException;
import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.auth.AuthService;
import com.publiccomplaint.auth.AuthToken;
import com.publiccomplaint.dto.AdminDtos.DepartmentListResponse;
import com.publiccomplaint.dto.AdminDtos.DepartmentRequest;
import com.publiccomplaint.dto.AdminDtos.DepartmentResponse;
import com.publiccomplaint.dto.AdminDtos.StaffCreateRequest;
import com.publiccomplaint.dto.AdminDtos.StaffListResponse;
import com.publiccomplaint.dto.AdminDtos.StaffResponse;
import com.publiccomplaint.dto.AdminDtos.StaffUpdateRequest;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Super Admin management API. Every endpoint is restricted to an authenticated
 * {@code ADMIN} session and writes through {@link AdminService} to real
 * {@code staff_portal} rows, so department and officer administration is
 * persisted rather than simulated in the browser.
 *
 * <ul>
 *   <li>GET   /api/admin/departments        — directory + real usage counts</li>
 *   <li>POST  /api/admin/departments        — create a department</li>
 *   <li>PATCH /api/admin/departments/{code} — edit / activate / deactivate</li>
 *   <li>GET   /api/admin/staff              — filtered staff directory</li>
 *   <li>POST  /api/admin/staff              — create an officer/admin</li>
 *   <li>PATCH /api/admin/staff/{id}         — edit / assign / activate / deactivate</li>
 *   <li>GET   /api/admin/analysis/queue     — analysis backlog + provider status</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminService admin;
    private final AuthService auth;
    private final AnalysisWorker worker;

    public AdminController(AdminService admin, AuthService auth, AnalysisWorker worker) {
        this.admin = admin;
        this.auth = auth;
        this.worker = worker;
    }

    private AccountPrincipal currentAdmin(String header) {
        AccountPrincipal user = auth.authenticate(AuthToken.fromAuthorizationHeader(header));
        if (user == null) {
            throw new UnauthorizedAccessException("Authentication required.");
        }
        AdminService.requireAdmin(user);
        return user;
    }

    /**
     * Analysis queue state: how much work is waiting, how much failed, and which
     * provider/model this instance is using. Read from the durable job table, so
     * the numbers survive a restart and describe the real backlog rather than a
     * number held in memory by one process. Admin-only, like the rest of this
     * controller.
     */
    @GetMapping("/analysis/queue")
    public AnalysisQueueResponse analysisQueue(
            @RequestHeader(value = "Authorization", required = false) String header) {
        currentAdmin(header);
        return new AnalysisQueueResponse(true, "Analysis queue state retrieved successfully.",
                worker.snapshot());
    }

    /** Envelope for {@link #analysisQueue}. */
    public record AnalysisQueueResponse(boolean success, String message,
                                        AnalysisWorker.AnalysisQueueSnapshot queue) {
    }

    @GetMapping("/departments")
    public DepartmentListResponse departments(
            @RequestHeader(value = "Authorization", required = false) String header) {
        currentAdmin(header);
        return new DepartmentListResponse(true, "Departments retrieved successfully.",
                admin.listDepartments());
    }

    @PostMapping("/departments")
    public ResponseEntity<DepartmentResponse> createDepartment(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestBody DepartmentRequest request) {
        currentAdmin(header);
        return ResponseEntity.status(HttpStatus.CREATED).body(new DepartmentResponse(true,
                "Department created successfully.", admin.createDepartment(request)));
    }

    @PatchMapping("/departments/{code}")
    public DepartmentResponse updateDepartment(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable String code,
            @RequestBody DepartmentRequest request) {
        currentAdmin(header);
        return new DepartmentResponse(true, "Department updated successfully.",
                admin.updateDepartment(code, request));
    }

    @GetMapping("/staff")
    public StaffListResponse staff(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search) {
        currentAdmin(header);
        List<com.publiccomplaint.dto.AdminDtos.StaffDto> rows = admin.listStaff(role, department, status, search);
        return new StaffListResponse(true, "Staff accounts retrieved successfully.", rows);
    }

    @PostMapping("/staff")
    public ResponseEntity<StaffResponse> createStaff(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestBody StaffCreateRequest request) {
        currentAdmin(header);
        return ResponseEntity.status(HttpStatus.CREATED).body(new StaffResponse(true,
                "Staff account created successfully.", admin.createStaff(request)));
    }

    @PatchMapping("/staff/{id}")
    public StaffResponse updateStaff(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable Long id,
            @RequestBody StaffUpdateRequest request) {
        currentAdmin(header);
        return new StaffResponse(true, "Staff account updated successfully.",
                admin.updateStaff(id, request));
    }
}
