package com.publiccomplaint.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.publiccomplaint.analysis.AnalysisJobEntity;
import com.publiccomplaint.analysis.AnalysisJobRepository;
import com.publiccomplaint.analysis.ComplaintNumberAllocator;
import com.publiccomplaint.auth.AccountService;
import com.publiccomplaint.auth.OfficerDirectory;
import com.publiccomplaint.auth.UserEntity;
import com.publiccomplaint.dto.ComplaintDtos.ComplaintDto;
import com.publiccomplaint.issue.IssueGroupingService;
import com.publiccomplaint.service.ComplaintValidator;
import com.publiccomplaint.service.DepartmentAssigner;
import com.publiccomplaint.service.SimilarityDetector;
import com.publiccomplaint.storage.ComplaintCommentRepository;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRemarkRepository;
import com.publiccomplaint.storage.ComplaintRepository;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Scenario D of the CMP-0902 repair brief: two different citizens submit
 * different complaints at nearly the same time.
 *
 * <p>The incident raised the possibility of a reused object or a shared
 * reference letting one submission's text/title/location leak into another, so
 * this drives both calls through the real {@link ComplaintApiService} at the
 * same instant (a barrier releases them together) and then inspects every row
 * the service tried to store. Each reference must carry exactly its own
 * description, location and owner - no crossover in either direction - and both
 * must be queued under their own id.</p>
 */
@ExtendWith(MockitoExtension.class)
class ConcurrentSubmissionTests {

    private static final String HAZARD_TEXT =
            "A live electrical wire has fallen into the pond and the fish are dying from "
                    + "electric shock; children play beside the water.";
    private static final String HAZARD_LOCATION = "Pond near Alum Area, Ward 7";
    private static final String WATER_TEXT =
            "There is no water supply in the hostel block for three days; the tank is empty.";
    private static final String WATER_LOCATION = "Hostel Block B, Ward 4";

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

    private static UserEntity citizen(long id, String name) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setFullName(name);
        user.setEmail(name.toLowerCase().replace(' ', '.') + "@example.com");
        user.setRole("CITIZEN");
        return user;
    }

    @Test
    void simultaneousSubmissionsKeepTheirOwnTextLocationAndOwner() throws Exception {
        /* Two distinct references from the atomic counter, regardless of which
           thread asks first. */
        when(numbers.nextReference()).thenReturn("CMP-0501", "CMP-0502");
        when(grouping.claimForSubmission(any(), any())).thenReturn("ISS-0007");
        when(grouping.summaryFor(any())).thenReturn(Optional.empty());

        UserEntity arjun = citizen(1L, "Arjun Mehta");
        UserEntity priya = citizen(2L, "Priya Nair");

        CyclicBarrier startTogether = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        ComplaintDto hazard;
        ComplaintDto water;
        try {
            Future<ComplaintDto> first = pool.submit(() -> {
                startTogether.await(5, TimeUnit.SECONDS);
                return service.submit(HAZARD_TEXT, HAZARD_LOCATION, arjun);
            });
            Future<ComplaintDto> second = pool.submit(() -> {
                startTogether.await(5, TimeUnit.SECONDS);
                return service.submit(WATER_TEXT, WATER_LOCATION, priya);
            });
            hazard = first.get(10, TimeUnit.SECONDS);
            water = second.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(hazard.id()).isNotEqualTo(water.id());
        assertThat(hazard.description()).isEqualTo(HAZARD_TEXT);
        assertThat(water.description()).isEqualTo(WATER_TEXT);
        assertThat(hazard.location()).isEqualTo(HAZARD_LOCATION);
        assertThat(water.location()).isEqualTo(WATER_LOCATION);
        assertThat(hazard.citizenName()).isEqualTo("Arjun Mehta");
        assertThat(water.citizenName()).isEqualTo("Priya Nair");

        /* Every stored row is inspected, not just the returned DTOs: the text,
           location and owner of each reference must match exactly one citizen. */
        ArgumentCaptor<ComplaintEntity> stored = ArgumentCaptor.forClass(ComplaintEntity.class);
        verify(repository, atLeast(2)).save(stored.capture());
        Map<String, ComplaintEntity> byId = new HashMap<>();
        for (ComplaintEntity row : stored.getAllValues()) {
            byId.putIfAbsent(row.getId(), row);
        }
        assertThat(byId.keySet()).containsExactlyInAnyOrder(hazard.id(), water.id());

        ComplaintEntity hazardRow = byId.get(hazard.id());
        assertThat(hazardRow.getDescription()).isEqualTo(HAZARD_TEXT);
        assertThat(hazardRow.getLocation()).isEqualTo(HAZARD_LOCATION);
        assertThat(hazardRow.getUserId()).isEqualTo(1L);
        assertThat(hazardRow.getCategory()).isNull();
        assertThat(hazardRow.getSummary()).isNull();

        ComplaintEntity waterRow = byId.get(water.id());
        assertThat(waterRow.getDescription()).isEqualTo(WATER_TEXT);
        assertThat(waterRow.getLocation()).isEqualTo(WATER_LOCATION);
        assertThat(waterRow.getUserId()).isEqualTo(2L);
        assertThat(waterRow.getCategory()).isNull();
        assertThat(waterRow.getSummary()).isNull();

        /* Both are queued under their own reference, each exactly once. */
        ArgumentCaptor<AnalysisJobEntity> queued = ArgumentCaptor.forClass(AnalysisJobEntity.class);
        verify(analysisJobs, atLeast(2)).save(queued.capture());
        List<String> queuedIds = queued.getAllValues().stream()
                .map(AnalysisJobEntity::getComplaintId).toList();
        Set<String> distinct = new HashSet<>(queuedIds);
        assertThat(distinct).containsExactlyInAnyOrder(hazard.id(), water.id());
        assertThat(queuedIds).hasSize(2);
    }
}
