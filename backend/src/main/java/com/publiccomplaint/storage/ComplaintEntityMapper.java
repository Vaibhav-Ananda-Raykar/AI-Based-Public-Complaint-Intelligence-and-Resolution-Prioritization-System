package com.publiccomplaint.storage;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Complaint;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.model.SafetyOverride;
import java.time.LocalDateTime;

/**
 * Maps the classic {@link Complaint} aggregate to the {@code complaints} row
 * defined by {@code database/schema_setup.sql} (and back via
 * {@link ComplaintRepository#toDomain}). The inverse direction lives on the
 * repository so both stay next to their counterparts.
 *
 * <p>{@code analyzed_at} records when the analysis was persisted (the domain
 * model does not carry the instant separately); {@code related_count} is
 * written by the caller once similarity detection has produced the recurrence
 * input the priority formula consumed.</p>
 *
 * <p>{@link #applyAnalysisFields} is public because two callers write the very
 * same columns: the classic single-pass workflow ({@link #toEntity}) and the
 * asynchronous analysis worker. Keeping one copy of the column mapping is what
 * stops the two paths from drifting apart.</p>
 */
public final class ComplaintEntityMapper {

    private ComplaintEntityMapper() {
    }

    static ComplaintEntity toEntity(Complaint complaint) {
        if (complaint == null) {
            throw new IllegalArgumentException("complaint must not be null");
        }
        ComplaintEntity e = new ComplaintEntity();
        e.setId(complaint.getId());
        e.setDescription(complaint.getDescription());
        e.setLocation(complaint.getLocation());
        e.setStatus(complaint.getStatus().name());
        e.setCreatedAt(complaint.getCreatedAt());
        e.setUpdatedAt(LocalDateTime.now());
        complaint.getAnalysisResult().ifPresentOrElse(analysis -> {
            complaint.getPriorityResult().ifPresent(priority -> {
                applyAnalysisFields(e, analysis, priority, null, null, LocalDateTime.now());
            });
        }, () -> {
            // unanalyzed: all analysis/priority columns stay null (CHECK pair)
        });
        return e;
    }

    /**
     * Writes the analysis + priority columns of one row.
     *
     * @param target       the row to update (existing or brand new)
     * @param analysis     validated AI analysis with the deterministic department
     * @param priority     deterministic priority result, or {@code null} to leave
     *                     the priority columns untouched while the issue-level
     *                     priority is still being recalculated (the grouping
     *                     service writes them from the shared issue)
     * @param relatedCount recurrence input, or {@code null} to leave the column
     *                     untouched (used by the classic workflow, which sets it
     *                     afterwards from the similarity detector)
     * @param status       new workflow status, or {@code null} to leave it
     * @param when         timestamp for {@code analyzed_at}/{@code updated_at}
     */
    public static void applyAnalysisFields(ComplaintEntity target,
                                           AIAnalysisResult analysis,
                                           PriorityResult priority,
                                           Integer relatedCount,
                                           String status,
                                           LocalDateTime when) {
        target.setAnalyzedAt(when);
        target.setUpdatedAt(when);
        target.setCategory(analysis.getCategory().name());
        target.setProblemType(analysis.getProblemType());
        target.setAnalysisLocation(analysis.getLocation());
        target.setSeverity(analysis.getSeverity());
        target.setUrgency(analysis.getUrgency().name());
        target.setSafetyRisk(analysis.getSafetyRisk().name());
        target.setAffectedPeople(analysis.getAffectedPeople());
        target.setDepartment(analysis.getDepartment());
        target.setSummary(analysis.getSummary());
        target.setSuggestedAction(analysis.getSuggestedAction());
        /* NONE is stored as NULL so ordinary AI-classified rows carry no marker. */
        target.setSafetyOverride(analysis.getSafetyOverride() == SafetyOverride.NONE
                ? null : analysis.getSafetyOverride().name());
        if (priority != null) {
            target.setPriorityScore(priority.getScore());
            target.setPriorityLevel(priority.getLevel().name());
        }
        if (relatedCount != null) {
            target.setRelatedCount(relatedCount);
        }
        if (status != null) {
            target.setStatus(status);
        }
    }
}
