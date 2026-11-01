package com.aitravelplanner.account.api;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.support.CurrentAccountTestController;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-003 · AC-BE-01.2 · AC-BE-01.5 (R-03: mã tài khoản chỉ lấy từ token). */
@WebLayerTest
class RegisteredAccountInterceptorIT {

    @Autowired
    MockMvc mvc;

    @Test
    void registeredUser_getsOwnAccountFromToken_queryParamIgnored() throws Exception {
        mvc.perform(get(CurrentAccountTestController.PATH)
                        .param("accountId", MockAccountSeeder.USER_B_ID.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(MockAccountSeeder.USER_A_ID.toString()));
    }

    @Test
    void secondUser_getsSecondAccount() throws Exception {
        mvc.perform(get(CurrentAccountTestController.PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(MockAccountSeeder.USER_B_ID.toString()));
    }

    @Test
    void unregisteredUser_gets403() throws Exception {
        mvc.perform(get(CurrentAccountTestController.PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_GOOGLE_NEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }

    @Test
    void noToken_stillGets401FromTokenGuard() throws Exception {
        mvc.perform(get(CurrentAccountTestController.PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
    }
}
