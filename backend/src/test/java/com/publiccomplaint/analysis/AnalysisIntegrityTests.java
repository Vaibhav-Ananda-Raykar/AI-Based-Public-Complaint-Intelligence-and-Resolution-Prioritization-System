package com.publiccomplaint.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.publiccomplaint.ai.AIAnalyzer;
import com.publiccomplaint.ai.AIConsistencyException;
import com.publiccomplaint.ai.AIException;
import com.publiccomplaint.ai.AIProvider;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import com.publiccomplaint.service.DepartmentAssigner;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintEntityMapper;
import com.publiccomplaint.storage.ComplaintRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Data-integrity guarantees of the asynchronous analysis path (CMP-0902).
 *
 * <p>Pins the properties the repair brief requires: the citizen's text is passed
 * and stored verbatim, an AI location is only kept when the text supports it, a
 * contradictory response never reaches the database, and a failed provider leaves
 * the complaint intact and visible instead of inventing a successful analysis.</p>
 */
@ExtendWith(MockitoExtension.class)
class AnalysisIntegrityTests {

    private static final String HAZARD_TEXT =
            "Near the alum area in pond there is one electrical wire of active current spell "
                    + "down in water and there fishes in the pond died because of shock of current";
    private static final String SUBMITTED_LOCATION = "slum area, main road";

    @Mock private AnalysisJobRepository jobs;
    @Mock private ComplaintRepository complaints;
    @Mock private AIAnalyzer analyzer;
    @Mock private AIProvider provider;
    @Mock private AnalysisResultWriter writer;

    private AnalysisWorker worker;

    @BeforeEach
    void setUp() {
        worker = new AnalysisWorker(jobs, complaints, analyzer, provider,
                new DepartmentAssigner(), writer, true, 1, 5, 3, 1000L, 8000L, 60000L);
    }

    private static ComplaintEntity pendingHazard() {
        ComplaintEntity row = new ComplaintEntity();
        row.setId("CMP-0902");
        row.setUserId(1L);
        row.setDescription(HAZARD_TEXT);
        row.setLocation(SUBMITTED_LOCATION);
        row.setStatus(AnalysisResultWriter.PENDING_ANALYSIS);
        row.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        row.setUpdatedAt(LocalDateTime.now().minusMinutes(1));
        row.setRelatedCount(0);
        return row;
    }

    private static AIAnalysisResult electricalAnalysis(String location) {
        return new AIAnalysisResult(Category.ELECTRICITY, "EXPOSED_WIRING", location,
                9, Urgency.CRITICAL, SafetyRisk.HIGH, 100, "ELECTRICAL_DEPARTMENT",
                "Exposed electrical wiring posing a shock hazard.",
                "Inspect the exposed electrical line and isolate the hazard immediately.");
    }

    /** The citizen's exact text reaches the provider and is never rewritten. */
    @Test
    void citizenDescriptionIsPassedVerbatim() throws Exception {
        ComplaintEntity row = pendingHazard();
        when(complaints.findById("CMP-0902")).thenReturn(Optional.of(row));
        when(analyzer.analyze(anyString())).thenReturn(electricalAnalysis("Main Road Junction"));
        when(writer.applyAnalysis(anyString(), any(), any())).thenReturn(true);

        worker.process("CMP-0902");

        verify(analyzer).analyze(HAZARD_TEXT);
        assertThat(row.getDescription()).isEqualTo(HAZARD_TEXT);
        assertThat(row.getLocation()).isEqualTo(SUBMITTED_LOCATION);
        /* Analysis columns are written by the single transactional writer, not here. */
        assertThat(row.getCategory()).isNull();
    }

    /** A canned AI place that the citizen never mentioned is replaced. */
    @Test
    void ungroundedAiLocationIsReplacedBeforeStorage() throws Exception {
        when(complaints.findById("CMP-0902"))
                .thenReturn(Optional.of(pendingHazard()));
        when(analyzer.analyze(anyString())).thenReturn(electricalAnalysis("Hostel Block B"));
        when(writer.applyAnalysis(anyString(), any(), any())).thenReturn(true);

        worker.process("CMP-0902");

        ArgumentCaptor<AIAnalysisResult> applied = ArgumentCaptor.forClass(AIAnalysisResult.class);
        verify(writer).applyAnalysis(eq("CMP-0902"), applied.capture(), any());
        assertThat(applied.getValue().getLocation()).isEqualTo(SUBMITTED_LOCATION);
        assertThat(applied.getValue().getCategory()).isEqualTo(Category.ELECTRICITY);
        assertThat(applied.getValue().getDepartment()).isEqualTo("ELECTRICAL_DEPARTMENT");
        /* The confirmed electrical rule also marks the analysis, so the priority
           floor keeps a live conductor in water at CRITICAL. */
        assertThat(applied.getValue().getSafetyOverride().name()).isEqualTo("ELECTRICAL_HAZARD");
    }

    /** A location the citizen did mention stays as the analysis found it. */
    @Test
    void groundedAiLocationIsKept() throws Exception {
        ComplaintEntity row = pendingHazard();
        row.setDescription("A live electrical wire fell near College Main Gate during the storm.");
        when(complaints.findById("CMP-0902")).thenReturn(Optional.of(row));
        when(analyzer.analyze(anyString())).thenReturn(electricalAnalysis("College Main Gate"));
        when(writer.applyAnalysis(anyString(), any(), any())).thenReturn(true);

        worker.process("CMP-0902");

        ArgumentCaptor<AIAnalysisResult> applied = ArgumentCaptor.forClass(AIAnalysisResult.class);
        verify(writer).applyAnalysis(eq("CMP-0902"), applied.capture(), any());
        assertThat(applied.getValue().getLocation()).isEqualTo("College Main Gate");
    }

    /**
     * Scenario F: a contradictory response never downgrades a confirmed hazard.
     * The deterministic electrical rule classifies it instead, the reason is
     * recorded separately, and nothing from the unrelated response is stored.
     */
    @Test
    void contradictoryAnalysisForAConfirmedHazardUsesTheDeterministicRule() throws Exception {
        ComplaintEntity row = pendingHazard();
        when(complaints.findById("CMP-0902")).thenReturn(Optional.of(row));
        when(analyzer.analyze(anyString())).thenThrow(new AIConsistencyException(
                "AI analysis contradicts the complaint: an electrical hazard was described, "
                        + "but the response classified it as WATER."));
        when(writer.applyAnalysis(anyString(), any(), any())).thenReturn(true);

        worker.process("CMP-0902");

        ArgumentCaptor<AIAnalysisResult> applied = ArgumentCaptor.forClass(AIAnalysisResult.class);
        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
        verify(writer).applyAnalysis(eq("CMP-0902"), applied.capture(), reason.capture());
        assertThat(applied.getValue().getCategory()).isEqualTo(Category.ELECTRICITY);
        assertThat(applied.getValue().getUrgency()).isEqualTo(Urgency.CRITICAL);
        assertThat(applied.getValue().getSafetyRisk()).isEqualTo(SafetyRisk.HIGH);
        assertThat(applied.getValue().getSeverity()).isEqualTo(10);
        assertThat(applied.getValue().getSafetyOverride().name()).isEqualTo("ELECTRICAL_HAZARD");
        assertThat(reason.getValue()).contains("contradicted");
        /* The citizen's text is untouched, and the contradictory response was
           never stored as an analysis. */
        assertThat(row.getDescription()).isEqualTo(HAZARD_TEXT);
        assertThat(row.getCategory()).isNull();
        assertThat(row.getSummary()).isNull();
    }

    /**
     * Scenario C: a provider failure is never turned into a LOW classification.
     * For a confirmed hazard the deterministic rule supplies a CRITICAL result
     * and the failure is recorded as the review reason for a human.
     */
    @Test
    void providerFailureForAConfirmedHazardStillProducesACriticalAnalysis() throws Exception {
        ComplaintEntity row = pendingHazard();
        when(complaints.findById("CMP-0902")).thenReturn(Optional.of(row));
        when(analyzer.analyze(anyString())).thenThrow(new AIException("AI response is not valid JSON."));
        when(writer.applyAnalysis(anyString(), any(), any())).thenReturn(true);

        worker.process("CMP-0902");

        ArgumentCaptor<AIAnalysisResult> applied = ArgumentCaptor.forClass(AIAnalysisResult.class);
        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
        verify(writer).applyAnalysis(eq("CMP-0902"), applied.capture(), reason.capture());
        assertThat(applied.getValue().getCategory()).isEqualTo(Category.ELECTRICITY);
        assertThat(applied.getValue().getSeverity()).isEqualTo(10);
        assertThat(applied.getValue().getUrgency()).isEqualTo(Urgency.CRITICAL);
        assertThat(applied.getValue().getSafetyRisk()).isEqualTo(SafetyRisk.HIGH);
        assertThat(reason.getValue()).contains("AI analysis failed");
        assertThat(row.getDescription()).isEqualTo(HAZARD_TEXT);
    }

    /** A queued complaint that is already gone is not analysed at all. */
    @Test
    void missingComplaintIsCompletedWithoutAnyWrite() {
        when(complaints.findById("CMP-0902")).thenReturn(Optional.empty());

        worker.process("CMP-0902");

        verifyNoInteractions(analyzer, writer);
        verify(jobs).markCompleted(eq("CMP-0902"), eq(AnalysisJobEntity.COMPLETED),
                anyString(), anyString(), anyLong(), any(LocalDateTime.class));
    }

    /**
     * The single column mapper used by both the classic workflow and the worker
     * writes analysis fields only: the submitted description and location are
     * never touched.
     */
    @Test
    void mappingAnalysisFieldsDoesNotTouchCitizenFields() {
        ComplaintEntity row = pendingHazard();
        LocalDateTime created = row.getCreatedAt();

        ComplaintEntityMapper.applyAnalysisFields(row, electricalAnalysis("Main Road Junction"),
                null, null, "ANALYZED", LocalDateTime.now());

        assertThat(row.getDescription()).isEqualTo(HAZARD_TEXT);
        assertThat(row.getLocation()).isEqualTo(SUBMITTED_LOCATION);
        assertThat(row.getId()).isEqualTo("CMP-0902");
        assertThat(row.getUserId()).isEqualTo(1L);
        assertThat(row.getCreatedAt()).isEqualTo(created);
        assertThat(row.getCategory()).isEqualTo("ELECTRICITY");
        assertThat(row.getDepartment()).isEqualTo("ELECTRICAL_DEPARTMENT");
        assertThat(row.getSummary()).isEqualTo("Exposed electrical wiring posing a shock hazard.");
        assertThat(row.getStatus()).isEqualTo("ANALYZED");
    }

    private static AnalysisJobEntity job(int attempts, int maxAttempts) {
        AnalysisJobEntity job = new AnalysisJobEntity();
        job.setComplaintId("CMP-0902");
        job.setStatus(AnalysisJobEntity.PROCESSING);
        job.setAttempts(attempts);
        job.setMaxAttempts(maxAttempts);
        job.setNextAttemptAt(LocalDateTime.now());
        job.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        job.setUpdatedAt(LocalDateTime.now().minusMinutes(1));
        return job;
    }
}
