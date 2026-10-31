package com.aitravelplanner.account.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-003 · FR-BE-02 · AC-BE-02.1. */
@WebLayerTest
class LegalControllerIT {

    @Autowired
    MockMvc mvc;

    @Test
    void withoutToken_returnsCurrentTerms() throws Exception {
        mvc.perform(get(ApiPaths.ACCOUNT_LEGAL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.termsVersion").value("mock-1"))
                .andExpect(jsonPath("$.data.termsUrl").value(startsWith("https://")))
                .andExpect(jsonPath("$.data.privacyPolicyUrl").value(startsWith("https://")));
    }

    /** Endpoint công khai: token của người chưa có tài khoản không bị 403. */
    @Test
    void withUnregisteredToken_isNotBlocked() throws Exception {
        mvc.perform(get(ApiPaths.ACCOUNT_LEGAL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + MockIdentityProvider.TOKEN_GOOGLE_NEW))
                .andExpect(status().isOk());
    }
}
