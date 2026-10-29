package com.publiccomplaint.analysis;

import com.publiccomplaint.issue.IssueGroupingService;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRepository;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional entry point for the analysis outcome of one complaint.
 *
 * <p>This lives in its own bean on purpose: {@code @Transactional} is applied by
 * a proxy, so a private or self-invoked method inside the worker would silently
 * run without a transaction. The write itself is delegated to
 * {@link IssueGroupingService#applyAnalysisResult}, which joins this transaction -
 * so the analysis columns, the issue membership, the recalculated issue priority
 * and the shared status all commit together or not at all.</p>
 *
 * <p>Failure means "nothing was written": the report stays
 * {@code PENDING_ANALYSIS}, the queue retries it, and once the attempts are spent
 * {@link #markNeedsReview} routes it to an administrator instead of showing an
 * unclassified complaint as if it had been classified. Nothing here ever claims
 * that duplicate detection succeeded when it did not run.</p>
 */
@Component
public class AnalysisResultWriter {

    private static final Logger log = LoggerFactory.getLogger(AnalysisResultWriter.class);

    /** Status a complaint carries between being accepted and being analysed. */
    public static final String PENDING_ANALYSIS = IssueGroupingService.PENDING_ANALYSIS;
    /** Status a successfully analysed complaint moves to. */
    public static final String ANALYZED = "ANALYZED";
    /** Status used when analysis failed for good, so an administrator reviews it. */
    public static final String REVIEW_REQUIRED = "REVIEW_REQUIRED";

    private final ComplaintRepository complaints;
    private final IssueGroupingService grouping;

    public AnalysisResultWriter(ComplaintRepository complaints, IssueGroupingService grouping) {
        this.complaints = complaints;
        this.grouping = grouping;
    }

    /**
     * Writes the analysis onto its report, links the report to the issue the
     * evidence points at, and recalculates that issue's priority and shared status.
     *
     * @return true when this call performed the transition, false when the report
     *         had already been analysed (or was moved on by staff) in the meantime
     */
    @Transactional
    public boolean applyAnalysis(String complaintId, AIAnalysisResult analysis) {
        return grouping.applyAnalysisResult(complaintId, analysis);
    }

    /**
     * Same transactional write, additionally recording why a human must review
     * the result (for example a deterministic safety classification applied
     * because the AI provider failed). The reason is stored separately from the
     * complaint's description and summary.
     */
    @Transactional
    public boolean applyAnalysis(String complaintId, AIAnalysisResult analysis, String reviewReason) {
        return grouping.applyAnalysisResult(complaintId, analysis, reviewReason);
    }

    /**
     * Flags a complaint whose analysis failed permanently. The complaint stays
     * visible and trackable (it was saved at submission time) but is routed to
     * the administrator review queue instead of being shown as if it had been
     * classified.
     */
    @Transactional
    public boolean markNeedsReview(String complaintId) {
        return markNeedsReview(complaintId, null);
    }

    /**
     * Flags a complaint for human review and stores the reason in its own
     * column. The complaint's text is untouched, and the reason is not written
     * into the AI summary or used as a heading.
     */
    @Transactional
    public boolean markNeedsReview(String complaintId, String reason) {
        ComplaintEntity row = complaints.findById(complaintId).orElse(null);
        if (row == null || !PENDING_ANALYSIS.equalsIgnoreCase(row.getStatus())) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        row.setStatus(REVIEW_REQUIRED);
        row.setReviewReason(reason == null || reason.isBlank()
                ? null : reason.trim().length() > 300
                        ? reason.trim().substring(0, 300) : reason.trim());
        row.setUpdatedAt(now);
        complaints.save(row);
        /* The shared issue follows its report into review, so an administrator sees a
           whole issue that needs attention rather than one stray report. */
        grouping.propagateStatusIfBehind(row.getIssueGroupId(), now);
        log.info("Complaint {} flagged REVIEW_REQUIRED after its analysis failed.", complaintId);
        return true;
    }
}
