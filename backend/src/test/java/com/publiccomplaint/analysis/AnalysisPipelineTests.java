package com.publiccomplaint.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.publiccomplaint.ai.AIAnalyzer;
import com.publiccomplaint.ai.AIException;
import com.publiccomplaint.ai.AIProvider;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import com.publiccomplaint.service.DepartmentAssigner;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Behaviour of the asynchronous analysis pipeline, verified without a database.
 *
 * <p>These tests pin the properties the design depends on, not implementation
 * details: a complaint is only written while it is still awaiting analysis
 * (idempotency), a failed attempt is retried with a later deadline until the
 * budget is spent, and the complaint is then flagged for human review instead of
 * being presented as classified. Classification quality is a separate question
 * (see docs/13_PERFORMANCE_AND_RELIABILITY.md) and is not claimed here.</p>
 */
@ExtendWith(MockitoExtension.class)
class AnalysisPipelineTests {

    @Mock private AnalysisJobRepository jobs;
    @Mock private ComplaintRepository complaints;
    @Mock private AIAnalyzer analyzer;
    @Mock private AIProvider provider;
    @Mock private AnalysisResultWriter writer;

    private AnalysisWorker worker;

    @BeforeEach
    void setUp() {
        worker = new AnalysisWorker(jobs, complaints, analyzer, provider,
                new DepartmentAssigner(), writer,
                true,        // enabled
                1,           // concurrency
                5,           // batch size
                3,           // max attempts
                1000L,       // base backoff
                8000L,       // max backoff
                60000L);     // lease
    }

    private static ComplaintEntity complaint(String id, String status) {
        ComplaintEntity row = new ComplaintEntity();
        row.setId(id);
        row.setDescription("A large pothole has formed near the college gate.");
        row.setLocation("College Main Gate, Ward 4");
        row.setStatus(status);
        row.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        row.setUpdatedAt(LocalDateTime.now().minusMinutes(1));
        row.setRelatedCount(0);
        return row;
    }

    private static AnalysisJobEntity job(String id, int attempts, int maxAttempts) {
        AnalysisJobEntity job = new AnalysisJobEntity();
        job.setComplaintId(id);
        job.setStatus(AnalysisJobEntity.PROCESSING);
        job.setAttempts(attempts);
        job.setMaxAttempts(maxAttempts);
        job.setNextAttemptAt(LocalDateTime.now());
        job.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        job.setUpdatedAt(LocalDateTime.now().minusMinutes(1));
        return job;
    }

    private static AIAnalysisResult analysis() {
        return new AIAnalysisResult(Category.ROAD, "POTHOLE", "College Main Gate",
                8, Urgency.HIGH, SafetyRisk.HIGH, 50, "ROAD_DEPARTMENT",
                "Large pothole near the college gate creating a road safety risk.",
                "Inspect and repair the pothole.");
    }

    // ---------------------------------------------------------------- success

    @Test
    void successfulAnalysisIsHandedToTheSingleTransactionalWrite() throws Exception {
        when(complaints.findById("CMP-0001"))
                .thenReturn(Optional.of(complaint("CMP-0001", AnalysisResultWriter.PENDING_ANALYSIS)));
        when(analyzer.analyze(anyString())).thenReturn(analysis());
        when(writer.applyAnalysis(anyString(), any(), any())).thenReturn(true);

        worker.process("CMP-0001");

        ArgumentCaptor<AIAnalysisResult> applied = ArgumentCaptor.forClass(AIAnalysisResult.class);
        verify(writer).applyAnalysis(eq("CMP-0001"), applied.capture(),
                org.mockito.ArgumentMatchers.isNull());
        /* The worker hands the analysed text over with the DETERMINISTIC department,
           never the AI's hinted routing; linking, the issue-level priority and the
           shared status are the writer's transaction (see IssueGroupingTests). */
        assertThat(applied.getValue().getDepartment()).isEqualTo("ROAD_DEPARTMENT");
        verify(jobs).markCompleted(eq("CMP-0001"), eq(AnalysisJobEntity.COMPLETED),
                anyString(), anyString(), anyLong(), any(LocalDateTime.class));
        verify(jobs, never()).markFailed(anyString(), anyString(), anyString(), any());
    }

    /** A retry, or a row already advanced by staff, must not rewrite the result. */
    @Test
    void complaintAlreadyMovedOnIsCompletedWithoutCallingTheProvider() {
        when(complaints.findById("CMP-0002"))
                .thenReturn(Optional.of(complaint("CMP-0002", "RESOLVED")));

        worker.process("CMP-0002");

        verifyNoInteractions(analyzer, writer);
        verify(jobs).markCompleted(eq("CMP-0002"), eq(AnalysisJobEntity.COMPLETED),
                anyString(), anyString(), anyLong(), any(LocalDateTime.class));
    }

    /** A complaint deleted while queued leaves nothing to analyse. */
    @Test
    void missingComplaintCompletesTheJobWithoutAnalysing() {
        when(complaints.findById("CMP-0003")).thenReturn(Optional.empty());

        worker.process("CMP-0003");

        verifyNoInteractions(analyzer, writer);
        verify(jobs).markCompleted(eq("CMP-0003"), eq(AnalysisJobEntity.COMPLETED),
                anyString(), anyString(), anyLong(), any(LocalDateTime.class));
    }

    // ---------------------------------------------------------------- failure

    @Test
    void failedAttemptIsRetriedLaterInsteadOfBeingLost() throws Exception {
        when(complaints.findById("CMP-0004"))
                .thenReturn(Optional.of(complaint("CMP-0004", AnalysisResultWriter.PENDING_ANALYSIS)));
        when(analyzer.analyze(anyString()))
                .thenThrow(new AIException("AI service is temporarily unavailable."));
        when(jobs.findById("CMP-0004")).thenReturn(Optional.of(job("CMP-0004", 1, 3)));

        LocalDateTime before = LocalDateTime.now();
        worker.process("CMP-0004");

        ArgumentCaptor<LocalDateTime> nextAttempt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(jobs).scheduleRetry(eq("CMP-0004"), eq(AnalysisJobEntity.PENDING),
                anyString(), nextAttempt.capture(), any(LocalDateTime.class));
        /* Retried after the backoff delay (jittered, so the bound is the window)
           — a failing provider must not become a busy loop. */
        assertThat(nextAttempt.getValue()).isAfter(before).isBefore(before.plusSeconds(10));
        verify(jobs, never()).markFailed(anyString(), anyString(), anyString(), any());
        verify(writer, never()).markNeedsReview(anyString(), anyString());
    }

    @Test
    void spentRetryBudgetFlagsTheComplaintForHumanReview() throws Exception {
        when(complaints.findById("CMP-0005"))
                .thenReturn(Optional.of(complaint("CMP-0005", AnalysisResultWriter.PENDING_ANALYSIS)));
        when(analyzer.analyze(anyString())).thenThrow(new AIException("Malformed AI response."));
        when(jobs.findById("CMP-0005")).thenReturn(Optional.of(job("CMP-0005", 3, 3)));
        when(writer.markNeedsReview(eq("CMP-0005"), anyString())).thenReturn(true);

        worker.process("CMP-0005");

        verify(jobs).markFailed(eq("CMP-0005"), eq(AnalysisJobEntity.FAILED),
                anyString(), any(LocalDateTime.class));
        /* Never silently treated as harmless: the complaint is routed to review. */
        verify(writer).markNeedsReview(eq("CMP-0005"), anyString());
        verify(jobs, never()).scheduleRetry(anyString(), anyString(), anyString(), any(), any());
    }

    /** A failure reason is kept short and single-line: it lands in a column and a log. */
    @Test
    void recordedFailureReasonIsTruncatedAndFlattened() throws Exception {
        when(complaints.findById("CMP-0006"))
                .thenReturn(Optional.of(complaint("CMP-0006", AnalysisResultWriter.PENDING_ANALYSIS)));
        when(analyzer.analyze(anyString())).thenThrow(
                new AIException("timeout\n" + "x".repeat(2000)));
        when(jobs.findById("CMP-0006")).thenReturn(Optional.of(job("CMP-0006", 1, 3)));

        worker.process("CMP-0006");

        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
        verify(jobs).scheduleRetry(anyString(), anyString(), reason.capture(), any(), any());
        assertThat(reason.getValue()).doesNotContain("\n").hasSizeLessThanOrEqualTo(400);
    }

    /** Unexpected (non-AI) failures are retried the same way rather than dropped. */
    @Test
    void unexpectedFailureIsAlsoRetriedWithBackoff() throws Exception {
        when(complaints.findById("CMP-0007"))
                .thenReturn(Optional.of(complaint("CMP-0007", AnalysisResultWriter.PENDING_ANALYSIS)));
        when(analyzer.analyze(anyString())).thenThrow(new IllegalStateException("unexpected"));
        when(jobs.findById("CMP-0007")).thenReturn(Optional.of(job("CMP-0007", 1, 3)));

        worker.process("CMP-0007");

        verify(jobs).scheduleRetry(eq("CMP-0007"), eq(AnalysisJobEntity.PENDING),
                anyString(), any(LocalDateTime.class), any(LocalDateTime.class));
    }

    // ------------------------------------------------------------- backoff

    @Test
    void backoffGrowsAndStaysWithinTheConfiguredCap() {
        long first = worker.backoffMillis(1);
        long later = worker.backoffMillis(6);

        assertThat(first).isGreaterThanOrEqualTo(800).isLessThanOrEqualTo(1200);
        assertThat(later).isGreaterThan(first).isLessThanOrEqualTo(8000);
        /* Jitter keeps a synchronised retry storm from forming after an outage. */
        assertThat(worker.backoffMillis(40)).isBetween(6400L, 8000L);
    }
}
