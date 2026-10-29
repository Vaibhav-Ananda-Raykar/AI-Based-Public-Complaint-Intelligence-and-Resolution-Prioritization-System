package com.publiccomplaint.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.publiccomplaint.analysis.AnalysisJobEntity;
import com.publiccomplaint.analysis.AnalysisJobRepository;
import com.publiccomplaint.analysis.AnalysisResultWriter;
import com.publiccomplaint.analysis.ComplaintNumberAllocator;
import com.publiccomplaint.auth.AccountService;
import com.publiccomplaint.auth.OfficerDirectory;
import com.publiccomplaint.auth.UserEntity;
import com.publiccomplaint.issue.IssueGroupingService;
import com.publiccomplaint.dto.ComplaintDtos.ComplaintDto;
import com.publiccomplaint.service.ComplaintValidator;
import com.publiccomplaint.service.DepartmentAssigner;
import com.publiccomplaint.service.SimilarityDetector;
import com.publiccomplaint.service.ValidationException;
import com.publiccomplaint.storage.ComplaintCommentRepository;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRemarkRepository;
import com.publiccomplaint.storage.ComplaintRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The submission contract, verified without a database.
 *
 * <p>A submission must be stored and queued before the citizen is told it was
 * accepted, and the request must not depend on the AI provider at all. What
 * cannot be proven here — that simultaneous submissions get distinct numbers and
 * that a restart does not lose a queued job — is verified against the real
 * database by {@code tools/load_test_pipeline.sh}.</p>
 */
@ExtendWith(MockitoExtension.class)
class SubmissionPipelineTests {

    @Mock private ComplaintRepository repository;
    @Mock private ComplaintCommentRepository comments;
    @Mock private ComplaintRemarkRepository remarks;
    @Mock private ComplaintNumberAllocator numbers;
    @Mock private AnalysisJobRepository analysisJobs;
    @Mock private SimilarityDetector similarity;
    @Mock private IssueGroupingService grouping;
    @Mock private AccountService accounts;
    @Mock private OfficerDirectory officers;
    @Mock private JdbcTemplate jdbc;

    private ComplaintApiService service;

    @BeforeEach
    void setUp() {
        service = new ComplaintApiService(repository, comments, remarks,
                new ComplaintValidator(), numbers, analysisJobs, similarity, grouping, accounts,
                new DepartmentAssigner(), officers, jdbc, 3, 500);
    }

    private static UserEntity citizen() {
        UserEntity user = new UserEntity();
        user.setId(7L);
        user.setFullName("Arjun Mehta");
        user.setEmail("arjun.mehta@example.com");
        user.setRole("CITIZEN");
        return user;
    }

    @Test
    void submissionStoresTheComplaintAndItsJobBeforeAnswering() throws Exception {
        when(numbers.nextReference()).thenReturn("CMP-0042");
        when(grouping.claimForSubmission(any(), any())).thenReturn("ISS-0007");
        when(grouping.summaryFor("ISS-0007")).thenReturn(java.util.Optional.empty());

        ComplaintDto dto = service.submit(
                "A large pothole has formed near the college gate.", "College Main Gate", citizen());

        /* The row is written once when it is inserted and once when its issue
           membership is attached, both inside the same transaction. */
        ArgumentCaptor<ComplaintEntity> stored = ArgumentCaptor.forClass(ComplaintEntity.class);
        verify(repository, org.mockito.Mockito.times(2)).save(stored.capture());
        ComplaintEntity row = stored.getAllValues().get(0);
        verify(grouping).claimForSubmission(any(ComplaintEntity.class), any());
        assertThat(row.getId()).isEqualTo("CMP-0042");
        assertThat(row.getUserId()).isEqualTo(7L);
        /* Stored unanalysed: no category, no priority, no department invented. */
        assertThat(row.getStatus()).isEqualTo(AnalysisResultWriter.PENDING_ANALYSIS);
        assertThat(row.getCategory()).isNull();
        assertThat(row.getPriorityScore()).isNull();
        assertThat(row.getDepartment()).isNull();
        assertThat(row.getCreatedAt()).isNotNull();

        ArgumentCaptor<AnalysisJobEntity> queued = ArgumentCaptor.forClass(AnalysisJobEntity.class);
        verify(analysisJobs).save(queued.capture());
        AnalysisJobEntity job = queued.getValue();
        assertThat(job).isNotNull();
        assertThat(job.getComplaintId()).isEqualTo("CMP-0042");
        assertThat(job.getStatus()).isEqualTo(AnalysisJobEntity.PENDING);
        assertThat(job.getAttempts()).isZero();
        assertThat(job.getMaxAttempts()).isEqualTo(3);
        assertThat(job.getNextAttemptAt()).isNotNull();

        /* The response reports the durable number and the real processing status. */
        assertThat(dto.id()).isEqualTo("CMP-0042");
        assertThat(dto.status()).isEqualTo(AnalysisResultWriter.PENDING_ANALYSIS);
        assertThat(dto.citizenName()).isEqualTo("Arjun Mehta");
    }

    @Test
    void invalidTextIsRejectedBeforeAnythingIsWritten() {
        assertThatThrownBy(() -> service.submit("short", "Ward 4", citizen()))
                .isInstanceOf(ValidationException.class);

        verify(repository, never()).save(any());
        verify(analysisJobs, never()).save(any());
        verify(numbers, never()).nextReference();
        verify(grouping, never()).claimForSubmission(any(), any());
    }

    @Test
    void locationAndTextAreNormalizedBeforeStorage() throws Exception {
        when(numbers.nextReference()).thenReturn("CMP-0043");
        when(grouping.claimForSubmission(any(), any())).thenReturn("ISS-0008");
        when(grouping.summaryFor(any())).thenReturn(java.util.Optional.empty());

        service.submit("  A large pothole has formed near the college gate.  ", "  Ward 4  ", citizen());

        ArgumentCaptor<ComplaintEntity> stored = ArgumentCaptor.forClass(ComplaintEntity.class);
        verify(repository, org.mockito.Mockito.atLeastOnce()).save(stored.capture());
        assertThat(stored.getAllValues().get(0).getDescription())
                .isEqualTo("A large pothole has formed near the college gate.");
        assertThat(stored.getAllValues().get(0).getLocation()).isEqualTo("Ward 4");
    }

    /**
     * Nothing in the request path touches the AI provider, the whole register or the
     * similarity engine: duplicate reports are recognised at submission time by the
     * exact text fingerprint (a database key), and everything that needs a
     * judgement waits for the analysis worker.
     */
    @Test
    void submissionDoesNotScanForSimilarReportsOrCallTheProvider() throws Exception {
        when(numbers.nextReference()).thenReturn("CMP-0044");
        when(grouping.claimForSubmission(any(), any())).thenReturn("ISS-0009");
        when(grouping.summaryFor(any())).thenReturn(java.util.Optional.empty());

        service.submit("A large pothole has formed near the college gate.", "Ward 4", citizen());

        verify(repository, never()).recentAll(any());
        verify(similarity, never()).countRelatedComplaints(any(), any());
        verify(similarity, never()).compareComponents(anyString(), any(), any(), any());
        verify(accounts, never()).citizenNames(any());
    }

    /** The reference comes from the database counter, never from MAX(id) + 1. */
    @Test
    void referenceNumbersComeFromTheAtomicCounter() throws Exception {
        when(numbers.nextReference()).thenReturn("CMP-0100");
        when(grouping.claimForSubmission(any(), any())).thenReturn("ISS-0010");
        when(grouping.summaryFor(any())).thenReturn(java.util.Optional.empty());

        ComplaintDto dto = service.submit(
                "A large pothole has formed near the college gate.", "Ward 4", citizen());

        assertThat(dto.id()).isEqualTo("CMP-0100");
        verify(numbers).nextReference();
    }

    /**
     * No provider is reachable from this call, so the request cannot have waited
     * on one. The timing bound is deliberately loose: it is a smoke check that
     * the request path is not talking to a network service, not a benchmark.
     */
    @Test
    void submissionSucceedsWithoutAnyAiInteraction() throws Exception {
        when(numbers.nextReference()).thenReturn("CMP-0101");
        when(grouping.claimForSubmission(any(), any())).thenReturn("ISS-0011");
        when(grouping.summaryFor(any())).thenReturn(java.util.Optional.empty());

        long startedAt = System.nanoTime();
        ComplaintDto dto = service.submit(
                "A large pothole has formed near the college gate.", "Ward 4", citizen());
        long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L;

        assertThat(dto.status()).isEqualTo(AnalysisResultWriter.PENDING_ANALYSIS);
        assertThat(elapsedMs).isLessThan(1000);
    }
}
