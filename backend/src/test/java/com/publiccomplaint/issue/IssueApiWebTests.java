package com.publiccomplaint.issue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.auth.AuthService;
import com.publiccomplaint.auth.UserEntity;
import com.publiccomplaint.dto.IssueDtos.IssueDetailDto;
import com.publiccomplaint.dto.IssueDtos.IssueDto;
import com.publiccomplaint.dto.IssueDtos.IssueReportDto;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Web layer of the shared-issue API: role enforcement and the response shape.
 *
 * <p>The rule this file exists to pin down is that authorization is decided on the
 * server: a citizen has no issue-level access at all, an officer is scoped to their
 * own department and may change only workflow fields, and merging, splitting and
 * reviewing are administrator-only. The services are mocked, so no database is
 * needed; the real behaviour against MySQL is covered by
 * {@code tools/e2e_issue_grouping_check.sh}.</p>
 */
@SpringBootTest(properties = {
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false"
})
@AutoConfigureMockMvc
class IssueApiWebTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean private IssueQueryService issues;
    @MockitoBean private IssueGroupingService grouping;
    @MockitoBean private AuthService auth;

    private static IssueDto issue() {
        return new IssueDto("ISS-0001", "IN_PROGRESS", "ROAD", "ROAD_DEPARTMENT", 8, 80, "HIGH",
                0L, 3, 3, 1, 74, 2L, "K. Sharma", "2026-10-12T09:00",
                "2026-10-12T09:00", "2026-10-12T10:00");
    }

    private static IssueDetailDto detail() {
        return new IssueDetailDto(issue(),
                List.of(new IssueReportDto("CMP-0001", "IN_PROGRESS", "ROAD", "POTHOLE", 8, "HIGH",
                        "HIGH", "Shivaji Nagar Main Road, Ward 4", 80, "HIGH", "LEADER", null,
                        "2026-10-12T09:00", "2026-10-12T10:00", null)),
                List.of(), List.of());
    }

    private static UserEntity account(String role, String department) {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setFullName("Test " + role);
        user.setEmail("test@example.com");
        user.setRole(role);
        user.setDepartment(department);
        user.setStatus("ACTIVE");
        return user;
    }

    private void authenticatedAs(String role, String department) {
        AccountPrincipal principal = account(role, department);
        when(auth.authenticate(anyString())).thenReturn(principal);
    }

    @Test
    void citizensHaveNoIssueLevelAccess() throws Exception {
        authenticatedAs("CITIZEN", null);

        mockMvc.perform(get("/api/issues").header("Authorization", "Bearer test"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(get("/api/issues/ISS-0001").header("Authorization", "Bearer test"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theIssueListIsOneRowPerIssueAndReportsTheCounts() throws Exception {
        authenticatedAs("ADMIN", null);
        when(issues.search(any(), any(), any(), any(), any(), isNull(), any(), any()))
                .thenReturn(new IssueQueryService.IssuePage(List.of(issue()), 1L, 100, 0));

        mockMvc.perform(get("/api/issues").header("Authorization", "Bearer test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.issues[0].id").value("ISS-0001"))
                .andExpect(jsonPath("$.issues[0].reportCount").value(3))
                .andExpect(jsonPath("$.issues[0].reporterCount").value(3))
                .andExpect(jsonPath("$.issues[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.issues[0].unconfirmedReportCount").value(1))
                .andExpect(jsonPath("$.total").value(1));
    }

    /** An officer can never widen their own scope, whatever they ask for. */
    @Test
    void officerIssueListIsAlwaysScopedToTheirDepartment() throws Exception {
        authenticatedAs("OFFICER", "Water Department");
        when(issues.search(any(), any(), any(), any(), any(), eq("WATER_DEPARTMENT"), any(), any()))
                .thenReturn(new IssueQueryService.IssuePage(List.of(), 0L, 100, 0));

        mockMvc.perform(get("/api/issues").param("department", "ROAD_DEPARTMENT")
                        .header("Authorization", "Bearer test"))
                .andExpect(status().isOk());

        verify(issues).search(any(), any(), any(), any(), any(), eq("WATER_DEPARTMENT"), any(), any());
    }

    @Test
    void anOfficerCannotOpenAnotherDepartmentsIssue() throws Exception {
        authenticatedAs("OFFICER", "Water Department");
        when(issues.detail(eq("ISS-0001"), anyBoolean(), eq("WATER_DEPARTMENT"))).thenReturn(null);

        mockMvc.perform(get("/api/issues/ISS-0001").header("Authorization", "Bearer test"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Issue not found: ISS-0001"));
    }

    @Test
    void anOfficerMayUpdateOnlyWorkflowFields() throws Exception {
        authenticatedAs("OFFICER", "ROAD_DEPARTMENT");
        /* The issue is in the officer's own department, so the refusal below is about
           the FIELD, not about the scope. */
        when(grouping.summaryFor("ISS-0001")).thenReturn(Optional.of(
                new IssueGroupingService.IssueSummary("ISS-0001", "ASSIGNED", 2, 2,
                        "ROAD_DEPARTMENT", 8, 74, "HIGH", "K. Sharma", 2L, null)));

        mockMvc.perform(patch("/api/issues/ISS-0001").header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"priority\":\"CRITICAL\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(
                        "Officers may update the status, remarks and resolution of an issue only."));
    }

    @Test
    void anOfficerCannotTouchAnIssueOutsideTheirDepartment() throws Exception {
        authenticatedAs("OFFICER", "Water Department");
        when(grouping.summaryFor("ISS-0001")).thenReturn(Optional.of(
                new IssueGroupingService.IssueSummary("ISS-0001", "ASSIGNED", 2, 2,
                        "ROAD_DEPARTMENT", 8, 74, "HIGH", "K. Sharma", 2L, null)));

        mockMvc.perform(patch("/api/issues/ISS-0001").header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(
                        "You are not allowed to update issues outside your department."));
        verify(grouping, never()).propagateStatus(anyString(), anyString(), anyString(),
                anyString(), any(), any());
    }

    @Test
    void aSharedStatusUpdatePropagatesToEveryReport() throws Exception {
        authenticatedAs("OFFICER", "ROAD_DEPARTMENT");
        when(grouping.summaryFor("ISS-0001")).thenReturn(Optional.of(
                new IssueGroupingService.IssueSummary("ISS-0001", "ASSIGNED", 3, 3,
                        "ROAD_DEPARTMENT", 8, 74, "HIGH", "K. Sharma", 2L, null)));
        when(issues.detail("ISS-0001", true, null)).thenReturn(detail());

        mockMvc.perform(patch("/api/issues/ISS-0001").header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"status\":\"in-progress\",\"remark\":\"Crew on site.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(grouping).propagateStatus(eq("ISS-0001"), eq("IN_PROGRESS"), anyString(),
                eq("OFFICER"), eq("Crew on site."), any());
    }

    @Test
    void mergingSplittingAndReviewingAreAdministratorOnly() throws Exception {
        authenticatedAs("OFFICER", "ROAD_DEPARTMENT");

        mockMvc.perform(post("/api/issues/merge").header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"sourceIssueId\":\"ISS-0001\",\"targetIssueId\":\"ISS-0002\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/issues/ISS-0001/split").header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"complaintIds\":[\"CMP-0001\"]}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/issues/review").header("Authorization", "Bearer test"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/issues/candidates/5/confirm")
                        .header("Authorization", "Bearer test")
                        .contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());

        verify(grouping, never()).merge(anyString(), anyString(), any(), any());
        verify(grouping, never()).split(anyString(), any(), any(), any());
        verify(grouping, never()).confirmCandidate(anyLong(), any(), any());
    }

    @Test
    void anAdministratorCanMergeTwoIssues() throws Exception {
        authenticatedAs("ADMIN", null);
        when(issues.detail("ISS-0002", true, null)).thenReturn(detail());

        mockMvc.perform(post("/api/issues/merge").header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"sourceIssueId\":\"ISS-0001\",\"targetIssueId\":\"ISS-0002\","
                                + "\"reason\":\"Same pipeline.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(grouping).merge(eq("ISS-0001"), eq("ISS-0002"), eq("Same pipeline."),
                any(AccountPrincipal.class));
    }

    @Test
    void theReviewQueueIsListedForAdministrators() throws Exception {
        authenticatedAs("ADMIN", null);
        when(issues.reviewQueue(isNull())).thenReturn(List.of());

        mockMvc.perform(get("/api/issues/review").header("Authorization", "Bearer test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(issues).reviewQueue(isNull());
    }

    @Test
    void anEmptySplitRequestIsRejectedWithTheSharedErrorShape() throws Exception {
        authenticatedAs("ADMIN", null);

        mockMvc.perform(post("/api/issues/ISS-0001/split").header("Authorization", "Bearer test")
                        .contentType("application/json").content("{\"complaintIds\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void anOfficerWithoutADepartmentSeesNothingRatherThanEverything() throws Exception {
        authenticatedAs("OFFICER", null);

        mockMvc.perform(get("/api/issues").header("Authorization", "Bearer test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues").isEmpty());

        verify(issues, never()).search(any(), any(), any(), any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void anUnknownIssueIdIsA404() throws Exception {
        authenticatedAs("ADMIN", null);
        when(issues.detail("ISS-9999", true, null)).thenReturn(null);

        mockMvc.perform(get("/api/issues/ISS-9999").header("Authorization", "Bearer test"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Issue not found: ISS-9999"));
    }

    @Test
    void anInvalidStatusTokenIsRejected() throws Exception {
        authenticatedAs("ADMIN", null);
        when(grouping.summaryFor("ISS-0001")).thenReturn(Optional.of(
                new IssueGroupingService.IssueSummary("ISS-0001", "ASSIGNED", 1, 1,
                        "ROAD_DEPARTMENT", 8, 74, "HIGH", null, null, null)));

        mockMvc.perform(patch("/api/issues/ISS-0001").header("Authorization", "Bearer test")
                        .contentType("application/json").content("{\"status\":\"ON_FIRE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        assertThat(true).isTrue();
    }
}
