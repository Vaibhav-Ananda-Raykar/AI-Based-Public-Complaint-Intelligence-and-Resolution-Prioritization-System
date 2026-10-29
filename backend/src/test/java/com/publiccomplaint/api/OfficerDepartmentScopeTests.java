package com.publiccomplaint.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.publiccomplaint.auth.AccountService;
import com.publiccomplaint.auth.UserEntity;
import com.publiccomplaint.dto.ComplaintDtos.UpdateComplaintRequest;
import com.publiccomplaint.storage.ComplaintEntity;
import java.util.Optional;
import com.publiccomplaint.analysis.AnalysisJobRepository;
import com.publiccomplaint.analysis.ComplaintNumberAllocator;
import com.publiccomplaint.service.ComplaintValidator;
import com.publiccomplaint.service.DepartmentAssigner;
import com.publiccomplaint.service.SimilarityDetector;
import com.publiccomplaint.storage.ComplaintCommentRepository;
import com.publiccomplaint.storage.ComplaintRemarkRepository;
import com.publiccomplaint.storage.ComplaintRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
class OfficerDepartmentScopeTests {
    @Mock ComplaintRepository repository;
    @Mock ComplaintCommentRepository comments;
    @Mock ComplaintRemarkRepository remarks;
    @Mock ComplaintValidator validator;
    @Mock ComplaintNumberAllocator numbers;
    @Mock AnalysisJobRepository analysisJobs;
    @Mock SimilarityDetector similarity;
    @Mock com.publiccomplaint.issue.IssueGroupingService grouping;
    @Mock AccountService accounts;
    @Mock com.publiccomplaint.auth.OfficerDirectory officers;
    @Mock JdbcTemplate jdbc;
    DepartmentAssigner departmentAssigner = new DepartmentAssigner();

    /**
     * Builds the service under test with this test's collaborators. Written once
     * so adding a dependency never means editing five call sites (which is
     * exactly what happened when the analysis pipeline was introduced).
     */
    private ComplaintApiService newService() {
        return new ComplaintApiService(repository, comments, remarks, validator,
                numbers, analysisJobs, similarity, grouping, accounts, departmentAssigner,
                officers, jdbc, 3, 500);
    }

    @Test
    void officerSearchAlwaysUsesTheirDepartmentFilter() throws Exception {
        ComplaintApiService service = newService();
        UserEntity officer = officer();
        when(repository.search(isNull(), isNull(), isNull(), eq("WATER_DEPARTMENT"), isNull(), any(Pageable.class)))
                .thenReturn(Page.empty());

        assertThat(service.search(null, null, null, null, null, null, null, officer).complaints()).isEmpty();

        verify(repository).search(isNull(), isNull(), isNull(), eq("WATER_DEPARTMENT"), isNull(), any(Pageable.class));
    }

    @Test
    void officerCannotBroadenTheirSearchToAnotherDepartment() throws Exception {
        ComplaintApiService service = newService();

        assertThat(service.search(null, null, null, "ROAD_DEPARTMENT", null, null, null, officer())
                .complaints()).isEmpty();

        verify(repository, never()).search(any(), any(), any(), any(), any(), any(Pageable.class));
    }

    @Test
    void officerCannotChangeClassificationPriorityRoutingOrAssignment() {
        ComplaintApiService service = newService();
        UpdateComplaintRequest request = new UpdateComplaintRequest(
                null, "ROAD", null, null, null, null, null, null, null, null);

        assertThatThrownBy(() -> service.update("CMP-0001", request, officer()))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessageContaining("status, remarks, and resolution");
        verifyNoInteractions(repository);
    }

    @Test
    void officerCannotReadCommentsOutsideTheirDepartment() throws Exception {
        ComplaintApiService service = newService();
        ComplaintEntity row = new ComplaintEntity();
        row.setId("CMP-0002");
        row.setDepartment("ROAD_DEPARTMENT");
        when(repository.findById("CMP-0002")).thenReturn(Optional.of(row));

        assertThatThrownBy(() -> service.getComments("CMP-0002", officer()))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessageContaining("outside your department");
        verifyNoInteractions(comments);
    }

    @Test
    void officersCannotPostCitizenComments() throws Exception {
        ComplaintApiService service = newService();

        assertThatThrownBy(() -> service.addComment("CMP-0001", "test", officer()))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessageContaining("Only citizens can add comments");
        verifyNoInteractions(repository, comments);
    }

    /**
     * A caller cannot make the server read an unbounded number of rows: an
     * oversized limit is clamped, and the response states the effective page.
     */
    @Test
    void searchIsBoundedEvenWhenAHugeLimitIsRequested() throws Exception {
        ComplaintApiService service = newService();
        when(repository.search(any(), any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(Page.empty());

        var page = service.search(null, null, null, null, null, 100000, null, admin());

        ArgumentCaptor<Pageable> requested = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).search(isNull(), isNull(), isNull(), isNull(), isNull(), requested.capture());
        assertThat(requested.getValue().getPageSize()).isEqualTo(500);
        assertThat(page.limit()).isEqualTo(500);
        assertThat(page.offset()).isZero();
        assertThat(page.total()).isZero();
    }

    private static UserEntity admin() {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setFullName("Super Admin");
        user.setEmail("s.verma@portal.example.com");
        user.setRole("ADMIN");
        return user;
    }

    private static UserEntity officer() {
        UserEntity user = new UserEntity();
        user.setId(42L);
        user.setFullName("Water Officer");
        user.setEmail("officer@example.com");
        user.setDepartment("Water Department");
        user.setRole("OFFICER");
        return user;
    }
}
