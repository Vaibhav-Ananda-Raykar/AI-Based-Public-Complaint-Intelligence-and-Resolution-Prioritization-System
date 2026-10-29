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

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The recovery mechanism a DEFAULT deployment serves.
 *
 * <p>No {@code app.reset.otp.enabled} override appears here on purpose: this
 * class pins the shipped configuration. Recovery is the one-time <em>token</em>
 * flow, and it stays the token flow even when a mail transport is configured —
 * the emailed-code flow is an opt-in that a deployment must enable explicitly
 * ({@code PasswordRecoveryApiTests} covers it once enabled). Without these
 * assertions, a default of {@code true} could silently turn every
 * mail-configured deployment into the code flow again.</p>
 */
@SpringBootTest(properties = {
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false",
        /* Routing, not the abuse guard: the guard's own behaviour is pinned down
           in RecoveryRateLimitTests with a deliberately tiny budget. */
        "app.rate-limit.recovery-per-minute=1000"
})
@AutoConfigureMockMvc
class PasswordRecoveryShippedMechanismTests {

    private static final String FORGOT = "/api/auth/password/forgot";
    private static final String VERIFY = "/api/auth/password/otp/verify";
    private static final String MODE = "/api/auth/password/recovery-mode";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService auth;

    @MockitoBean
    private PasswordResetNotifier resetNotifier;

    @Test
    void theShippedDefaultIsTheTokenFlowEvenWhenMailIsConfigured() throws Exception {
        when(resetNotifier.isConfigured()).thenReturn(true);

        mockMvc.perform(get(MODE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("TOKEN"))
                /* The transport still reports itself, which is what lets the
                   interface promise an email — it just does not change which
                   mechanism carries the credential. */
                .andExpect(jsonPath("$.emailDeliveryConfigured").value(true))
                .andExpect(jsonPath("$.tokenExposed").value(false));
    }

    @Test
    void anAddressRequestUsesTheTokenFlowAndNeverIssuesACode() throws Exception {
        when(resetNotifier.isConfigured()).thenReturn(true);
        when(auth.requestPasswordReset("citizen@example.com")).thenReturn("one-time-token");

        MvcResult result = mockMvc.perform(post(FORGOT)
                        .contentType("application/json")
                        .content("{\"identity\":\"citizen@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.mode").value("TOKEN"))
                .andExpect(jsonPath("$.resetToken").value(org.hamcrest.Matchers.nullValue()))
                .andReturn();

        verify(auth).requestPasswordReset("citizen@example.com");
        verify(auth, never()).requestPasswordOtp(anyString());
        /* The credential the service minted is nowhere in the answer. */
        assertThat(result.getResponse().getContentAsString()).doesNotContain("one-time-token");
    }

    @Test
    void theCodeEndpointIsRefusedWhileTheCodeFlowIsOff() throws Exception {
        mockMvc.perform(post(VERIFY)
                        .contentType("application/json")
                        .content("{\"identity\":\"citizen@example.com\",\"otp\":\"123456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(400));

        /* A code can therefore never authorise a password change on a
           deployment that did not opt into codes. */
        verify(auth, never()).verifyPasswordOtp(anyString(), anyString());
    }
}
