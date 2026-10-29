package com.publiccomplaint.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.publiccomplaint.issue.IssueGroupingService;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * The analysis writer is the transactional entry point of the pipeline: it owns
 * the review flag and delegates the analysis write itself to
 * {@link IssueGroupingService#applyAnalysisResult}, which links the report to its
 * shared issue inside the same transaction. The grouping behaviour itself is
 * covered by {@code IssueGroupingTests}; what is verified here is that the flag
 * is only set while the report is still waiting, and that a retry cannot rewrite
 * a report a human has already handled.
 */
@ExtendWith(MockitoExtension.class)
class AnalysisResultWriterTests {

    @Mock private ComplaintRepository complaints;
    @Mock private IssueGroupingService grouping;

    private static final AIAnalysisResult ANALYSIS = new AIAnalysisResult(
            Category.ROAD, "POTHOLE", "College Main Gate", 8, Urgency.HIGH,
            SafetyRisk.HIGH, 50, "ROAD_DEPARTMENT", "Summary text.", "Suggested action.");

    private static ComplaintEntity row(String status) {
        ComplaintEntity row = new ComplaintEntity();
        row.setId("CMP-0001");
        row.setDescription("A large pothole has formed near the college gate.");
        row.setLocation("College Main Gate, Ward 4");
        row.setStatus(status);
        row.setIssueGroupId("ISS-0001");
        row.setCreatedAt(LocalDateTime.now().minusMinutes(2));
        row.setUpdatedAt(LocalDateTime.now().minusMinutes(2));
        row.setRelatedCount(0);
        return row;
    }

    @Test
    void analysisIsDelegatedToTheGroupingService() {
        when(grouping.applyAnalysisResult("CMP-0001", ANALYSIS)).thenReturn(true);

        boolean applied = new AnalysisResultWriter(complaints, grouping)
                .applyAnalysis("CMP-0001", ANALYSIS);

        assertThat(applied).isTrue();
        verify(grouping).applyAnalysisResult("CMP-0001", ANALYSIS);
    }

    @Test
    void failedAnalysisMovesTheComplaintToReviewAndTheIssueWithIt() {
        ComplaintEntity stored = row(AnalysisResultWriter.PENDING_ANALYSIS);
        when(complaints.findById("CMP-0001")).thenReturn(Optional.of(stored));

        boolean flagged = new AnalysisResultWriter(complaints, grouping).markNeedsReview("CMP-0001");

        assertThat(flagged).isTrue();
        assertThat(stored.getStatus()).isEqualTo(AnalysisResultWriter.REVIEW_REQUIRED);
        assertThat(stored.getCategory()).isNull();
        verify(complaints).save(stored);
        /* The shared issue follows its report into review. */
        verify(grouping).propagateStatusIfBehind(org.mockito.ArgumentMatchers.eq("ISS-0001"),
                any(LocalDateTime.class));
    }

    @Test
    void reviewReasonIsStoredSeparatelyFromTheComplaintTextAndAnalysis() {
        ComplaintEntity stored = row(AnalysisResultWriter.PENDING_ANALYSIS);
        when(complaints.findById("CMP-0001")).thenReturn(Optional.of(stored));

        boolean flagged = new AnalysisResultWriter(complaints, grouping)
                .markNeedsReview("CMP-0001", "AI provider timed out; a human must classify it.");

        assertThat(flagged).isTrue();
        assertThat(stored.getReviewReason())
                .isEqualTo("AI provider timed out; a human must classify it.");
        assertThat(stored.getDescription())
                .isEqualTo("A large pothole has formed near the college gate.");
        assertThat(stored.getSummary()).isNull();
        assertThat(stored.getStatus()).isEqualTo(AnalysisResultWriter.REVIEW_REQUIRED);
    }

    @Test
    void reviewFlaggingIsSkippedWhenSomethingElseAlreadyChangedTheComplaint() {
        when(complaints.findById("CMP-0001"))
                .thenReturn(Optional.of(row(AnalysisResultWriter.ANALYZED)));

        assertThat(new AnalysisResultWriter(complaints, grouping).markNeedsReview("CMP-0001"))
                .isFalse();
        verify(complaints, never()).save(any());
        verify(grouping, never()).propagateStatusIfBehind(any(), any());
    }

    @Test
    void deletedComplaintIsSkippedWithoutAnError() {
        when(complaints.findById("CMP-0001")).thenReturn(Optional.empty());

        AnalysisResultWriter writer = new AnalysisResultWriter(complaints, grouping);
        assertThat(writer.markNeedsReview("CMP-0001")).isFalse();
        verify(complaints, never()).save(any());
    }
}
