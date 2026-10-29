package com.publiccomplaint.controller;

import com.publiccomplaint.api.ComplaintApiService;
import com.publiccomplaint.dto.ComplaintDtos.AddCommentRequest;
import com.publiccomplaint.dto.ComplaintDtos.ComplaintDto;
import com.publiccomplaint.dto.ComplaintDtos.CommentDto;
import com.publiccomplaint.dto.ComplaintDtos.CommentsResponse;
import com.publiccomplaint.dto.ComplaintDtos.ComplaintResponse;
import com.publiccomplaint.dto.ComplaintDtos.SimilarResponse;
import com.publiccomplaint.dto.ComplaintDtos.StatsResponse;
import com.publiccomplaint.dto.ComplaintDtos.SubmitRequest;
import com.publiccomplaint.dto.ComplaintDtos.UpdateComplaintRequest;
import com.publiccomplaint.storage.StorageException;
import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.auth.AuthService;
import com.publiccomplaint.auth.AuthToken;
import com.publiccomplaint.api.UnauthorizedAccessException;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Complaint REST API (Phase 2 integration layer).
 *
 * <ul>
 *   <li>POST   /api/complaints          — validate → store → queue analysis (201)</li>
 *   <li>GET    /api/complaints          — paged list with search/filters</li>
 *   <li>GET    /api/complaints/{id}     — one stored complaint</li>
 *   <li>GET    /api/complaints/{id}/similar — potentially related complaints</li>
 *   <li>GET    /api/complaints/stats    — dashboard aggregates from stored rows</li>
 * </ul>
 *
 * <p>Every response uses the shared envelope (success/message/data payload)
 * so the static frontend consumes one predictable shape.</p>
 */
@RestController
@RequestMapping("/api/complaints")
public class ComplaintController {

    private static final Logger log = LoggerFactory.getLogger(ComplaintController.class);

    /**
     * How many times one submission may be run before a database deadlock is
     * reported to the caller. Storing a report also writes the shared-issue
     * claim for its text, so two simultaneous submissions can deadlock on that
     * claim (InnoDB: "Deadlock found when trying to get lock") - a normal
     * outcome under concurrency whose documented remedy is to run the
     * transaction again.
     */
    private static final int SUBMIT_ATTEMPTS = 4;

    private final ComplaintApiService service;
    private final AuthService auth;

    public ComplaintController(ComplaintApiService service, AuthService auth) {
        this.service = service; this.auth = auth;
    }

    private AccountPrincipal current(String header) {
        AccountPrincipal u = auth.authenticate(AuthToken.fromAuthorizationHeader(header));
        if (u == null) throw new UnauthorizedAccessException("Authentication required.");
        return u;
    }

    /**
     * Submits a complaint.
     *
     * <p>Persist-first: the complaint is validated and stored, a durable
     * analysis job is enqueued in the same transaction, and the request returns
     * immediately with {@code analysisStatus = PENDING_ANALYSIS}. The AI provider
     * is called by the background worker, never by this request, so a slow or
     * unavailable provider cannot hold the citizen's request open or lose the
     * submission.</p>
     */
    @PostMapping
    public ResponseEntity<ComplaintResponse> submit(@RequestHeader(value = "Authorization", required=false) String header, @RequestBody SubmitRequest request)
            throws com.publiccomplaint.service.ValidationException, StorageException {
        if (request == null || request.description() == null) {
            // Description is the one mandatory field; the classic validator
            // produces the user-facing message for empty/short/long text.
            throw new com.publiccomplaint.service.ValidationException(
                    "Please enter a complaint description.");
        }
        var dto = submitWithDeadlockRetry(request.description(), request.location(), current(header));
        return ResponseEntity.status(HttpStatus.CREATED).body(
                new ComplaintResponse(true,
                        "Complaint received and queued for analysis. You will be notified as soon as "
                                + "it is classified and routed.",
                        List.of(dto), com.publiccomplaint.analysis.AnalysisResultWriter.PENDING_ANALYSIS));
    }

    /**
     * Runs one submission, retrying the whole transaction when the database
     * reports a lock conflict or a deadlock.
     *
     * <p>The retry lives here, outside {@code ComplaintApiService.submit}, on
     * purpose: that method is the transaction boundary, so a retry from inside it
     * would re-run the work in a transaction the database has already marked as
     * doomed. Each attempt is a fresh, complete transaction, and the failed
     * attempt rolled back in full - so a retry can neither duplicate the
     * complaint nor lose it. Without this a citizen filing during a burst gets a
     * 500 for a report that was never stored, which is what the concurrent
     * submission measurement caught.</p>
     *
     * <p>{@link ConcurrencyFailureException} is Spring's translation of the whole
     * family InnoDB can raise here - a deadlock ({@code 1213}), a lock wait
     * timeout ({@code 1205}) or a failed lock attempt - so the retry covers each
     * of them without also retrying an ordinary validation or storage error.</p>
     */
    private ComplaintDto submitWithDeadlockRetry(String description, String location,
                                                 AccountPrincipal user)
            throws com.publiccomplaint.service.ValidationException, StorageException {
        for (int attempt = 1; ; attempt++) {
            try {
                return service.submit(description, location, user);
            } catch (ConcurrencyFailureException conflict) {
                if (attempt >= SUBMIT_ATTEMPTS) {
                    /* Retries spent: report the failure rather than pretend the
                       complaint was stored. */
                    throw conflict;
                }
                try {
                    /* Audible on purpose: a retried submission is how an operator
                       notices lock contention before it becomes a 500. */
                    log.warn("Submission hit a database lock conflict (attempt {}/{}); "
                            + "running the transaction again.", attempt, SUBMIT_ATTEMPTS);
                    /* Short, growing pause so the transaction holding the
                       conflicting lock can finish and commit. */
                    Thread.sleep(20L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw conflict;
                }
            }
        }
    }

    /**
     * Lists complaints with optional search text and filters, one bounded page at
     * a time. {@code limit} defaults to 200 and is capped at 500; {@code offset}
     * skips whole pages. {@code total} in the response says how many rows matched
     * in the database, so a caller can page rather than read everything.
     */
    @GetMapping
    public ComplaintResponse list(
            @RequestHeader(value="Authorization", required=false) String header,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset) throws StorageException {
        var page = service.search(search, status, category, department, priority,
                limit, offset, current(header));
        return new ComplaintResponse(true, "Complaints retrieved successfully.",
                page.complaints(), page.total());
    }    /**
     * Returns one stored complaint by id. A citizen gets their own report plus the
     * safe shared-issue facts (how many citizens reported the issue and its shared
     * status); internal staff notes are filtered out server-side for that role.
     */
    @GetMapping("/{id}")
    public ComplaintResponse get(@RequestHeader(value = "Authorization", required=false) String header, @PathVariable String id) throws StorageException {
        var user=current(header); var dto=service.get(id, !"CITIZEN".equals(user.getRole()));
        if ("CITIZEN".equals(user.getRole()) && !Objects.equals(user.getId(), service.ownerId(id))) throw new UnauthorizedAccessException("You are not allowed to view this complaint.");
        if ("OFFICER".equals(user.getRole()) && !sameDepartment(user.getDepartment(), dto.department())) throw new UnauthorizedAccessException("You are not allowed to view complaints outside your department.");
        return new ComplaintResponse(true, "Complaint retrieved successfully.", List.of(dto));
    }

    /**
     * Partial staff update (status, category, priority, department, remark,
     * resolution). Officers are restricted to their own department inside the
     * service; admins may update any complaint.
     */
    @PatchMapping("/{id}")
    public ComplaintResponse update(@RequestHeader(value="Authorization", required=false) String header,
                                    @PathVariable String id,
                                    @RequestBody UpdateComplaintRequest request) throws StorageException {
        var user = current(header);
        if (!("ADMIN".equals(user.getRole()) || "OFFICER".equals(user.getRole()))) {
            throw new UnauthorizedAccessException("Only authorized staff can update complaints.");
        }
        var dto = service.update(id, request, user);
        return new ComplaintResponse(true, "Complaint updated successfully.", List.of(dto));
    }

    /**
     * Potentially related complaints for one id. The wording follows SDD
     * sections 23-24: similarity is never presented as a confirmed duplicate.
     */
    @GetMapping("/{id}/similar")
    public SimilarResponse similar(@RequestHeader(value="Authorization", required=false) String header, @PathVariable String id) throws StorageException {
        AccountPrincipal user = current(header);
        var dto = service.get(id, !"CITIZEN".equals(user.getRole()));
        if ("CITIZEN".equals(user.getRole())
                && !Objects.equals(user.getId(), service.ownerId(id))) {
            throw new UnauthorizedAccessException("You are not allowed to view this complaint.");
        }
        if ("OFFICER".equals(user.getRole())
                && !sameDepartment(user.getDepartment(), dto.department())) {
            throw new UnauthorizedAccessException("You are not allowed to view complaints outside your department.");
        }
        return new SimilarResponse(true, "Similar complaints detected.", service.similar(id, user));
    }

    /**
     * Citizen comments on one complaint, oldest first. Citizens can only
     * read comments on their own complaints; officers/admins any.
     */
    @GetMapping("/{id}/comments")
    public CommentsResponse getComments(@RequestHeader(value="Authorization", required=false) String header,
                                        @PathVariable String id) throws StorageException {
        return service.getComments(id, current(header));
    }

    /** Adds a comment for the signed-in user; persists to complaint_comments. */
    @PostMapping("/{id}/comments")
    public ResponseEntity<CommentsResponse> addComment(@RequestHeader(value="Authorization", required=false) String header,
                                                       @PathVariable String id,
                                                       @RequestBody AddCommentRequest request) throws StorageException {
        if (request == null || request.body() == null || request.body().isBlank()) {
            throw new IllegalArgumentException("Comment cannot be empty.");
        }
        CommentsResponse response = service.addComment(id, request.body(), current(header));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /** Dashboard aggregates computed from stored database rows. */
    @GetMapping("/stats")
    public StatsResponse stats() throws StorageException {
        return service.stats();
    }

    private static boolean sameDepartment(String left, String right) {
        return left != null && right != null && canonicalDepartment(left).equals(canonicalDepartment(right));
    }

    /**
     * Canonical department token. Whitespace becomes an underscore and a bare
     * name gets the _DEPARTMENT suffix, but a token that already contains an
     * underscore is preserved verbatim — the previous implementation stripped
     * every non-alphanumeric character, so GENERAL_ADMINISTRATION became
     * GENERALADMINISTRATION_DEPARTMENT and never matched a stored complaint.
     */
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
