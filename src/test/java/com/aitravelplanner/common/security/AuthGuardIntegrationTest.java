package com.aitravelplanner.common.security;

import com.aitravelplanner.common.web.CorrelationIdFilter;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.support.WhoAmITestController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-002 · AC-BE-01.3 · FR-T002-4, FR-T002-6. */
@WebLayerTest
@ExtendWith(OutputCaptureExtension.class)
class AuthGuardIntegrationTest {

    private static final String WHOAMI = WhoAmITestController.BASE + "/whoami";

    @Autowired
    MockMvc mvc;

    @Test
    void missingAuthorizationHeader_returns401TokenMissing() throws Exception {
        mvc.perform(get(WHOAMI))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"))
                .andExpect(jsonPath("$.error.messageVi").value("Vui lòng đăng nhập."))
                .andExpect(jsonPath("$.error.details.correlationId").isNotEmpty());
    }

    @Test
    void nonBearerScheme_isTreatedAsMissing() throws Exception {
        mvc.perform(get(WHOAMI).header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
    }

    @Test
    void emptyBearer_isTreatedAsMissing() throws Exception {
        mvc.perform(get(WHOAMI).header(HttpHeaders.AUTHORIZATION, "Bearer   "))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
    }

    @Test
    void expiredToken_returns401TokenExpired() throws Exception {
        mvc.perform(get(WHOAMI).header(HttpHeaders.AUTHORIZATION, bearer(MockIdentityProvider.TOKEN_EXPIRED)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_EXPIRED"));
    }

    @Test
    void unknownToken_returns401TokenInvalid() throws Exception {
        mvc.perform(get(WHOAMI).header(HttpHeaders.AUTHORIZATION, bearer("mock:unknown")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_INVALID"));
        mvc.perform(get(WHOAMI).header(HttpHeaders.AUTHORIZATION, bearer("not-a-jwt")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_INVALID"));
    }

    @Test
    void validEmailPasswordToken_exposesIdentityToController() throws Exception {
        mvc.perform(get(WHOAMI).header(HttpHeaders.AUTHORIZATION, bearer(MockIdentityProvider.TOKEN_USER_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.subject").value("mock-user-a"))
                .andExpect(jsonPath("$.data.emailVerified").value(true))
                .andExpect(jsonPath("$.data.signInMethod").value("email_password"));
    }

    @Test
    void validGoogleToken_mapsSignInMethodGoogle() throws Exception {
        mvc.perform(get(WHOAMI).header(HttpHeaders.AUTHORIZATION, bearer(MockIdentityProvider.TOKEN_GOOGLE_NEW)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.signInMethod").value("google"));
    }

    @Test
    void errorBodyCorrelationId_matchesResponseHeader() throws Exception {
        MvcResult result = mvc.perform(get(WHOAMI)).andExpect(status().isUnauthorized()).andReturn();
        String header = result.getResponse().getHeader(CorrelationIdFilter.HEADER);
        assertThat(header).startsWith("c-");
        assertThat(result.getResponse().getContentAsString()).contains("\"correlationId\":\"" + header + "\"");
    }

    @Test
    void tokensAreNeverWrittenToLogs(CapturedOutput output) throws Exception {
        mvc.perform(get(WHOAMI).header(HttpHeaders.AUTHORIZATION, bearer(MockIdentityProvider.TOKEN_USER_A)));
        mvc.perform(get(WHOAMI).header(HttpHeaders.AUTHORIZATION, bearer("mock:unknown")));
        assertThat(output.getAll())
                .doesNotContain("Bearer ")
                .doesNotContain(MockIdentityProvider.TOKEN_USER_A)
                .doesNotContain("user-a@example.com");
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
