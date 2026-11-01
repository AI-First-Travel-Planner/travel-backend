package com.aitravelplanner.account.api;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static com.aitravelplanner.account.api.AccountApiTestSupport.getMe;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_UNVERIFIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-003 · FR-T003-4: {@code GET /me} đồng bộ trạng thái từ token (account-api §2.10, AC-F04.5). */
@WebLayerTest
class MeSyncIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    @Test
    void tokenSaysVerified_unverifiedAccountBecomesVerified() throws Exception {
        jdbc.update("UPDATE account SET email_verification = 'unverified' WHERE id = ?", MockAccountSeeder.USER_A_ID);

        mvc.perform(getMe(TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.emailVerification").value("verified"));

        String stored = jdbc.queryForObject("SELECT email_verification FROM account WHERE id = ?", String.class,
                MockAccountSeeder.USER_A_ID);
        assertThat(stored).isEqualTo("verified");
    }

    @Test
    void tokenSaysUnverified_staysUnverified() throws Exception {
        mvc.perform(getMe(TOKEN_USER_UNVERIFIED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.emailVerification").value("unverified"));
    }

    @Test
    void newSignInMethod_isAddedToAccount() throws Exception {
        jdbc.update("UPDATE account SET sign_in_methods = ARRAY['google']::varchar(32)[] WHERE id = ?",
                MockAccountSeeder.USER_A_ID);

        mvc.perform(getMe(TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.signInMethods", containsInAnyOrder("google", "email_password")));
    }

    @Test
    void seededAccount_hasContractFixedId() throws Exception {
        mvc.perform(getMe(TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(MockAccountSeeder.USER_A_ID.toString()))
                .andExpect(jsonPath("$.data.signInMethods", containsInAnyOrder("email_password")));
    }
}
