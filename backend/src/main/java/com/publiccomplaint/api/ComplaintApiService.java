package com.publiccomplaint.api;

import com.publiccomplaint.analysis.AnalysisJobEntity;
import com.publiccomplaint.analysis.AnalysisJobRepository;
import com.publiccomplaint.analysis.AnalysisResultWriter;
import com.publiccomplaint.analysis.ComplaintNumberAllocator;
import com.publiccomplaint.dto.ComplaintDtos.CommentDto;
import com.publiccomplaint.dto.ComplaintDtos.CommentsResponse;
import com.publiccomplaint.dto.ComplaintDtos.ComplaintDto;
import com.publiccomplaint.dto.ComplaintDtos.ComplaintPage;
import com.publiccomplaint.dto.ComplaintDtos.NameCount;
import com.publiccomplaint.dto.ComplaintDtos.RemarkDto;
import com.publiccomplaint.dto.ComplaintDtos.ResolutionDto;
import com.publiccomplaint.dto.ComplaintDtos.SimilarDto;
import com.publiccomplaint.dto.ComplaintDtos.StatsResponse;
import com.publiccomplaint.dto.ComplaintDtos.UpdateComplaintRequest;
import com.publiccomplaint.issue.IssueGroupingService;
import com.publiccomplaint.issue.IssueGroupingService.IssueSummary;
import com.publiccomplaint.model.Complaint;
import com.publiccomplaint.service.ComplaintValidator;
import com.publiccomplaint.service.DepartmentAssigner;
import com.publiccomplaint.service.SimilarityDetector;
import com.publiccomplaint.service.SimilarityDetector.SimilarMatch;
import com.publiccomplaint.service.ValidationException;
import com.publiccomplaint.storage.ComplaintCommentEntity;
import com.publiccomplaint.storage.ComplaintCommentRepository;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRemarkEntity;
import com.publiccomplaint.storage.ComplaintRemarkRepository;
import com.publiccomplaint.storage.ComplaintRepository;
import com.publiccomplaint.storage.StorageException;
import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.auth.AccountService;
import com.publiccomplaint.auth.OfficerDirectory;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * REST-layer service.
 *
 * <p><b>Writes</b> are persist-first: a submission is validated, stored and
 * queued for analysis in one transaction, and the AI provider is called
 * afterwards by {@code AnalysisWorker} — see {@link #submit}. <b>Reads</b>
 * (list/search/detail/similar/stats) come from actual stored database rows; the
 * database is the source of persistent complaint data.</p>
 */
@Service
public class ComplaintApiService {

    /** Largest page a caller may ask for; also the ceiling on server-side reads. */
    private static final int MAX_PAGE_SIZE = 500;
    /** Page size applied when the caller does not ask for one. */
    private static final int DEFAULT_PAGE_SIZE = 200;

    private final ComplaintRepository repository;
    private final ComplaintCommentRepository comments;
    private final ComplaintRemarkRepository remarks;
    private final ComplaintValidator validator;
    private final ComplaintNumberAllocator numbers;
    private final AnalysisJobRepository analysisJobs;
    /** Bounded retry budget recorded on each new job row. */
    private final int analysisMaxAttempts;
    /** How many of the most recent complaints a similarity scan compares against. */
    private final int similarityWindow;
    private final SimilarityDetector similarityDetector;
    private final IssueGroupingService grouping;
    private final AccountService accounts;
    private final DepartmentAssigner departmentAssigner;
    private final OfficerDirectory officers;
    private final JdbcTemplate jdbc;

    public ComplaintApiService(ComplaintRepository repository,
                               ComplaintCommentRepository comments,
                               ComplaintRemarkRepository remarks,
                               ComplaintValidator validator,
                               ComplaintNumberAllocator numbers,
                               AnalysisJobRepository analysisJobs,
                               SimilarityDetector similarityDetector,
                               IssueGroupingService grouping,
                               AccountService accounts,
                               DepartmentAssigner departmentAssigner,
                               OfficerDirectory officers,
                               JdbcTemplate jdbc,
                               @Value("${app.analysis.max-attempts:3}") int analysisMaxAttempts,
                               @Value("${app.similarity.candidate-window:500}") int similarityWindow) {
        this.repository = repository;
        this.comments = comments;
        this.remarks = remarks;
        this.validator = validator;
        this.numbers = numbers;
        this.analysisJobs = analysisJobs;
        this.analysisMaxAttempts = Math.max(1, analysisMaxAttempts);
        this.similarityWindow = Math.max(1, similarityWindow);
        this.similarityDetector = similarityDetector;
        this.grouping = grouping;
        this.accounts = accounts;
        this.departmentAssigner = departmentAssigner;
        this.officers = officers;
        this.jdbc = jdbc;
    }

    /**
     * Persist-first submission.
     *
     * <p>The complaint is validated and stored, and a durable analysis job is
     * enqueued in the <b>same transaction</b>: either both rows exist or neither
     * does, so an accepted complaint can never be left without its job. The AI
     * provider is not called here — {@code AnalysisWorker} does that — which is
     * why a slow or unavailable provider cannot hold this request open and a
     * crash during analysis cannot lose the submission.</p>
     *
     * <p>The reference number comes from an atomic database counter rather than
     * {@code MAX(id) + 1}, so simultaneous submissions cannot collide on the
     * primary key.</p>
     *
     * <p>The complaint also joins its <b>shared issue</b> here: an identical report
     * (same normalized text and location) is a duplicate by construction and is
     * linked immediately, while a report that only looks similar is left on its own
     * issue until the AI has produced the category that a similarity judgement
     * needs. This is what makes two citizens reporting the same pipeline leak one
     * issue with two reports instead of two unrelated complaints.</p>
     *
     * @return the stored complaint at {@code PENDING_ANALYSIS}; category,
     *         priority and department are filled in by the worker
     */
    @Transactional
    public ComplaintDto submit(String description, String location, AccountPrincipal user)
            throws ValidationException, StorageException {
        /* Same validator as the classic workflow: identical user-facing messages
           for empty/too short/too long text, shared instead of re-implemented. */
        String text = validator.validateAndNormalize(description);
        LocalDateTime now = LocalDateTime.now();
        String reference = numbers.nextReference();

        ComplaintEntity row = new ComplaintEntity();
        row.setId(reference);
        row.setUserId(user.getId());
        row.setDescription(text);
        row.setLocation(location == null ? "" : location.trim());
        row.setStatus(AnalysisResultWriter.PENDING_ANALYSIS);
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        row.setRelatedCount(0);
        repository.save(row);

        /* Same transaction as the insert: the report can never be stored without
           its issue membership. The claim below writes the issue onto the report
           BEFORE it is flushed, so the row enters the table once, already carrying
           its issue - a second write of the membership (and the deadlock it would
           bring under simultaneous submissions) never happens. */
        String groupId = grouping.claimForSubmission(row, now);

        AnalysisJobEntity job = new AnalysisJobEntity();
        job.setComplaintId(reference);
        job.setStatus(AnalysisJobEntity.PENDING);
        job.setAttempts(0);
        job.setMaxAttempts(analysisMaxAttempts);
        job.setNextAttemptAt(now);
        job.setCreatedAt(now);
        job.setUpdatedAt(now);
        analysisJobs.save(job);

        row.setUpdatedAt(now);
        repository.save(row);
        return ComplaintDtoMapper.from(row, user.getFullName(), null, null,
                grouping.summaryFor(groupId).orElse(null));
    }

    /**
     * SQL-backed search/filter (all parameters optional), one bounded page at a
     * time.
     *
     * <p>Every filter is pushed into the query — the database does the work and
     * returns at most {@link #MAX_PAGE_SIZE} rows, in a stable
     * newest-first order. The alternative (loading the register and filtering in
     * Java) costs memory proportional to the whole table and gets slower with
     * every complaint that is filed, so it is not used here.</p>
     *
     * @param limit  rows to return; null uses {@link #DEFAULT_PAGE_SIZE} and a
     *               larger value is clamped to {@link #MAX_PAGE_SIZE}
     * @param offset rows to skip (page * limit), never negative
     */
    public ComplaintPage search(String text, String status, String category,
                                String department, String priority,
                                Integer limit, Integer offset, AccountPrincipal user)
            throws StorageException {
        final int pageSize = limit == null ? DEFAULT_PAGE_SIZE : Math.min(Math.max(1, limit), MAX_PAGE_SIZE);
        int skip = offset == null ? 0 : Math.max(0, offset);
        try {
            var sort = Sort.by(Sort.Direction.DESC, "createdAt");
            /* PageRequest addresses whole pages, so an offset is snapped down to a
               page boundary and the effective offset is reported back in the
               response rather than silently returning a shifted page. */
            skip = (skip / pageSize) * pageSize;
            var pageable = PageRequest.of(skip / pageSize, pageSize, sort);
            String effectiveDepartment=normalize(department);
            if ("OFFICER".equals(user.getRole())) {
                String ownDepartment=canonicalDepartment(user.getDepartment());
                if (ownDepartment == null || (effectiveDepartment != null && !ownDepartment.equals(canonicalDepartment(effectiveDepartment)))) {
                    return new ComplaintPage(List.of(), 0L, pageSize, skip);
                }
                effectiveDepartment=ownDepartment;
            }
            var page = "CITIZEN".equals(user.getRole())
                    ? repository.searchByUser(user.getId(), normalize(text), normalize(status), normalize(category), effectiveDepartment, normalize(priority), pageable)
                    : repository.search(normalize(text), normalize(status), normalize(category), effectiveDepartment, normalize(priority), pageable);
            List<ComplaintEntity> rows = page.getContent();
            /* One name lookup for the whole page: each row is labelled with the
               citizen account its user_id references. */
            var citizenNames = accounts.citizenNames(rows.stream()
                    .map(ComplaintEntity::getUserId)
                    .filter(id -> id != null)
                    .distinct()
                    .toList());
            /* One shared-issue lookup for the whole page as well: the report count
               shown on every row must not cost a query per row. */
            Map<String, IssueSummary> issues = grouping.summariesFor(rows.stream()
                    .map(ComplaintEntity::getIssueGroupId)
                    .filter(java.util.Objects::nonNull)
                    .distinct()
                    .toList());
            List<ComplaintDto> result = new ArrayList<>();
            for (ComplaintEntity row : rows) {
                result.add(ComplaintDtoMapper.from(row, citizenNames.get(row.getUserId()),
                        null, null, issues.get(row.getIssueGroupId())));
            }
            return new ComplaintPage(result, page.getTotalElements(), pageSize, skip);
        } catch (RuntimeException e) {
            throw new StorageException("Unable to search complaints in the database.", e);
        }
    }

    /**
     * One complaint by id, enriched with the staff remark trail and resolution note.
     *
     * @param staffView true for an officer/admin caller. A citizen never receives
     *                  internal notes: that is enforced here, on the server, instead
     *                  of relying on a frontend filter.
     */
    public ComplaintDto get(String id, boolean staffView) throws StorageException {
        try {
            ComplaintEntity row = repository.findById(id)
                    .orElseThrow(() -> new ComplaintNotFoundException(id));
            return ComplaintDtoMapper.from(row, citizenName(row.getUserId()),
                    remarkDtos(id, staffView), resolutionDto(row),
                    grouping.summaryFor(row.getIssueGroupId()).orElse(null));
        } catch (ComplaintNotFoundException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new StorageException("Unable to load complaint " + id + " from the database.", e);
        }
    }

    /** Display name of the citizen who filed one complaint, or null when unknown. */
    private String citizenName(Long userId) {
        if (userId == null) {
            return null;
        }
        return accounts.citizenNames(List.of(userId)).get(userId);
    }

    /**
     * Stored department remarks for one complaint, oldest first. Internal notes are
     * included only for staff callers, so a private note about a complaint can never
     * be read by the citizen who filed it.
     */
    private List<RemarkDto> remarkDtos(String complaintId, boolean includeInternal) {
        DateTimeFormatter fmt = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        List<RemarkDto> result = new ArrayList<>();
        for (ComplaintRemarkEntity r : remarks.findByComplaintIdOrderByCreatedAtAscIdAsc(complaintId)) {
            if (r.isInternal() && !includeInternal) {
                continue;
            }
            result.add(new RemarkDto(r.getId(), r.getAuthorName(), r.getBody(),
                    r.getCreatedAt() == null ? null : r.getCreatedAt().format(fmt)));
        }
        return result;
    }

    /** Resolution note of one stored row, or null when not yet resolved. */
    private static ResolutionDto resolutionDto(ComplaintEntity row) {
        if (row.getResolutionText() == null || row.getResolutionText().isBlank()) {
            return null;
        }
        return new ResolutionDto(row.getResolutionText(), row.getResolutionBy(),
                row.getResolutionAt() == null ? null : row.getResolutionAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
    }

    /**
     * Partial staff update (PATCH): status, category, priority, department,
     * department remark, and/or the resolution note. Officers may only touch
     * complaints routed to their own department; admins may update any
     * complaint. Every change is persisted in the {@code complaints} row and
     * remarks in {@code complaint_remarks}; the response returns the enriched
     * row so the UI renders real data, not optimistic state.
     */
    @Transactional(rollbackFor = Exception.class)
    public ComplaintDto update(String id, UpdateComplaintRequest request, AccountPrincipal user) throws StorageException {
        if (request == null) {
            throw new IllegalArgumentException("An update request is required.");
        }
        if (user == null || !("ADMIN".equals(user.getRole()) || "OFFICER".equals(user.getRole()))) {
            throw new UnauthorizedAccessException("Only authorized staff can update complaints.");
        }
        /* Department officers may work a complaint, but only administrators
           may change its classification, priority, routing, or assignment. */
        if ("OFFICER".equals(user.getRole())
                && (hasText(request.category()) || hasText(request.priority())
                    || hasText(request.department()) || request.assignedOfficerId() != null)) {
            throw new UnauthorizedAccessException(
                    "Officers may update status, remarks, and resolution details only.");
        }
        try {
            ComplaintEntity row = repository.findById(id)
                    .orElseThrow(() -> new ComplaintNotFoundException(id));
            if ("OFFICER".equals(user.getRole())) {
                String own = canonicalDepartment(user.getDepartment());
                if (own == null || !own.equals(canonicalDepartment(row.getDepartment()))) {
                    throw new UnauthorizedAccessException(
                            "You are not allowed to update complaints outside your department.");
                }
            }
            boolean changed = false;
            /* A status change is shared: it is applied to the whole issue (and only
               then to this report) at the end of the method, so every citizen
               following one of the reports sees the same status. */
            String requestedStatus = null;
            if (request.status() != null && !request.status().isBlank()) {
                requestedStatus = staffStatus(request.status());
                changed = true;
            }
            String remarkText = null;
            if (request.remark() != null && !request.remark().isBlank()) {
                remarkText = request.remark().trim();
                if (remarkText.length() > 2000) {
                    throw new IllegalArgumentException("Remark must be 2000 characters or fewer.");
                }
                changed = true;
            }
            if (request.internalNote() != null && !request.internalNote().isBlank()) {
                String text = request.internalNote().trim();
                if (text.length() > 2000) {
                    throw new IllegalArgumentException("Internal note must be 2000 characters or fewer.");
                }
                /* Staff-only: stored as an internal remark and filtered out of every
                   citizen response. It is never shared with the rest of the issue. */
                ComplaintRemarkEntity note = new ComplaintRemarkEntity();
                note.setComplaintId(row.getId());
                note.setAuthorName(user.getFullName());
                note.setBody(text);
                note.setInternal(true);
                note.setCreatedAt(LocalDateTime.now());
                remarks.save(note);
                changed = true;
            }
            boolean departmentProvided = request.department() != null && !request.department().isBlank();
            if (request.category() != null && !request.category().isBlank()) {
                var category = com.publiccomplaint.model.Category.fromString(request.category());
                if (category.isEmpty()) {
                    throw new IllegalArgumentException("Unknown category: " + request.category());
                }
                row.setCategory(category.get().name());
                /* Correcting the category re-routes the complaint to the
                   deterministic department of that category (the admin UI
                   promises this); an explicit department in the same request
                   wins over the re-route below. */
                if (!departmentProvided) {
                    row.setDepartment(departmentAssigner.assignDepartment(category.get()));
                }
                changed = true;
            }
            if (request.priority() != null && !request.priority().isBlank()) {
                try {
                    row.setPriorityLevel(com.publiccomplaint.model.PriorityLevel
                            .valueOf(request.priority().trim().toUpperCase()).name());
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("Unknown priority: " + request.priority());
                }
                changed = true;
            }
            if (departmentProvided) {
                String department = canonicalDepartment(request.department());
                requireDepartment(department, request.department());
                row.setDepartment(department);
                changed = true;
            }
            /* Officer assignment: the admin picks a real ACTIVE officer from
               staff_portal.staff_users. The officer's own department drives (or
               must match) the complaint's department, so a complaint can never
               be assigned to an officer outside the department it is routed to.
               An explicit 0 clears a previous assignment. */
            if (request.assignedOfficerId() != null) {
                Long officerId = request.assignedOfficerId();
                if (officerId.longValue() == 0L) {
                    row.setAssignedOfficerId(null);
                    row.setAssignedOfficerName(null);
                    row.setAssignedAt(null);
                } else {
                    OfficerDirectory.Officer officer = requireOfficer(officerId);
                    if (!departmentProvided) {
                        row.setDepartment(canonicalDepartment(officer.department()));
                    } else if (!canonicalDepartment(officer.department()).equals(row.getDepartment())) {
                        throw new IllegalArgumentException(
                                officer.fullName() + " does not belong to " + row.getDepartment() + ".");
                    }
                    row.setAssignedOfficerId(officer.id());
                    row.setAssignedOfficerName(officer.fullName());
                    row.setAssignedAt(LocalDateTime.now());
                    /* Assigning is a workflow step: unless the request names a
                       status explicitly, the complaint is now ASSIGNED. */
                    if (requestedStatus == null) {
                        requestedStatus = "ASSIGNED";
                    }
                }
                changed = true;
            }
            if (request.resolution() != null && !request.resolution().isBlank()) {
                String text = request.resolution().trim();
                if (text.length() > 1000) {
                    throw new IllegalArgumentException("Resolution must be 1000 characters or fewer.");
                }
                row.setResolutionText(text);
                // Resolution attribution is server-derived to prevent spoofing.
                row.setResolutionBy(user.getFullName());
                row.setResolutionAt(LocalDateTime.now());
                changed = true;
            }
            if (!changed) {
                throw new IllegalArgumentException("No updatable fields were provided.");
            }
            LocalDateTime now = LocalDateTime.now();
            /* A staff decision that moves the report out of review resolves the
               review question, so its reason must not linger on the detail page.
               The reason is never used as the complaint heading. */
            if (requestedStatus != null && !"REVIEW_REQUIRED".equals(requestedStatus)) {
                row.setReviewReason(null);
            }
            row.setUpdatedAt(now);
            ComplaintEntity saved = repository.save(row);
            String groupId = saved.getIssueGroupId();

            if (requestedStatus != null && groupId != null) {
                /* One authoritative status for the issue: the group is updated and
                   every member report follows, so the change is visible to all the
                   citizens who reported this issue. A status remark travels with it
                   as part of the shared (citizen-visible) timeline. */
                grouping.propagateStatus(groupId, requestedStatus, user.getFullName(),
                        user.getRole(), remarkText, now);
            } else if (requestedStatus != null) {
                saved.setStatus(requestedStatus);
                saved.setUpdatedAt(now);
                saved = repository.save(saved);
                if (remarkText != null) {
                    writeRemark(saved.getId(), remarkText, user.getFullName(), false, now);
                }
            } else if (remarkText != null) {
                writeRemark(saved.getId(), remarkText, user.getFullName(), false, now);
                if (groupId != null) {
                    grouping.propagateStatusIfBehind(groupId, now);
                }
            }
            boolean adminFieldsTouched = request.category() != null || request.priority() != null
                    || departmentProvided || request.assignedOfficerId() != null;
            if (groupId != null && adminFieldsTouched) {
                /* An admin override is an issue-level correction: the corrected
                   category, routing or priority label applies to every report of the
                   same issue. */
                grouping.propagateClassification(groupId,
                        request.category() != null ? saved.getCategory() : null,
                        saved.getDepartment(),
                        request.priority() != null ? saved.getPriorityLevel() : null,
                        user.getFullName(), user.getRole(), now);
            }
            if (groupId != null && request.assignedOfficerId() != null) {
                grouping.propagateAssignment(groupId, saved.getAssignedOfficerId(),
                        saved.getAssignedOfficerName(), now);
            }
            return ComplaintDtoMapper.from(saved, citizenName(saved.getUserId()),
                    remarkDtos(id, true), resolutionDto(saved),
                    grouping.summaryFor(saved.getIssueGroupId()).orElse(null));
        } catch (ComplaintNotFoundException | UnauthorizedAccessException | IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new StorageException("Unable to update complaint " + id + " in the database.", e);
        }
    }

    /** Stores one citizen-visible remark; author identity comes from the session. */
    private void writeRemark(String complaintId, String text, String author, boolean internal,
                             LocalDateTime now) {
        ComplaintRemarkEntity remark = new ComplaintRemarkEntity();
        remark.setComplaintId(complaintId);
        // Author identity always comes from the authenticated session;
        // never trust a display name supplied by the client.
        remark.setAuthorName(author);
        remark.setBody(text);
        remark.setInternal(internal);
        remark.setCreatedAt(now);
        remarks.save(remark);
    }

    /**
     * Staff workflow status tokens (lowercase frontend vocabulary) mapped onto
     * the stored uppercase tokens; the classic domain enum only knows
     * OPEN/ANALYZED, so staff statuses are stored as their own tokens and the
     * similarity engine treats them as ANALYZED.
     */
    private static String staffStatus(String value) {
        String token = value.trim().toUpperCase().replace(' ', '_').replace('-', '_');
        return switch (token) {
            case "SUBMITTED", "OPEN", "ANALYZED", "UNDER_REVIEW", "ASSIGNED", "IN_PROGRESS",
                 "RESOLVED", "CLOSED", "REJECTED", "REVIEW_REQUIRED" -> token;
            default -> throw new IllegalArgumentException("Unknown status: " + value);
        };
    }

    public Long ownerId(String id) throws StorageException {
        try { return repository.findById(id).map(ComplaintEntity::getUserId).orElseThrow(() -> new ComplaintNotFoundException(id)); }
        catch (ComplaintNotFoundException e) { throw e; }
        catch (RuntimeException e) { throw new StorageException("Unable to read complaint owner.", e); }
    }

    /**
     * Potentially related complaints for one stored complaint (classic
     * {@code SimilarityDetector}; matches are "potentially related", never
     * confirmed duplicates — docs/07 rule 32).
     */
    public List<SimilarDto> similar(String id, AccountPrincipal user) throws StorageException {
        try {
            ComplaintEntity targetRow = repository.findById(id)
                    .orElseThrow(() -> new ComplaintNotFoundException(id));
            Complaint target = repository.toDomain(targetRow);
            /* Bounded candidate window (most recently updated complaints) instead
               of the whole register: recurrence search is inherently O(candidates)
               per request, so an unbounded scan would make this endpoint slower
               every month. The window is configurable
               (app.similarity.candidate-window) and the limitation is documented
               in docs/13_PERFORMANCE_AND_RELIABILITY.md. */
            var candidates=repository.recentAll(PageRequest.of(0, similarityWindow)).stream()
                    .map(repository::toDomain)
                    .toList();
            if ("OFFICER".equals(user.getRole())) {
                String ownDepartment=canonicalDepartment(user.getDepartment());
                if (ownDepartment == null || !ownDepartment.equals(canonicalDepartment(targetRow.getDepartment()))) return List.of();
                candidates=candidates.stream().filter(c -> c.getAnalysisResult()
                        .map(a -> ownDepartment.equals(canonicalDepartment(a.getDepartment()))).orElse(false)).toList();
            }
            List<SimilarMatch> matches = similarityDetector.findRelatedComplaints(target, candidates);
            List<SimilarDto> result = new ArrayList<>();
            for (SimilarMatch match : matches) {
                Complaint candidate = match.getComplaint();
                /* A citizen may learn that other reports of the same issue exist and
                   how strongly they match, but never read another citizen's private
                   text or location. Staff (who investigate the issue) keep the
                   evidence. */
                boolean staffView = !"CITIZEN".equals(user.getRole());
                result.add(new SimilarDto(
                        candidate.getId(),
                        staffView ? candidate.getDescription() : null,
                        staffView ? candidate.getLocation() : null,
                        candidate.getAnalysisResult()
                                .map(a -> a.getCategory().name()).orElse(null),
                        candidate.getStatus().name(),
                        candidate.getCreatedAt().toString(),
                        match.getTextScore(),
                        match.getCombinedScore()));
            }
            return result;
        } catch (ComplaintNotFoundException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new StorageException("Unable to load related complaints from the database.", e);
        }
    }

    /**
     * Comments for one complaint, oldest first. Citizens may only read
     * comments on their own complaints; officers/admins may read any.
     */
    public CommentsResponse getComments(String id, AccountPrincipal user) throws StorageException {
        try {
            ComplaintEntity row = repository.findById(id)
                    .orElseThrow(() -> new ComplaintNotFoundException(id));
            requireCommentReadAccess(row, user);
            List<CommentDto> result = new ArrayList<>();
            DateTimeFormatter fmt = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
            for (ComplaintCommentEntity c : comments.findByComplaintIdOrderByCreatedAtAscIdAsc(id)) {
                String author = null;
                if (c.getUserId() != null) {
                    author = accounts.requireCitizen(c.getUserId()).getFullName();
                }
                result.add(new CommentDto(c.getId(), c.getComplaintId(), c.getUserId(),
                        author, c.getBody(),
                        c.getCreatedAt() == null ? null : c.getCreatedAt().format(fmt)));
            }
            return new CommentsResponse(true, "Comments retrieved successfully.", result);
        } catch (ComplaintNotFoundException | UnauthorizedAccessException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new StorageException("Unable to load comments from the database.", e);
        }
    }

    /**
     * Adds a citizen comment. Persisted in complaint_comments; the response
     * carries the stored row so the UI renders real data, not optimistic text.
     */
    public CommentsResponse addComment(String id, String body, AccountPrincipal user) throws StorageException {
        if (user == null || !"CITIZEN".equals(user.getRole())) {
            throw new UnauthorizedAccessException("Only citizens can add comments. Staff should use complaint remarks.");
        }
        try {
            ComplaintEntity row = repository.findById(id)
                    .orElseThrow(() -> new ComplaintNotFoundException(id));
            if (!Objects.equals(user.getId(), row.getUserId())) {
                throw new UnauthorizedAccessException("You can only comment on your own complaints.");
            }
            String text = body == null ? "" : body.trim();
            if (text.isEmpty()) {
                throw new IllegalArgumentException("Comment cannot be empty.");
            }
            if (text.length() > 2000) {
                throw new IllegalArgumentException("Comment must be 2000 characters or fewer.");
            }
            ComplaintCommentEntity comment = new ComplaintCommentEntity();
            comment.setComplaintId(row.getId());
            comment.setUserId(user.getId());
            comment.setBody(text);
            comment.setCreatedAt(LocalDateTime.now());
            ComplaintCommentEntity saved = comments.save(comment);
            String author = user.getFullName();
            DateTimeFormatter fmt = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
            CommentDto dto = new CommentDto(saved.getId(), saved.getComplaintId(), saved.getUserId(),
                    author, saved.getBody(),
                    saved.getCreatedAt() == null ? null : saved.getCreatedAt().format(fmt));
            return new CommentsResponse(true, "Comment added successfully.", List.of(dto));
        } catch (ComplaintNotFoundException | UnauthorizedAccessException | IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new StorageException("Unable to save the comment.", e);
        }
    }

    /** Enforces ownership for citizens and department scope for officers. */
    private void requireCommentReadAccess(ComplaintEntity row, AccountPrincipal user) {
        if (user == null) {
            throw new UnauthorizedAccessException("Authentication required.");
        }
        if ("CITIZEN".equals(user.getRole())) {
            if (!Objects.equals(user.getId(), row.getUserId())) {
                throw new UnauthorizedAccessException("You are not allowed to view this complaint.");
            }
            return;
        }
        if ("OFFICER".equals(user.getRole())) {
            String own = canonicalDepartment(user.getDepartment());
            if (own == null || !own.equals(canonicalDepartment(row.getDepartment()))) {
                throw new UnauthorizedAccessException("You are not allowed to view complaints outside your department.");
            }
            return;
        }
        if (!"ADMIN".equals(user.getRole())) {
            throw new UnauthorizedAccessException("Your account cannot access complaint comments.");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** Dashboard aggregates computed by SQL group-bys over stored rows. */
    public StatsResponse stats() throws StorageException {
        try {
            List<NameCount> byStatus = toCounts(repository.countByStatus());
            long analyzed = byStatus.stream()
                    .filter(n -> "ANALYZED".equals(n.name()))
                    .mapToLong(NameCount::count)
                    .sum();
            long open = byStatus.stream()
                    .filter(n -> "OPEN".equals(n.name()))
                    .mapToLong(NameCount::count)
                    .sum();
            return new StatsResponse(true, "Dashboard statistics",
                    repository.count(), analyzed, open,
                    byStatus,
                    toCounts(repository.countByCategory()),
                    toCounts(repository.countByPriorityLevel()));
        } catch (RuntimeException e) {
            throw new StorageException("Unable to compute dashboard statistics.", e);
        }
    }

    private static List<NameCount> toCounts(List<Object[]> rows) {
        List<NameCount> counts = new ArrayList<>();
        for (Object[] row : rows) {
            counts.add(new NameCount(
                    row[0] == null ? "(none)" : String.valueOf(row[0]),
                    (Long) row[1]));
        }
        return counts;
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * Canonical department token: whitespace becomes an underscore and a bare
     * name gets the _DEPARTMENT suffix, while a token that already contains an
     * underscore is preserved (GENERAL_ADMINISTRATION must not be rewritten).
     */
    private static String canonicalDepartment(String value) {
        if (value == null || value.isBlank()) return null;
        String canonical = value.trim().toUpperCase()
                .replaceAll("\\s+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
        return canonical.contains("_") ? canonical : canonical + "_DEPARTMENT";
    }


    /**
     * Resolves an assignable officer through the shared directory. Only an ACTIVE
     * OFFICER row in {@code staff_portal.staff_users} can be assigned; anything else
     * is a validation error, and a database failure surfaces as a storage error
     * rather than a silent no-op.
     */
    private OfficerDirectory.Officer requireOfficer(Long officerId) {
        return officers.findActive(officerId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No active officer account with id " + officerId + "."));
    }

    /**
     * Assignment guard: a department is storable only when it exists in
     * {@code staff_portal.departments}, the table behind the officer accounts.
     * The canonical form ("Road Department" → ROAD_DEPARTMENT) is checked; a
     * database failure surfaces as a storage error, not a validation error.
     */
    private void requireDepartment(String canonicalCode, String supplied) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM staff_portal.departments WHERE code = ?",
                Integer.class, canonicalCode);
        if (count == null || count == 0) {
            throw new IllegalArgumentException("Unknown department: " + supplied);
        }
    }
}
