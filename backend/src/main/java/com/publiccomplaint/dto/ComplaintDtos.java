package com.publiccomplaint.dto;

import java.util.List;

/**
 * Request/response payloads of the complaint REST API. Field names use the
 * camelCase vocabulary of the project's storage format (SDD section 26:
 * problemType, safetyRisk, affectedPeople, ...) and the static frontend.
 * Conversion between rows/aggregate and DTO lives in the service/mapper
 * classes.
 */
public final class ComplaintDtos {

    private ComplaintDtos() {
    }

    /** POST /api/complaints request body. */
    public record SubmitRequest(String description, String location) {
    }

    /**
     * Response envelope for list, detail, and submit endpoints.
     *
     * <p>{@code analysisStatus} is only meaningful for a submission and is
     * null everywhere else: it tells the client whether the complaint was
     * analysed as part of the request ({@code ANALYZED}) or accepted and queued
     * for the asynchronous worker ({@code PENDING_ANALYSIS}). The three-argument
     * convenience constructor keeps every existing call site unchanged.</p>
     */
    public record ComplaintResponse(
            boolean success,
            String message,
            List<ComplaintDto> complaints,
            String analysisStatus,
            Long total) {

        /** Envelope for reads, where no analysis state is being reported. */
        public ComplaintResponse(boolean success, String message, List<ComplaintDto> complaints) {
            this(success, message, complaints, null, null);
        }

        /** Envelope for a submission, which reports the processing status. */
        public ComplaintResponse(boolean success, String message, List<ComplaintDto> complaints,
                                 String analysisStatus) {
            this(success, message, complaints, analysisStatus, null);
        }

        /** Envelope for a paged list, which also reports how many rows matched. */
        public ComplaintResponse(boolean success, String message, List<ComplaintDto> complaints,
                                 long total) {
            this(success, message, complaints, null, total);
        }
    }

    /**
     * One bounded page of complaints. A list endpoint never returns an unbounded
     * result set: the caller either asks for a page or gets the server default,
     * and {@code total} says how many rows matched so the caller knows there is
     * more to fetch.
     */
    public record ComplaintPage(List<ComplaintDto> complaints, long total, int limit, int offset) {
    }

    /** One complaint (aggregate row + analysis + priority + assignment). */
    public record ComplaintDto(
            String id,
            String description,
            String location,
            String status,
            String createdAt,
            String updatedAt,
            String analyzedAt,
            String category,
            String problemType,
            String analysisLocation,
            Integer severity,
            String urgency,
            String safetyRisk,
            Integer affectedPeople,
            String department,
            String summary,
            String suggestedAction,
            Integer priorityScore,
            String priorityLevel,
            Integer relatedCount,
            java.util.List<RemarkDto> remarks,
            ResolutionDto resolution,
            /* Assignment: the officer (staff_users row) handling the complaint
               and when the admin assigned it; null until assigned. */
            Long assignedOfficerId,
            String assignedOfficerName,
            String assignedAt,
            /* Filing citizen: the full_name of the citizen_portal.citizen_users
               row referenced by the complaint's user_id. Resolved per read by
               the service (never a column on the complaint row) and null when
               the complaint has no owner or the account no longer exists. */
            String citizenName,
            /* ---- Shared issue (duplicate grouping, see docs/12_API_REFERENCE.md) ----
               The issue this report belongs to and the issue-level facts every
               portal shows: how many reports make it up, how many DIFFERENT
               citizens filed them (the number the priority contribution counts),
               and the issue's authoritative status, which is the status every
               citizen tracking one of the reports sees.

               Counts only: never another citizen's name, contact details, account
               id, evidence or private text, so the same payload is safe for every
               role. `status` above remains this report's own workflow token (a
               report whose analysis is still queued reads as PENDING_ANALYSIS),
               while `issueStatus` is the shared truth. */
            String issueGroupId,
            String issueStatus,
            int reportCount,
            int reporterCount,
            /* How this report joined the issue (LEADER/SUBMITTED/AUTO/CONFIRMED/
               MANUAL/SPLIT/MIGRATED) and the similarity score that justified an
               automatic link, so the admin list can show match confidence. */
            String issueLinkState,
            Integer issueLinkScore,
            /* Deterministic safety marker (STRUCTURAL_COLLAPSE /
               ELECTRICAL_HAZARD), null for an ordinary AI classification. It is
               separate from the AI's category/severity and from the workflow
               status, so the admin panel can explain why a report is CRITICAL. */
            String safetyOverride,
            /* Why a human must review this report, if it is in the review
               workflow. Never used as the complaint heading. */
            String reviewReason) {
    }

    /** GET /api/complaints/stats response (dashboard aggregates). */
    public record StatsResponse(
            boolean success,
            String message,
            long total,
            long analyzed,
            long open,
            List<NameCount> byStatus,
            List<NameCount> byCategory,
            List<NameCount> byPriority) {
    }

    /** One staff remark attached to a complaint (by/from come from the row). */
    public record RemarkDto(
            Long id,
            String by,
            String text,
            String date) {
    }

    /** Staff resolution note attached to a complaint. */
    public record ResolutionDto(
            String text,
            String by,
            String date) {
    }

    /**
     * Request body for PATCH /api/complaints/{id}. Every field is optional.
     * {@code assignedOfficerId} is the staff_users id of the officer to assign
     * the complaint to; an explicit {@code 0} clears a previous assignment.
     * Assigning moves the complaint to ASSIGNED unless {@code status} is sent in
     * the same request. Admin-only fields ({@code category}, {@code priority},
     * {@code department}, {@code assignedOfficerId}) are rejected for officers,
     * and {@code remarkBy}/{@code resolutionBy} are ignored in favour of the
     * authenticated account.
     */
    public record UpdateComplaintRequest(
            String status,
            String category,
            String priority,
            String department,
            String remark,
            String remarkBy,
            String resolution,
            String resolutionBy,
            Long assignedOfficerId,
            /* Staff-only note. It is stored as an internal remark and is filtered
               out of every citizen-facing response; `remark` above stays part of
               the citizen-visible timeline (and is shared with every report of the
               same issue when the status changes). */
            String internalNote) {
    }

    /** One assignable officer (GET /api/staff/officers). */
    public record OfficerDto(
            Long id,
            String fullName,
            String email,
            String department,
            String designation) {
    }

    /** Response envelope for GET /api/staff/officers. */
    public record OfficersResponse(
            boolean success,
            String message,
            List<OfficerDto> officers) {
    }

    /** One aggregate row (status/category/priority label + count). */
    public record NameCount(String name, long count) {
    }

    /** Request body for POST /api/complaints/{id}/comments. */
    public record AddCommentRequest(String body) {
    }

    /** One citizen comment (list + add responses). */
    public record CommentDto(
            Long id,
            String complaintId,
            Long userId,
            String authorName,
            String body,
            String createdAt) {
    }

    /** Response envelope for the comments endpoints. */
    public record CommentsResponse(
            boolean success,
            String message,
            List<CommentDto> comments) {
    }

    /** GET /api/complaints/{id}/similar response. */
    public record SimilarResponse(
            boolean success,
            String message,
            List<SimilarDto> complaints) {
    }

    /** One potentially related complaint with its similarity scores. */
    public record SimilarDto(
            String id,
            String description,
            String location,
            String category,
            String status,
            String createdAt,
            int textScore,
            int combinedScore) {
    }
}
