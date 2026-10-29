package com.publiccomplaint.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.publiccomplaint.ai.AIAnalyzer;
import com.publiccomplaint.ai.AIException;
import com.publiccomplaint.ai.AIProvider;
import com.publiccomplaint.ai.AIResponseParser;
import com.publiccomplaint.ai.MockAIProvider;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.model.SafetyOverride;
import com.publiccomplaint.priority.RuleBasedPriority;
import com.publiccomplaint.service.DepartmentAssigner;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRepository;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Regression tests for the CMP-0914 defect, exercised through the real
 * {@link AnalysisWorker} (the pipeline stage that owns the safety override),
 * the real parser/mock provider and the real priority engine.
 *
 * <p>Scenario 1 (bridge collapse), 2 (live wire in water), 4 (malformed AI),
 * 5 (AI says LOW for an imminent hazard), 6 (provider failure), 7 (normal
 * complaint) and 8 (two complaints processed concurrently) are covered here.
 * Scenario 3 (routine bridge maintenance) is covered by {@code SafetyTriageTests}
 * and by the "normal complaint" case below.</p>
 */
@ExtendWith(MockitoExtension.class)
class SafetyOverridePipelineTests {

    private static final String BRIDGE_TEXT =
            "the river road bridge pillar is got huge crack due to its time stamp is over. "
                    + "if it fall during traffic down then it will make huge problem.";
    private static final String WATER_TEXT =
            "The public drinking water tap near the park is dripping continuously and wasting water.";

    @Mock private AnalysisJobRepository jobs;
    @Mock private ComplaintRepository complaints;

    private final Map<String, ComplaintEntity> rows = new ConcurrentHashMap<>();
    private final RuleBasedPriority priority = new RuleBasedPriority();

    @BeforeEach
    void setUp() {
        lenient().when(complaints.findById(anyString())).thenAnswer(invocation ->
                Optional.ofNullable(rows.get(invocation.getArgument(0))));
        lenient().when(jobs.findById(anyString())).thenReturn(Optional.empty());
        rows.clear();
    }

    private AnalysisWorker worker(AIProvider provider, RecordingWriter writer) {
        return new AnalysisWorker(jobs, complaints,
                new AIAnalyzer(provider, new AIResponseParser()), provider,
                new DepartmentAssigner(), writer, true, 1, 5, 3, 1000L, 8000L, 60000L);
    }

    private ComplaintEntity pending(String id, String text) {
        ComplaintEntity row = new ComplaintEntity();
        row.setId(id);
        row.setUserId(1L);
        row.setDescription(text);
        row.setLocation("River Road, Ward 6");
        row.setStatus(AnalysisResultWriter.PENDING_ANALYSIS);
        row.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        row.setUpdatedAt(LocalDateTime.now().minusMinutes(1));
        row.setRelatedCount(0);
        rows.put(id, row);
        return row;
    }

    private AnalysisJobEntity exhaustedJob(String id) {
        AnalysisJobEntity job = new AnalysisJobEntity();
        job.setComplaintId(id);
        job.setStatus(AnalysisJobEntity.PROCESSING);
        job.setAttempts(3);
        job.setMaxAttempts(3);
        job.setNextAttemptAt(LocalDateTime.now());
        job.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        job.setUpdatedAt(LocalDateTime.now().minusMinutes(1));
        return job;
    }

    /** Scenario 1 + 5: the mock provider's generic OTHER/LOW answer is overridden. */
    @Test
    void bridgeCollapseIsNeverStoredAsOtherLow() {
        pending("CMP-0914", BRIDGE_TEXT);
        RecordingWriter writer = new RecordingWriter();
        AnalysisWorker worker = worker(new MockAIProvider(), writer);

        worker.process("CMP-0914");

        AIAnalysisResult stored = writer.applied.get("CMP-0914");
        assertThat(stored).isNotNull();
        assertThat(stored.getCategory()).isEqualTo(Category.PUBLIC_SAFETY);
        assertThat(stored.getProblemType()).isEqualTo("STRUCTURAL_COLLAPSE_RISK");
        assertThat(stored.getSeverity()).isEqualTo(10);
        assertThat(stored.getUrgency().name()).isEqualTo("CRITICAL");
        assertThat(stored.getSafetyRisk().name()).isEqualTo("HIGH");
        assertThat(stored.getSafetyOverride()).isEqualTo(SafetyOverride.STRUCTURAL_COLLAPSE);
        assertThat(stored.getSummary()).doesNotContainIgnoringCase("manual review");
        assertThat(stored.getLocation()).isEqualTo("River Road, Ward 6");

        PriorityResult scored = priority.calculatePriority(stored, 1);
        assertThat(scored.getScore()).isGreaterThanOrEqualTo(PriorityResult.CRITICAL_MIN);
        assertThat(scored.getLevel().name()).isEqualTo("CRITICAL");
        /* The citizen's text is stored verbatim. */
        assertThat(rows.get("CMP-0914").getDescription()).isEqualTo(BRIDGE_TEXT);
    }

    /** Scenario 2: a live electrical wire in pond water reaches CRITICAL through the floor. */
    @Test
    void liveWireInPondIsCritical() {
        String text = "A live electrical wire has fallen into the pond and the fish are dying from the shock.";
        pending("CMP-0915", text);
        RecordingWriter writer = new RecordingWriter();
        AnalysisWorker worker = worker(new MockAIProvider(), writer);

        worker.process("CMP-0915");

        AIAnalysisResult stored = writer.applied.get("CMP-0915");
        assertThat(stored.getCategory()).isEqualTo(Category.ELECTRICITY);
        assertThat(stored.getSafetyOverride()).isEqualTo(SafetyOverride.ELECTRICAL_HAZARD);
        assertThat(priority.calculatePriority(stored, 1).getLevel().name()).isEqualTo("CRITICAL");
        assertThat(rows.get("CMP-0915").getDescription()).isEqualTo(text);
    }

    /** Scenario 4: an incomplete AI response is never stored as a successful classification. */
    @Test
    void malformedAiResponseIsFlaggedForReviewWithoutInventingAnAnalysis() {
        String text = "A large pothole has opened near the college gate.";
        pending("CMP-0916", text);
        when(jobs.findById("CMP-0916")).thenReturn(Optional.of(exhaustedJob("CMP-0916")));
        AIProvider incomplete = ignored -> "{\"category\":\"ROAD\"}";
        RecordingWriter writer = new RecordingWriter();
        AnalysisWorker worker = worker(incomplete, writer);

        worker.process("CMP-0916");

        assertThat(writer.applied).doesNotContainKey("CMP-0916");
        assertThat(writer.reviews.get("CMP-0916")).contains("missing required field");
        assertThat(rows.get("CMP-0916").getDescription()).isEqualTo(text);
        assertThat(rows.get("CMP-0916").getCategory()).isNull();
    }

    /** Scenario 6: a provider timeout on a confirmed hazard still yields a CRITICAL result. */
    @Test
    void providerTimeoutOnABridgeCollapseStillProducesACriticalResult() {
        pending("CMP-0917", BRIDGE_TEXT);
        AIProvider timeout = ignored -> {
            throw new AIException("AI provider timed out after 30s");
        };
        RecordingWriter writer = new RecordingWriter();
        AnalysisWorker worker = worker(timeout, writer);

        worker.process("CMP-0917");

        AIAnalysisResult stored = writer.applied.get("CMP-0917");
        assertThat(stored).isNotNull();
        assertThat(stored.getCategory()).isEqualTo(Category.PUBLIC_SAFETY);
        assertThat(stored.getSafetyOverride()).isEqualTo(SafetyOverride.STRUCTURAL_COLLAPSE);
        assertThat(priority.calculatePriority(stored, 1).getLevel().name()).isEqualTo("CRITICAL");
        assertThat(writer.reviews.get("CMP-0917")).contains("AI analysis failed");
        assertThat(rows.get("CMP-0917").getDescription()).isEqualTo(BRIDGE_TEXT);
    }

    /** Scenario 6 (no hazard): a timeout is retried, never silently classified. */
    @Test
    void providerTimeoutOnAnOrdinaryComplaintIsRetried() {
        pending("CMP-0918", WATER_TEXT);
        when(jobs.findById("CMP-0918")).thenReturn(Optional.of(exhaustedJob("CMP-0918")));
        AIProvider timeout = ignored -> {
            throw new AIException("AI provider timed out after 30s");
        };
        RecordingWriter writer = new RecordingWriter();
        AnalysisWorker worker = worker(timeout, writer);

        worker.process("CMP-0918");

        assertThat(writer.applied).doesNotContainKey("CMP-0918");
        assertThat(writer.reviews.get("CMP-0918")).contains("timed out");
    }

    /** Scenario 3 + 7: a routine water complaint is not escalated. */
    @Test
    void normalComplaintKeepsItsOrdinaryClassification() {
        pending("CMP-0919", WATER_TEXT);
        RecordingWriter writer = new RecordingWriter();
        AnalysisWorker worker = worker(new MockAIProvider(), writer);

        worker.process("CMP-0919");

        AIAnalysisResult stored = writer.applied.get("CMP-0919");
        assertThat(stored.getCategory()).isEqualTo(Category.WATER);
        assertThat(stored.getSafetyOverride()).isEqualTo(SafetyOverride.NONE);
        assertThat(priority.calculatePriority(stored, 1).getLevel().name())
                .isNotEqualTo("CRITICAL");
    }

    /** Scenario 8: two complaints processed at the same time never swap analyses. */
    @Test
    void concurrentComplaintsKeepTheirOwnAnalysisAndText() throws Exception {
        String roadText = "A large pothole has opened on the main road near the bus stop.";
        pending("CMP-A001", roadText);
        pending("CMP-B002", WATER_TEXT);
        RecordingWriter writer = new RecordingWriter();
        AnalysisWorker worker = worker(new MockAIProvider(), writer);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<?> first = pool.submit(() -> {
                start.await();
                worker.process("CMP-A001");
                return null;
            });
            Future<?> second = pool.submit(() -> {
                start.await();
                worker.process("CMP-B002");
                return null;
            });
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(writer.applied).containsOnlyKeys("CMP-A001", "CMP-B002");
        assertThat(writer.applied.get("CMP-A001").getCategory()).isEqualTo(Category.ROAD);
        assertThat(writer.applied.get("CMP-A001").getProblemType()).isEqualTo("POTHOLE");
        assertThat(writer.applied.get("CMP-B002").getCategory()).isEqualTo(Category.WATER);
        assertThat(writer.applied.get("CMP-B002").getProblemType()).isEqualTo("WATER_SHORTAGE");
        assertThat(rows.get("CMP-A001").getDescription()).isEqualTo(roadText);
        assertThat(rows.get("CMP-B002").getDescription()).isEqualTo(WATER_TEXT);
        assertThat(rows.get("CMP-A001").getCategory()).isNull();
        assertThat(rows.get("CMP-B002").getCategory()).isNull();
    }

    /**
     * Records the analysis the worker hands to the transactional writer, so the
     * assertions inspect the exact value that would be persisted.
     */
    private static final class RecordingWriter extends AnalysisResultWriter {
        private final Map<String, AIAnalysisResult> applied = new ConcurrentHashMap<>();
        private final Map<String, String> reviews = new ConcurrentHashMap<>();

        private RecordingWriter() {
            super(null, null);
        }

        @Override
        public boolean applyAnalysis(String complaintId, AIAnalysisResult analysis,
                                     String reviewReason) {
            applied.put(complaintId, analysis);
            if (reviewReason != null) {
                reviews.put(complaintId, reviewReason);
            }
            return true;
        }

        @Override
        public boolean markNeedsReview(String complaintId, String reason) {
            reviews.put(complaintId, reason == null ? "" : reason);
            return true;
        }
    }
}
