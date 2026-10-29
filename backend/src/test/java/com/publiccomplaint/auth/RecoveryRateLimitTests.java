package com.publiccomplaint.auth;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The per-caller budget on the password-recovery endpoints, enforced by
 * {@code RequestGuardFilter} before any controller runs.
 *
 * <p>The budget is deliberately tiny here (two per minute) so the guard can be
 * observed in three requests. It matters because both recovery calls are
 * account-security operations — one sends mail to an address and the other
 * spends a code's attempt budget — so neither may be free to call in a loop.</p>
 *
 * <p>This test class holds ONE test on purpose: the guard counts per caller and
 * per minute, so a second test sharing MockMvc's default remote address would
 * start with the budget already spent.</p>
 */
@SpringBootTest(properties = {
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false",
        "app.rate-limit.recovery-per-minute=2"
})
@AutoConfigureMockMvc
class RecoveryRateLimitTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService auth;

    @Test
    void theRecoveryEndpointsAreLimitedPerCaller() throws Exception {
        when(auth.requestPasswordReset(anyString())).thenReturn(null);

        String body = "{\"identity\":\"citizen@example.com\"}";
        for (int request = 1; request <= 2; request++) {
            mockMvc.perform(post("/api/auth/password/forgot").contentType("application/json").content(body))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(post("/api/auth/password/forgot").contentType("application/json").content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.message")
                        .value(org.hamcrest.Matchers.containsString("Too many password-recovery attempts")));
    }
}
