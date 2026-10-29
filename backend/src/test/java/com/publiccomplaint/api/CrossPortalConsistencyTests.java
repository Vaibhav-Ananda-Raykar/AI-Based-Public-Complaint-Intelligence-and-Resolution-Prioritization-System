package com.publiccomplaint.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.publiccomplaint.analysis.AnalysisJobRepository;
import com.publiccomplaint.auth.AccountService;
import com.publiccomplaint.auth.OfficerDirectory;
import com.publiccomplaint.dto.ComplaintDtos.ComplaintDto;
import com.publiccomplaint.issue.IssueGroupingService;
import com.publiccomplaint.service.ComplaintValidator;
import com.publiccomplaint.service.DepartmentAssigner;
import com.publiccomplaint.service.SimilarityDetector;
import com.publiccomplaint.storage.ComplaintCommentRepository;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRemarkRepository;
import com.publiccomplaint.storage.ComplaintRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Scenario E of the repair brief: the Citizen, Officer and Admin portals read
 * the <em>same</em> stored row, so the id, description, location, category,
 * department, summary and analysis must agree between the citizen view and the
 * staff view. Role permissions only add staff-only data (the remark trail); they
 * never change the complaint itself.
 */
@ExtendWith(MockitoExtension.class)
class CrossPortalConsistencyTests {

    @Mock private ComplaintRepository repository;
    @Mock private ComplaintCommentRepository comments;
    @Mock private ComplaintRemarkRepository remarks;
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
                new ComplaintValidator(), null, analysisJobs, similarity, grouping, accounts,
                new DepartmentAssigner(), officers, jdbc, 3, 500);
    }

    private static ComplaintEntity storedComplaint() {
        ComplaintEntity row = new ComplaintEntity();
        row.setId("CMP-0902");
        row.setUserId(1L);
        row.setDescription("Near the alum area in pond there is one electrical wire of active "
                + "current spell down in water and there fishes in the pond died because of "
                + "shock of current");
        row.setLocation("slum area, main road");
        row.setAnalysisLocation("slum area, main road");
        row.setCategory("ELECTRICITY");
        row.setProblemType("EXPOSED_WIRING");
        row.setSeverity(9);
        row.setUrgency("CRITICAL");
        row.setSafetyRisk("HIGH");
        row.setAffectedPeople(100);
        row.setDepartment("ELECTRICAL_DEPARTMENT");
        row.setSummary("Exposed electrical wiring posing a shock hazard.");
        row.setSuggestedAction("Inspect the exposed electrical line and isolate the hazard immediately.");
        row.setPriorityScore(75);
        row.setPriorityLevel("HIGH");
        row.setStatus("ANALYZED");
        row.setIssueGroupId("ISS-0601");
        row.setRelatedCount(1);
        row.setCreatedAt(LocalDateTime.now().minusMinutes(5));
        row.setUpdatedAt(LocalDateTime.now());
        row.setAnalyzedAt(LocalDateTime.now());
        return row;
    }

    @Test
    void citizenAndStaffViewsOfOneComplaintAgreeOnEveryAnalysedField() throws Exception {
        when(repository.findById("CMP-0902")).thenReturn(Optional.of(storedComplaint()));
        when(accounts.citizenNames(any())).thenReturn(Map.of(1L, "Arjun Mehta"));
        when(remarks.findByComplaintIdOrderByCreatedAtAscIdAsc("CMP-0902")).thenReturn(List.of());
        when(grouping.summaryFor("ISS-0601")).thenReturn(Optional.empty());

        ComplaintDto citizenView = service.get("CMP-0902", false);
        ComplaintDto staffView = service.get("CMP-0902", true);

        assertThat(citizenView.id()).isEqualTo("CMP-0902").isEqualTo(staffView.id());
        assertThat(citizenView.description()).isEqualTo(staffView.description())
                .contains("electrical wire");
        assertThat(citizenView.location()).isEqualTo("slum area, main road")
                .isEqualTo(staffView.location());
        assertThat(citizenView.category()).isEqualTo("ELECTRICITY")
                .isEqualTo(staffView.category());
        assertThat(citizenView.department()).isEqualTo("ELECTRICAL_DEPARTMENT")
                .isEqualTo(staffView.department());
        assertThat(citizenView.summary()).isEqualTo(staffView.summary())
                .isEqualTo("Exposed electrical wiring posing a shock hazard.");
        assertThat(citizenView.severity()).isEqualTo(9).isEqualTo(staffView.severity());
        assertThat(citizenView.urgency()).isEqualTo("CRITICAL")
                .isEqualTo(staffView.urgency());
        assertThat(citizenView.analysisLocation()).isEqualTo(staffView.analysisLocation());
        assertThat(citizenView.priorityLevel()).isEqualTo("HIGH")
                .isEqualTo(staffView.priorityLevel());
        assertThat(citizenView.citizenName()).isEqualTo("Arjun Mehta");
    }
}
