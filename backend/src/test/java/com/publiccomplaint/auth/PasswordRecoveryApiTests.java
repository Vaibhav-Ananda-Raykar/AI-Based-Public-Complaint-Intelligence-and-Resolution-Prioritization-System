package com.publiccomplaint.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.publiccomplaint.api.TooManyRequestsException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The password-recovery HTTP surface: which mechanism each request selects, what
 * the responses are allowed to contain, and how the failure cases are mapped.
 *
 * <p>{@link AuthService} is mocked here because its behaviour is covered
 * directly in {@code PasswordOtpResetTests}; what these tests pin down is the
 * <em>contract</em> — the code that was typed never appears in a response, the
 * same request produces the same answer for known and unknown addresses, and
 * each refusal carries the documented status and the shared error shape.</p>
 */
@SpringBootTest(properties = {
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false",
        /* These tests exercise routing and mapping, not the abuse guard: several
           of them share one caller (MockMvc's default remote address) inside a
           single minute, so the production budget would reject them before they
           could assert anything. The guard's own behaviour is pinned down in
           RecoveryRateLimitTests, where the budget is deliberately tiny. */
        "app.rate-limit.recovery-per-minute=1000",
        /* This class covers the OPT-IN emailed-code flow. The shipped
           configuration leaves codes off, so it is enabled explicitly here —
           exactly as a deployment that wants codes must enable it.
           PasswordRecoveryShippedMechanismTests pins the default. */
        "app.reset.otp.enabled=true"
})
@AutoConfigureMockMvc
class PasswordRecoveryApiTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService auth;

    @MockitoBean
    private PasswordResetNotifier resetNotifier;

    private static final String FORGOT = "/api/auth/password/forgot";
    private static final String VERIFY = "/api/auth/password/otp/verify";
    private static final String MODE = "/api/auth/password/recovery-mode";

    /* ------------------------------------------------------------------ *
     *  Which mechanism is offered                                         *
     * ------------------------------------------------------------------ */

    @Test
    void theTokenFlowIsReportedWhenNoMailTransportIsConfigured() throws Exception {
        when(resetNotifier.isConfigured()).thenReturn(false);

        mockMvc.perform(get(MODE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.mode").value("TOKEN"))
                .andExpect(jsonPath("$.emailDeliveryConfigured").value(false));
    }

    @Test
    void theCodeFlowIsReportedOnceDeliveryIsConfigured() throws Exception {
        when(resetNotifier.isConfigured()).thenReturn(true);

        mockMvc.perform(get(MODE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("OTP"))
                .andExpect(jsonPath("$.emailDeliveryConfigured").value(true))
                /* The interface needs the two facts below to draw the code step. */
                .andExpect(jsonPath("$.otpDigits").value(6))
                .andExpect(jsonPath("$.otpExpiresInSeconds").value(300));
    }

    /* ------------------------------------------------------------------ *
     *  Requesting recovery                                                *
     * ------------------------------------------------------------------ */

    @Test
    void anAddressRequestUsesTheCodeFlowAndNeverReturnsACode() throws Exception {
        when(resetNotifier.isConfigured()).thenReturn(true);
        when(auth.requestPasswordOtp(anyString())).thenReturn(AuthService.OtpRequestOutcome.SENT);

        MvcResult result = mockMvc.perform(post(FORGOT)
                        .contentType("application/json")
                        .content("{\"identity\":\"citizen@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.mode").value("OTP"))
                .andExpect(jsonPath("$.delivered").value(true))
                /* The local development token is NOT produced on this path. */
                .andExpect(jsonPath("$.resetToken").value(org.hamcrest.Matchers.nullValue()))
                .andReturn();

        verify(auth).requestPasswordOtp("citizen@example.com");
        verify(auth, never()).requestPasswordReset(anyString());
        /* Nothing secret is echoed: only the resetTicket endpoint may hand out a
           credential, and a recovery CODE is never part of a response at all. */
        assertThat(result.getResponse().getContentAsString()).doesNotContain("otp:");
    }

    @Test
    void aMobileNumberKeepsTheTokenFlowEvenWhenDeliveryIsConfigured() throws Exception {
        when(resetNotifier.isConfigured()).thenReturn(true);
        when(auth.requestPasswordReset("9876543210")).thenReturn("one-time-token");

        MvcResult result = mockMvc.perform(post(FORGOT)
                        .contentType("application/json")
                        .content("{\"identity\":\"9876543210\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("TOKEN"))
                /* The token flow still runs — it is the mechanism that already
                   worked — but the credential it issued is NOT echoed back. */
                .andExpect(jsonPath("$.resetToken").value(org.hamcrest.Matchers.nullValue()))
                .andReturn();

        verify(auth).requestPasswordReset("9876543210");
        /* A code can only travel by email, so none is ever generated. */
        verify(auth, never()).requestPasswordOtp(anyString());
        assertThat(result.getResponse().getContentAsString()).doesNotContain("one-time-token");
    }

    @Test
    void anUnconfiguredDeploymentStillRunsTheTokenFlowWithoutReturningTheToken() throws Exception {
        when(resetNotifier.isConfigured()).thenReturn(false);
        when(auth.requestPasswordReset("citizen@example.com")).thenReturn("one-time-token");

        MvcResult result = mockMvc.perform(post(FORGOT)
                        .contentType("application/json")
                        .content("{\"identity\":\"citizen@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("TOKEN"))
                .andExpect(jsonPath("$.resetToken").value(org.hamcrest.Matchers.nullValue()))
                .andReturn();

        /* No transport, no delivery claim: the message offers no email. */
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("one-time-token")
                .doesNotContain("has been sent");
    }

    @Test
    void evenWhenTheServiceIssuesATokenThePublicResponseIsIdenticalToAnUnknownAddress() throws Exception {
        /* No transport configured: this deployment serves the TOKEN flow, which
           is the flow whose response could leak a credential. */
        when(resetNotifier.isConfigured()).thenReturn(false);
        /* The service DOES issue a real token for the registered address … */
        when(auth.requestPasswordReset("citizen@example.com")).thenReturn("super-secret-reset-token");
        when(auth.requestPasswordReset("nobody@example.com")).thenReturn(null);

        String known = bodyOf("citizen@example.com");
        String unknown = bodyOf("nobody@example.com");

        /* … and the HTTP answer still says nothing about it: same body, and the
           credential itself appears nowhere (no API response, no page, no URL). */
        assertThat(known).isEqualTo(unknown);
        assertThat(known).doesNotContain("super-secret-reset-token", "resetToken\":\"");
        assertThat(known).doesNotContain("not found", "does not exist", "no such");
    }

    @Test
    void aRefusedSendIsReportedInsteadOfClaimingALinkWasSent() throws Exception {
        /* A mobile identity stays on the token path even though a transport is
           configured (an email identity would be offered the code instead). */
        when(resetNotifier.isConfigured()).thenReturn(true);
        when(auth.requestPasswordReset("9876543210")).thenReturn("one-time-token");
        when(auth.isTokenDeliveryDegraded()).thenReturn(true);

        mockMvc.perform(post(FORGOT)
                        .contentType("application/json")
                        .content("{\"identity\":\"9876543210\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delivered").value(false))
                .andExpect(jsonPath("$.resetToken").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("could not send")));
    }

    @Test
    void recoveryModeReportsThatTheTokenIsNotExposedByDefault() throws Exception {
        when(resetNotifier.isConfigured()).thenReturn(false);

        /* The interface uses this flag to decide whether it may promise an
           on-page token; the shipped default must say no. */
        mockMvc.perform(get(MODE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("TOKEN"))
                .andExpect(jsonPath("$.tokenExposed").value(false));
    }

    @Test
    void aFailedDeliveryIsReportedInsteadOfClaimingTheCodeWasSent() throws Exception {
        when(resetNotifier.isConfigured()).thenReturn(true);
        when(auth.requestPasswordOtp(anyString())).thenReturn(AuthService.OtpRequestOutcome.DELIVERY_FAILED);
        when(auth.isOtpDeliveryDegraded()).thenReturn(true);

        mockMvc.perform(post(FORGOT)
                        .contentType("application/json")
                        .content("{\"identity\":\"citizen@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delivered").value(false))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("could not send")));
    }

    @Test
    void theRequestAnswerIsIdenticalForKnownAndUnknownAddresses() throws Exception {
        when(resetNotifier.isConfigured()).thenReturn(true);
        when(auth.requestPasswordOtp(anyString())).thenReturn(AuthService.OtpRequestOutcome.ACCEPTED_SILENTLY);

        String known = bodyOf("citizen@example.com");
        String unknown = bodyOf("nobody@example.com");

        /* Indistinguishable answers are the whole point: a difference would turn
           this endpoint into an account-existence oracle. */
        assertThat(known).isEqualTo(unknown);
        /* Both answers stay the conditional "if an account matches..." wording,
           which claims nothing about this particular address. */
        assertThat(known).doesNotContain("unknown", "not found", "does not exist", "no such");
    }

    @Test
    void aMissingIdentityIsRejected() throws Exception {
        mockMvc.perform(post(FORGOT)
                        .contentType("application/json")
                        .content("{\"identity\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(400));
    }

    /* ------------------------------------------------------------------ *
     *  Verifying the code                                                 *
     * ------------------------------------------------------------------ */

    @Test
    void aVerifiedCodeReturnsATicketAndNeverTheCode() throws Exception {
        when(auth.verifyPasswordOtp("citizen@example.com", "123456")).thenReturn("ticket-abc");

        MvcResult result = mockMvc.perform(post(VERIFY)
                        .contentType("application/json")
                        .content("{\"identity\":\"citizen@example.com\",\"otp\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.resetTicket").value("ticket-abc"))
                .andReturn();

        /* The typed code must not come back — not in the body, and therefore not
           in browser storage or a URL either. */
        assertThat(result.getResponse().getContentAsString()).doesNotContain("123456");
    }

    @Test
    void aRejectedCodeIsAnsweredWith400AndTheSharedErrorShape() throws Exception {
        when(auth.verifyPasswordOtp(anyString(), anyString()))
                .thenThrow(new IllegalArgumentException("That code is not valid or has expired. Request a new one."));

        mockMvc.perform(post(VERIFY)
                        .contentType("application/json")
                        .content("{\"identity\":\"citizen@example.com\",\"otp\":\"999999\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void aSpentAttemptBudgetIsAnsweredWith429() throws Exception {
        when(auth.verifyPasswordOtp(anyString(), anyString()))
                .thenThrow(new TooManyRequestsException("Too many incorrect codes. Wait a few minutes."));

        mockMvc.perform(post(VERIFY)
                        .contentType("application/json")
                        .content("{\"identity\":\"citizen@example.com\",\"otp\":\"000000\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Too many incorrect codes")));
    }

    @Test
    void aDatabaseFailureIsAnsweredWith503AndTheSharedErrorShape() throws Exception {
        when(auth.verifyPasswordOtp(anyString(), anyString()))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("connection refused"));

        mockMvc.perform(post(VERIFY)
                        .contentType("application/json")
                        .content("{\"identity\":\"citizen@example.com\",\"otp\":\"123456\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(503));
    }

    @Test
    void aMissingCodeIsRejectedWithoutTouchingTheService() throws Exception {
        mockMvc.perform(post(VERIFY)
                        .contentType("application/json")
                        .content("{\"identity\":\"citizen@example.com\"}"))
                .andExpect(status().isBadRequest());

        /* A code's LENGTH is checked in the service, which owns the one message
           every rejection shares; a missing field never gets that far. */
        verify(auth, never()).verifyPasswordOtp(anyString(), anyString());
    }

    /* ------------------------------------------------------------------ *
     *  Completing the change                                              *
     * ------------------------------------------------------------------ */

    @Test
    void aCodeCannotBeExchangedForANewPasswordDirectly() throws Exception {
        org.mockito.Mockito.doThrow(new IllegalArgumentException("Reset token is invalid or expired. Request a new one."))
                .when(auth).resetPassword(anyString(), anyString());

        mockMvc.perform(post("/api/auth/password/reset")
                        .contentType("application/json")
                        .content("{\"token\":\"123456\",\"newPassword\":\"NewPass123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("invalid or expired")));
    }

    private String bodyOf(String identity) throws Exception {
        return mockMvc.perform(post(FORGOT)
                        .contentType("application/json")
                        .content("{\"identity\":\"" + identity + "\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }
}
