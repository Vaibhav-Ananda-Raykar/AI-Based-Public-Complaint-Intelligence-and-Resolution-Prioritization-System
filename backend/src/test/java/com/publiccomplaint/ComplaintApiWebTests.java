package com.publiccomplaint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.publiccomplaint.ai.AIException;
import com.publiccomplaint.auth.AuthService;
import com.publiccomplaint.auth.PasswordResetNotifier;
import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.exception.ApiErrorResponse;
import com.publiccomplaint.exception.GlobalExceptionHandler;
import com.publiccomplaint.auth.UserEntity;
import com.publiccomplaint.api.ComplaintApiService;
import com.publiccomplaint.api.ComplaintNotFoundException;
import com.publiccomplaint.dto.ComplaintDtos.ComplaintDto;
import com.publiccomplaint.dto.ComplaintDtos.ComplaintPage;
import com.publiccomplaint.dto.ComplaintDtos.NameCount;
import com.publiccomplaint.dto.ComplaintDtos.SimilarDto;
import com.publiccomplaint.dto.ComplaintDtos.StatsResponse;
import com.publiccomplaint.service.ValidationException;
import com.publiccomplaint.storage.StorageException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Web-layer checks for the complaint API: request mapping, response envelope,
 * and the shared error shapes (400 validation, 404 unknown id, 502 AI failure,
 * 503 database failure). {@link ComplaintApiService} is mocked, so no MySQL is
 * required; live end-to-end behavior is verified against the real database.
 */
@SpringBootTest(properties = {
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false"
})
@AutoConfigureMockMvc
class ComplaintApiWebTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ComplaintApiService service;

    @MockitoBean
    private AuthService auth;

    @MockitoBean
    private PasswordResetNotifier resetNotifier;

    @Autowired
    private GlobalExceptionHandler errorHandler;

    private AccountPrincipal adminUser() { UserEntity u = new UserEntity(); u.setFullName("Test Admin"); u.setEmail("test@example.com"); u.setRole("ADMIN"); u.setStatus("ACTIVE"); return u; }

    private void authenticated() { when(auth.authenticate(anyString())).thenReturn(adminUser()); }

    /** The shape a freshly accepted complaint has: stored, not yet analysed. */
    private static ComplaintDto pendingDto() {
        return new ComplaintDto(
                "CMP-0042",
                "Large pothole forming near the college gate.",
                "College Main Gate, Ward 4",
                "PENDING_ANALYSIS",
                "2026-10-12T09:12",
                "2026-10-12T09:12",
                null,
                null, null, null, null, null, null, null,
                null, null, null, null, null, 0,
                null, null, null, null, null,
                "Arjun Mehta",
                "ISS-0042", null, 1, 1, "LEADER", null,
                null, null);
    }

    private static ComplaintDto sampleDto() {
        return new ComplaintDto(
                "CMP-0001",
                "A large pothole has formed near the college gate.",
                "College Main Gate, Ward 4",
                "ANALYZED",
                "2026-09-18T09:12",
                "2026-09-19T08:04",
                "2026-09-19T08:05",
                "ROAD",
                "POTHOLE",
                "College Main Gate",
                8,
                "HIGH",
                "HIGH",
                50,
                "ROAD_DEPARTMENT",
                "Large pothole near the college gate creating a road safety risk.",
                "Inspect and repair the pothole.",
                75,
                "HIGH",
                0,
                null,
                null,
                /* assignment columns (null while unassigned) */
                null,
                null,
                null,
                /* filing citizen (resolved from citizen_portal.citizen_users) */
                "Arjun Mehta",
                /* shared issue: counts only, never another citizen's identity */
                "ISS-0001", "IN_PROGRESS", 3, 3, "LEADER", null,
                null, null);
    }

    @Test
    void listReturnsEnvelopeWithComplaints() throws Exception {
        when(service.search(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new ComplaintPage(List.of(sampleDto()), 1, 200, 0));

        authenticated();
        mockMvc.perform(get("/api/complaints").header("Authorization", "Bearer test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.complaints[0].id").value("CMP-0001"))
                .andExpect(jsonPath("$.complaints[0].priorityScore").value(75))
                .andExpect(jsonPath("$.complaints[0].priorityLevel").value("HIGH"))
                .andExpect(jsonPath("$.complaints[0].problemType").value("POTHOLE"))
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void detailReturnsSingleComplaint() throws Exception {
        when(service.get(org.mockito.ArgumentMatchers.eq("CMP-0001"), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(sampleDto());

        authenticated();
        mockMvc.perform(get("/api/complaints/CMP-0001").header("Authorization", "Bearer test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.complaints[0].id").value("CMP-0001"))
                .andExpect(jsonPath("$.complaints[0].status").value("ANALYZED"))
                /* The shared-issue facts the citizen/officer/admin lists render. */
                .andExpect(jsonPath("$.complaints[0].issueGroupId").value("ISS-0001"))
                .andExpect(jsonPath("$.complaints[0].issueStatus").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.complaints[0].reportCount").value(3))
                .andExpect(jsonPath("$.complaints[0].reporterCount").value(3));
    }

    @Test
    void unknownIdIs404WithSharedErrorShape() throws Exception {
        when(service.get(org.mockito.ArgumentMatchers.eq("CMP-9999"), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenThrow(new ComplaintNotFoundException("CMP-9999"));

        authenticated();
        mockMvc.perform(get("/api/complaints/CMP-9999").header("Authorization", "Bearer test"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Complaint not found: CMP-9999"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    void invalidSubmissionIs400WithValidatorMessage() throws Exception {
        when(service.submit(any(), any(), any(AccountPrincipal.class)))
                .thenThrow(new ValidationException(
                        "Please describe the complaint in more detail (at least 10 characters)."));

        authenticated();
        mockMvc.perform(post("/api/complaints").header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"description\":\"short\",\"location\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(
                        "Please describe the complaint in more detail (at least 10 characters)."));
    }

    /**
     * Persist-first contract: a submission is acknowledged with 201 and an
     * explicit {@code PENDING_ANALYSIS} status, because the AI provider is no
     * longer called from the request path. The complaint itself is already
     * stored when the citizen gets this answer.
     */
    @Test
    void submissionIsAcceptedForAsynchronousAnalysis() throws Exception {
        when(service.submit(any(), any(), any(AccountPrincipal.class)))
                .thenReturn(pendingDto());

        authenticated();
        mockMvc.perform(post("/api/complaints").header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"description\":\"Valid description over ten chars\",\"location\":\"\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.analysisStatus").value("PENDING_ANALYSIS"))
                .andExpect(jsonPath("$.complaints[0].id").value("CMP-0042"))
                .andExpect(jsonPath("$.complaints[0].status").value("PENDING_ANALYSIS"))
                .andExpect(jsonPath("$.complaints[0].priorityScore").doesNotExist());
    }

    /**
     * Regression guard for the concurrent-submission defect: storing a report also
     * writes the shared-issue claim for its text, so two simultaneous submissions
     * can deadlock on InnoDB. The deadlock is retried on a fresh transaction and
     * the citizen still gets the normal 201 - without this, the burst measurement
     * caught 4 of 30 submissions answered with a 500 for a report never stored.
     */
    @Test
    void deadlockedSubmissionIsRetriedAndStillAccepted() throws Exception {
        when(service.submit(any(), any(), any(AccountPrincipal.class)))
                .thenThrow(new DeadlockLoserDataAccessException(
                        "Deadlock found when trying to get lock; try restarting transaction", null))
                .thenReturn(pendingDto());

        authenticated();
        mockMvc.perform(post("/api/complaints").header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"description\":\"Two citizens report the same burst pipe\",\"location\":\"\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.complaints[0].id").value("CMP-0042"))
                .andExpect(jsonPath("$.analysisStatus").value("PENDING_ANALYSIS"));

        verify(service, times(2)).submit(any(), any(), any(AccountPrincipal.class));
    }

    /**
     * When every attempt meets the lock conflict the caller is told the truth:
     * 503 with "nothing was saved", not a bare 500 that looks like a server bug
     * and hides that the report was never stored. The retry budget is spent
     * first (4 attempts), so a persistent conflict cannot be reported as success.
     */
    @Test
    void exhaustedDeadlockRetriesAreAnsweredAsServiceUnavailable() throws Exception {
        when(service.submit(any(), any(), any(AccountPrincipal.class)))
                .thenThrow(new DeadlockLoserDataAccessException(
                        "Deadlock found when trying to get lock; try restarting transaction", null));

        authenticated();
        mockMvc.perform(post("/api/complaints").header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"description\":\"Two citizens report the same burst pipe\",\"location\":\"\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("Nothing was saved")));

        verify(service, times(4)).submit(any(), any(), any(AccountPrincipal.class));
    }

    /**
     * The AI error contract is unchanged and stays covered: an AIException that
     * does reach the HTTP layer is still answered as 502 with the shared error
     * body (it is now raised by the worker/queue surface, not by submission).
     */
    @Test
    void aiFailureMapsTo502WithUserReadableMessage() {
        ResponseEntity<ApiErrorResponse> response =
                errorHandler.handleAi(new AIException("AI response was not valid JSON."));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(502);
        assertThat(response.getBody().message()).isNotEmpty();
    }

    @Test
    void databaseFailureIs503WithSharedErrorShape() throws Exception {
        when(service.search(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new StorageException("Unable to load complaints from the database."));

        authenticated();
        mockMvc.perform(get("/api/complaints").header("Authorization", "Bearer test"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value(
                        "The complaint database is currently unavailable. Please verify "
                                + "that MySQL is running and try again."));
    }

    @Test
    void statsReturnAggregates() throws Exception {
        when(service.stats()).thenReturn(new StatsResponse(
                true, "Dashboard statistics", 2, 1, 1,
                List.of(new NameCount("OPEN", 1), new NameCount("ANALYZED", 1)),
                List.of(new NameCount("ROAD", 1)),
                List.of(new NameCount("HIGH", 1))));

        mockMvc.perform(get("/api/complaints/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.byStatus[0].name").value("OPEN"))
                .andExpect(jsonPath("$.byCategory[0].count").value(1));
    }

    @Test
    void similarReturnsMatchesWithScores() throws Exception {
        when(service.similar(org.mockito.ArgumentMatchers.eq("CMP-0005"), any())).thenReturn(List.of(new SimilarDto(
                "CMP-0009", "Same drain overflowing again after light rain.",
                "Market Street, Ward 3", "DRAINAGE", "ANALYZED",
                "2026-09-22T08:00", 72, 88)));

        authenticated();
        mockMvc.perform(get("/api/complaints/CMP-0005/similar").header("Authorization", "Bearer test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Similar complaints detected."))
                .andExpect(jsonPath("$.complaints[0].id").value("CMP-0009"))
                .andExpect(jsonPath("$.complaints[0].textScore").value(72))
                .andExpect(jsonPath("$.complaints[0].combinedScore").value(88));
    }

    @Test
    void submitRejectsMissingBody() throws Exception {
        authenticated();
        mockMvc.perform(post("/api/complaints").header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void passwordResetRequestRunsTheTokenFlowButNeverReturnsTheTokenByDefault() throws Exception {
        /* Pin "no mail transport" so this asserts the SHIPPED contract on every
           machine, whatever SMTP happens to be configured on the host. */
        when(resetNotifier.isConfigured()).thenReturn(false);
        when(auth.requestPasswordReset("citizen@example.com")).thenReturn("one-time-token");

        MvcResult result = mockMvc.perform(post("/api/auth/password/forgot")
                        .contentType("application/json")
                        .content("{\"identity\":\"citizen@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                /* The token mechanism still runs — the service is asked for one —
                   but the credential itself is never echoed back: by default it
                   travels only by email, so no API response carries a reset token. */
                .andExpect(jsonPath("$.mode").value("TOKEN"))
                .andExpect(jsonPath("$.resetToken").value(org.hamcrest.Matchers.nullValue()))
                .andReturn();

        verify(auth).requestPasswordReset("citizen@example.com");
        assertThat(result.getResponse().getContentAsString()).doesNotContain("one-time-token");
    }

    @Test
    void passwordResetPersistsThroughAuthServiceAndReturnsNoContent() throws Exception {
        mockMvc.perform(post("/api/auth/password/reset")
                        .contentType("application/json")
                        .content("{\"token\":\"one-time-token\",\"newPassword\":\"UpdatedPass123\"}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void complaintListRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/complaints"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void registrationRejectsInvalidEmailAndWeakPassword() throws Exception {
        mockMvc.perform(post("/api/auth/register").contentType("application/json")
                        .content("{\"fullName\":\"Test Citizen\",\"email\":\"bad-email\",\"mobile\":\"9876543210\",\"password\":\"StrongPass123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(post("/api/auth/register").contentType("application/json")
                        .content("{\"fullName\":\"Test Citizen\",\"email\":\"valid@example.com\",\"mobile\":\"9876543210\",\"password\":\"weakpass\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }
}
