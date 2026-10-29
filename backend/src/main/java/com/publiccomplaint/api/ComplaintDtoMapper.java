package com.publiccomplaint.api;

import com.publiccomplaint.dto.ComplaintDtos.ComplaintDto;
import com.publiccomplaint.dto.ComplaintDtos.RemarkDto;
import com.publiccomplaint.dto.ComplaintDtos.ResolutionDto;
import com.publiccomplaint.issue.IssueGroupingService.IssueSummary;
import com.publiccomplaint.storage.ComplaintEntity;

/**
 * Maps a stored {@code complaints} row (the persisted aggregate of
 * {@code database/schema_setup.sql}) to its API representation. Kept as a plain
 * static mapper: pure data reshaping with no business rules.
 *
 * <p>The optional {@link IssueSummary} adds the shared-issue facts (report counts,
 * the issue's authoritative status, the group-level priority and assignment). It
 * carries counts and issue-level data only - never another citizen's identity -
 * so the same mapping is safe for citizens, officers and administrators.</p>
 */
public final class ComplaintDtoMapper {

    private ComplaintDtoMapper() {
    }

    /** Base mapping without staff annotations or shared-issue data. */
    public static ComplaintDto from(ComplaintEntity e) {
        return from(e, null, null, null, null);
    }

    /** Base mapping including the filing citizen's display name. */
    public static ComplaintDto from(ComplaintEntity e, String citizenName) {
        return from(e, citizenName, null, null, null);
    }

    /** Full mapping including the staff remark trail and resolution note. */
    public static ComplaintDto from(ComplaintEntity e, java.util.List<RemarkDto> remarks,
                                    ResolutionDto resolution) {
        return from(e, null, remarks, resolution, null);
    }

    /** Full mapping including the issue the report belongs to. */
    public static ComplaintDto from(ComplaintEntity e, String citizenName,
                                    java.util.List<RemarkDto> remarks, ResolutionDto resolution,
                                    IssueSummary issue) {
        return new ComplaintDto(
                e.getId(),
                e.getDescription(),
                e.getLocation(),
                e.getStatus(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null,
                e.getUpdatedAt() != null ? e.getUpdatedAt().toString() : null,
                e.getAnalyzedAt() != null ? e.getAnalyzedAt().toString() : null,
                e.getCategory(),
                e.getProblemType(),
                e.getAnalysisLocation(),
                e.getSeverity(),
                e.getUrgency(),
                e.getSafetyRisk(),
                e.getAffectedPeople(),
                e.getDepartment(),
                e.getSummary(),
                e.getSuggestedAction(),
                e.getPriorityScore(),
                e.getPriorityLevel(),
                e.getRelatedCount(),
                remarks,
                resolution,
                e.getAssignedOfficerId(),
                e.getAssignedOfficerName(),
                e.getAssignedAt() != null ? e.getAssignedAt().toString() : null,
                citizenName,
                e.getIssueGroupId(),
                issue == null ? null : issue.status(),
                issue == null ? 1 : issue.reportCount(),
                issue == null ? 1 : issue.reporterCount(),
                e.getGroupLinkState(),
                e.getGroupLinkScore(),
                e.getSafetyOverride(),
                e.getReviewReason());
    }
}
