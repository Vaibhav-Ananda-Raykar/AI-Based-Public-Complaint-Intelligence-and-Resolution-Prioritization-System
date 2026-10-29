package com.publiccomplaint.dto;

import java.util.List;

/**
 * Request/response payloads of the shared-issue API ({@code /api/issues}).
 *
 * <p>An <b>issue</b> is one public problem that citizens reported, possibly
 * several times. The complaint API ({@code /api/complaints}) stays report-level -
 * one row per citizen submission - while this API is issue-level: one row per
 * shared issue, with the report count next to it. That distinction is what stops
 * a duplicated issue from appearing (and being counted) several times in the
 * admin and officer lists.</p>
 *
 * <p>Every payload here is deliberately free of other citizens' identities: a
 * report inside an issue is described by its reference, category, severity,
 * timestamps and link evidence. Only an administrator - who is allowed to review
 * the reports of an issue - additionally receives the filing citizen's display
 * name.</p>
 */
public final class IssueDtos {

    private IssueDtos() {
    }

    /** One shared issue as it appears in a list. */
    public record IssueDto(
            String id,
            String status,
            String category,
            String department,
            Integer severity,
            Integer priorityScore,
            String priorityLevel,
            /** No reports yet waiting for a decision on this issue. */
            long pendingMatchCount,
            /** Reports linked to this issue (each report is one citizen submission). */
            int reportCount,
            /** Distinct citizen accounts behind those reports; drives the priority. */
            int reporterCount,
            /** Reports that joined automatically and are not confirmed by an admin yet. */
            int unconfirmedReportCount,
            /** Strongest similarity score that linked a report automatically (null if none). */
            Integer matchScore,
            Long assignedOfficerId,
            String assignedOfficerName,
            String assignedAt,
            String createdAt,
            String updatedAt) {
    }

    /** One report of a shared issue, without any other citizen's identity. */
    public record IssueReportDto(
            String id,
            String status,
            String category,
            String problemType,
            Integer severity,
            String urgency,
            String safetyRisk,
            String location,
            Integer priorityScore,
            String priorityLevel,
            /** LEADER / SUBMITTED / AUTO / CONFIRMED / MANUAL / SPLIT / MIGRATED. */
            String linkState,
            /** Similarity score that justified an automatic link. */
            Integer linkScore,
            String createdAt,
            String updatedAt,
            /** Filing citizen's display name; administrators only, null otherwise. */
            String reportedBy) {
    }

    /** One grouping decision from the audit trail. */
    public record IssueEventDto(
            String type,
            String actor,
            String actorRole,
            String reason,
            String detail,
            String at) {
    }

    /** An uncertain match waiting for an administrator's decision. */
    public record IssueCandidateDto(
            long id,
            String complaintId,
            String complaintSummary,
            String candidateGroupId,
            int textScore,
            int combinedScore,
            String state,
            String createdAt,
            String decidedAt,
            String decidedBy,
            String decisionReason) {
    }

    /** Issue detail: the issue, its reports, its audit trail and its open questions. */
    public record IssueDetailDto(
            IssueDto issue,
            List<IssueReportDto> reports,
            List<IssueEventDto> history,
            List<IssueCandidateDto> pendingMatches) {
    }

    /** Response envelope for the issue list. */
    public record IssueListResponse(
            boolean success,
            String message,
            List<IssueDto> issues,
            long total) {
    }

    /** Response envelope for one issue. */
    public record IssueDetailResponse(
            boolean success,
            String message,
            IssueDetailDto issue) {
    }

    /** Response envelope for the review queue. */
    public record IssueCandidateListResponse(
            boolean success,
            String message,
            List<IssueCandidateDto> candidates) {
    }

    /**
     * Request body for PATCH /api/issues/{id}: the same shared workflow fields as a
     * complaint update, but applied to the whole issue (every report follows).
     * {@code remark} is citizen-visible and is written to the timeline of every
     * report; {@code internalNote} stays with the staff.
     */
    public record IssueUpdateRequest(
            String status,
            String category,
            String priority,
            String department,
            String remark,
            String internalNote,
            Long assignedOfficerId) {
    }

    /** Request body for POST /api/issues/merge. */
    public record IssueMergeRequest(String sourceIssueId, String targetIssueId, String reason) {
    }

    /** Request body for POST /api/issues/{id}/split. */
    public record IssueSplitRequest(List<String> complaintIds, String reason) {
    }

    /** Request body for confirming/rejecting a match (reason is required to confirm/reject). */
    public record IssueDecisionRequest(String reason) {
    }
}
