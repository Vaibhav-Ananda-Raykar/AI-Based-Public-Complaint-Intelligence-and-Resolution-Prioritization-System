package com.publiccomplaint.issue;

import com.publiccomplaint.api.UnauthorizedAccessException;
import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.auth.AuthService;
import com.publiccomplaint.auth.AuthToken;
import com.publiccomplaint.dto.IssueDtos.IssueCandidateListResponse;
import com.publiccomplaint.dto.IssueDtos.IssueDecisionRequest;
import com.publiccomplaint.dto.IssueDtos.IssueDetailResponse;
import com.publiccomplaint.dto.IssueDtos.IssueListResponse;
import com.publiccomplaint.dto.IssueDtos.IssueMergeRequest;
import com.publiccomplaint.dto.IssueDtos.IssueSplitRequest;
import com.publiccomplaint.dto.IssueDtos.IssueUpdateRequest;
import com.publiccomplaint.storage.StorageException;
import java.time.LocalDateTime;
import java.util.Locale;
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
 * Shared-issue API.
 *
 * <ul>
 *   <li>GET   /api/issues                      — one row per ISSUE (with its report count)</li>
 *   <li>GET   /api/issues/{id}                 — one issue: reports, audit trail, open questions</li>
 *   <li>GET   /api/issues/review               — uncertain matches awaiting a decision (admin)</li>
 *   <li>PATCH /api/issues/{id}                 — shared status / classification / assignment</li>
 *   <li>POST  /api/issues/merge                — merge two issues (admin)</li>
 *   <li>POST  /api/issues/{id}/split           — separate reports into a new issue (admin)</li>
 *   <li>POST  /api/issues/candidates/{id}/confirm — confirm an uncertain match (admin)</li>
 *   <li>POST  /api/issues/candidates/{id}/reject  — reject an uncertain match (admin)</li>
 * </ul>
 *
 * <p>Authorization is enforced here and must mirror the complaint API exactly:
 * administrators manage every issue, department officers may work only the issues
 * of their own department and may change only the fields the complaint API allows
 * them to change, and citizens have no issue-level access at all - they read their
 * own reports (which carry the safe shared-issue facts) through
 * {@code /api/complaints}.</p>
 */
@RestController
@RequestMapping("/api/issues")
public class IssueController {

    private final IssueQueryService issues;
    private final IssueGroupingService grouping;
    private final AuthService auth;

    public IssueController(IssueQueryService issues, IssueGroupingService grouping,
                           AuthService auth) {
        this.issues = issues;
        this.grouping = grouping;
        this.auth = auth;
    }

    private AccountPrincipal current(String header) {
        AccountPrincipal user = auth.authenticate(AuthToken.fromAuthorizationHeader(header));
        if (user == null) {
            throw new UnauthorizedAccessException("Authentication required.");
        }
        return user;
    }

    /** Staff only: a citizen's own reports already carry the issue facts they may see. */
    private AccountPrincipal currentStaff(String header) {
        AccountPrincipal user = current(header);
        if (!isStaff(user)) {
            throw new UnauthorizedAccessException(
                    "Issue-level access is limited to administrators and department officers.");
        }
        return user;
    }

    private AccountPrincipal currentAdmin(String header) {
        AccountPrincipal user = current(header);
        if (!"ADMIN".equals(user.getRole())) {
            throw new UnauthorizedAccessException(
                    "Only administrators can merge, split or review issues.");
        }
        return user;
    }

    private static boolean isStaff(AccountPrincipal user) {
        return user != null && ("ADMIN".equals(user.getRole()) || "OFFICER".equals(user.getRole()));
    }

    /** Officer scope: their own department; administrators are unscoped. */
    private static String scopeOf(AccountPrincipal user) {
        if (!"OFFICER".equals(user.getRole())) {
            return null;
        }
        String own = canonical(user.getDepartment());
        if (own == null) {
            /* An officer without a department has no scope: an empty list, never the
               whole register (same rule as the complaint list). */
            return "__NO_DEPARTMENT__";
        }
        return own;
    }

    @GetMapping
    public IssueListResponse list(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset) throws StorageException {
        AccountPrincipal user = currentStaff(header);
        String scope = scopeOf(user);
        if ("__NO_DEPARTMENT__".equals(scope)) {
            return new IssueListResponse(true, "Issues retrieved successfully.", java.util.List.of(), 0L);
        }
        var page = issues.search(search, status, category, department, priority, scope, limit, offset);
        return new IssueListResponse(true,
                "Issues retrieved successfully. Each row is one shared issue; reportCount says how "
                        + "many citizen reports it groups.", page.issues(), page.total());
    }

    @GetMapping("/review")
    public IssueCandidateListResponse review(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestParam(required = false) Integer limit) {
        currentAdmin(header);
        return new IssueCandidateListResponse(true,
                "Uncertain matches retrieved successfully.", issues.reviewQueue(limit));
    }

    @GetMapping("/{id}")
    public ResponseEntity<IssueDetailResponse> detail(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable String id) throws StorageException {
        AccountPrincipal user = currentStaff(header);
        String scope = scopeOf(user);
        if ("__NO_DEPARTMENT__".equals(scope)) {
            throw new UnauthorizedAccessException("Your account is not scoped to a department.");
        }
        var detail = issues.detail(id, "ADMIN".equals(user.getRole()), scope);
        if (detail == null) {
            throw new IssueNotFoundException(id);
        }
        return ResponseEntity.ok(new IssueDetailResponse(true, "Issue retrieved successfully.", detail));
    }

    /**
     * Updates the SHARED state of an issue. A status change moves every report of the
     * issue, so all the citizens who reported it see the same status; a citizen-visible
     * remark is added to every report's timeline, while an internal note stays in the
     * staff-only audit trail.
     */
    @PatchMapping("/{id}")
    public IssueDetailResponse update(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable String id,
            @RequestBody IssueUpdateRequest request) throws StorageException {
        AccountPrincipal user = currentStaff(header);
        if (request == null) {
            throw new IllegalArgumentException("An update request is required.");
        }
        String scope = scopeOf(user);
        if ("__NO_DEPARTMENT__".equals(scope)) {
            throw new UnauthorizedAccessException("Your account is not scoped to a department.");
        }
        IssueGroupingService.IssueSummary before = grouping.summaryFor(id)
                .orElseThrow(() -> new IssueNotFoundException(id));
        if (scope != null && !scope.equals(canonical(before.department()))) {
            throw new UnauthorizedAccessException(
                    "You are not allowed to update issues outside your department.");
        }
        if (!"ADMIN".equals(user.getRole())
                && ((request.category() != null && !request.category().isBlank())
                    || (request.priority() != null && !request.priority().isBlank())
                    || (request.department() != null && !request.department().isBlank())
                    || request.assignedOfficerId() != null)) {
            throw new UnauthorizedAccessException(
                    "Officers may update the status, remarks and resolution of an issue only.");
        }

        LocalDateTime now = LocalDateTime.now();
        String actor = user.getFullName();
        boolean changed = false;
        String status = null;
        if (request.status() != null && !request.status().isBlank()) {
            status = workflowStatus(request.status());
            changed = true;
        }
        String remark = request.remark() == null || request.remark().isBlank()
                ? null : request.remark().trim();
        if (remark != null && remark.length() > 2000) {
            throw new IllegalArgumentException("Remark must be 2000 characters or fewer.");
        }
        if (status != null) {
            grouping.propagateStatus(id, status, actor, user.getRole(), remark, now);
            changed = true;
        } else if (remark != null) {
            grouping.shareRemark(id, remark, actor, user.getRole(), now);
            changed = true;
        }
        if (request.internalNote() != null && !request.internalNote().isBlank()) {
            String note = request.internalNote().trim();
            if (note.length() > 2000) {
                throw new IllegalArgumentException("Internal note must be 2000 characters or fewer.");
            }
            grouping.recordEvent(id, null, IssueGroupEventEntity.INTERNAL_NOTE, actor, user.getRole(),
                    note, "staff-only note", now);
            changed = true;
        }
        String category = request.category() == null || request.category().isBlank()
                ? null : com.publiccomplaint.model.Category.fromString(request.category())
                        .map(c -> c.name())
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Unknown category: " + request.category()));
        String department = request.department() == null || request.department().isBlank()
                ? null : canonical(request.department());
        String priority = request.priority() == null || request.priority().isBlank()
                ? null : priorityLevel(request.priority());
        if (category != null || department != null || priority != null) {
            grouping.propagateClassification(id, category, department, priority, actor,
                    user.getRole(), now);
            changed = true;
        }
        if (request.assignedOfficerId() != null) {
            /* An explicit 0 clears the assignment; any other value must be an active
               officer of the department the issue is routed to. */
            grouping.assignOfficer(id, request.assignedOfficerId(), now);
            changed = true;
        }
        if (!changed) {
            throw new IllegalArgumentException("No updatable fields were provided.");
        }
        var detail = issues.detail(id, true, null);
        return new IssueDetailResponse(true, "Issue updated successfully.", detail);
    }

    @PostMapping("/merge")
    public IssueDetailResponse merge(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestBody IssueMergeRequest request) throws StorageException {
        AccountPrincipal user = currentAdmin(header);
        if (request == null || request.sourceIssueId() == null || request.targetIssueId() == null) {
            throw new IllegalArgumentException(
                    "A merge requires sourceIssueId and targetIssueId.");
        }
        grouping.merge(request.sourceIssueId().trim(), request.targetIssueId().trim(),
                request.reason(), user);
        return new IssueDetailResponse(true, "Issues merged successfully.",
                issues.detail(request.targetIssueId().trim(), true, null));
    }

    @PostMapping("/{id}/split")
    public IssueDetailResponse split(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable String id,
            @RequestBody IssueSplitRequest request) throws StorageException {
        AccountPrincipal user = currentAdmin(header);
        if (request == null || request.complaintIds() == null || request.complaintIds().isEmpty()) {
            throw new IllegalArgumentException("A split requires the reports to separate.");
        }
        grouping.split(id, request.complaintIds(), request.reason(), user);
        return new IssueDetailResponse(true, "Issue split successfully.",
                issues.detail(id, true, null));
    }

    @PostMapping("/candidates/{id}/confirm")
    public IssueCandidateListResponse confirm(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable long id,
            @RequestBody(required = false) IssueDecisionRequest request) {
        AccountPrincipal user = currentAdmin(header);
        grouping.confirmCandidate(id, request == null ? null : request.reason(), user);
        return new IssueCandidateListResponse(true, "Match confirmed: the reports are now one issue.",
                issues.reviewQueue(null));
    }

    @PostMapping("/candidates/{id}/reject")
    public IssueCandidateListResponse reject(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable long id,
            @RequestBody(required = false) IssueDecisionRequest request) {
        AccountPrincipal user = currentAdmin(header);
        grouping.rejectCandidate(id, request == null ? null : request.reason(), user);
        return new IssueCandidateListResponse(true, "Match rejected: the reports stay separate.",
                issues.reviewQueue(null));
    }

    /** Workflow status token, validated against the same vocabulary as the complaint API. */
    private static String workflowStatus(String value) {
        String token = value.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        if (!IssueGroupingService.isWorkflowStatus(token)) {
            throw new IllegalArgumentException("Unknown status: " + value);
        }
        return token;
    }

    private static String priorityLevel(String value) {
        try {
            return com.publiccomplaint.model.PriorityLevel
                    .valueOf(value.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown priority: " + value);
        }
    }

    private static String canonical(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String canonical = value.trim().toUpperCase(Locale.ROOT)
                .replaceAll("\\s+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
        return canonical.contains("_") ? canonical : canonical + "_DEPARTMENT";
    }
}
