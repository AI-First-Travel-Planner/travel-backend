package com.aitravelplanner.account.api;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Timestamp;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-004 · FR-BE-07 (AC-BE-07.1 → 07.6) · R-03. */
@WebLayerTest
class TravelProfileIT {

    private static final String FULL = "{\"age\":29,\"interests\":[\"food\",\"beach\"],\"travelStyle\":\"balanced\","
            + "\"usualBudgetVnd\":8000000,\"preferredTransport\":\"motorbike\"}";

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
    void neverSaved_returnsAllNullFields() throws Exception {
        mvc.perform(getProfile(TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.age").isEmpty())
                .andExpect(jsonPath("$.data.interests").isEmpty())
                .andExpect(jsonPath("$.data.travelStyle").isEmpty())
                .andExpect(jsonPath("$.data.usualBudgetVnd").isEmpty())
                .andExpect(jsonPath("$.data.preferredTransport").isEmpty())
                .andExpect(jsonPath("$.data.updatedAt").isEmpty())
                // Khoá có mặt với giá trị null, không bị bỏ khỏi JSON.
                .andExpect(jsonPath("$.data", org.hamcrest.Matchers.aMapWithSize(6)));
    }

    @Test
    void put_thenGet_returnsSavedValues() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A, FULL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.age").value(29))
                .andExpect(jsonPath("$.data.updatedAt").isNotEmpty());

        mvc.perform(getProfile(TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.age").value(29))
                .andExpect(jsonPath("$.data.interests", containsInAnyOrder("food", "beach")))
                .andExpect(jsonPath("$.data.travelStyle").value("balanced"))
                .andExpect(jsonPath("$.data.usualBudgetVnd").value(8000000))
                .andExpect(jsonPath("$.data.preferredTransport").value("motorbike"))
                .andExpect(jsonPath("$.data.updatedAt").isNotEmpty());
    }

    @Test
    void put_replacesWholeProfile_missingOrNullFieldsBecomeEmpty() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A, FULL)).andExpect(status().isOk());

        mvc.perform(putProfile(TOKEN_USER_A, "{\"age\":30,\"travelStyle\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.age").value(30))
                .andExpect(jsonPath("$.data.interests").isEmpty())
                .andExpect(jsonPath("$.data.travelStyle").isEmpty())
                .andExpect(jsonPath("$.data.usualBudgetVnd").isEmpty())
                .andExpect(jsonPath("$.data.preferredTransport").isEmpty());

        mvc.perform(getProfile(TOKEN_USER_A))
                .andExpect(jsonPath("$.data.interests").isEmpty())
                .andExpect(jsonPath("$.data.usualBudgetVnd").isEmpty());
    }

    @Test
    void invalidProfile_returns422WithFieldErrors_andKeepsOldProfile() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A, FULL)).andExpect(status().isOk());

        mvc.perform(putProfile(TOKEN_USER_A,
                        "{\"usualBudgetVnd\":0,\"interests\":[],\"travelStyle\":\"luxury\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_PROFILE_INVALID"))
                .andExpect(jsonPath("$.error.messageVi").value("Hồ sơ có trường chưa hợp lệ."))
                .andExpect(jsonPath("$.error.details.correlationId").isNotEmpty())
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field",
                        containsInAnyOrder("usualBudgetVnd", "interests", "travelStyle")))
                .andExpect(jsonPath("$.error.details.fieldErrors[*].code", containsInAnyOrder(
                        "ACCOUNT_PROFILE_BUDGET_NOT_POSITIVE",
                        "ACCOUNT_PROFILE_LIST_EMPTY",
                        "ACCOUNT_PROFILE_ENUM_INVALID")));

        mvc.perform(getProfile(TOKEN_USER_A))
                .andExpect(jsonPath("$.data.usualBudgetVnd").value(8000000))
                .andExpect(jsonPath("$.data.travelStyle").value("balanced"));
    }

    @Test
    void ageOutOfRange_returnsAgeFieldError() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A, "{\"age\":17}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("age"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("ACCOUNT_PROFILE_AGE_OUT_OF_RANGE"));
    }

    @Test
    void wrongJsonType_returns400() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A, "{\"age\":\"abc\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
    }

    /** BUG-001: Jackson không được tự ép số thực ⇒ số nguyên, số/boolean ⇒ chuỗi; hồ sơ cũ giữ nguyên. */
    @Test
    void wrongJsonType_coercibleScalars_return400_andKeepOldProfile() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A, FULL)).andExpect(status().isOk());

        for (String body : new String[]{
                "{\"usualBudgetVnd\":10.5}",
                "{\"age\":29.7}",
                "{\"age\":\"29\"}",
                "{\"travelStyle\":1}",
                "{\"preferredTransport\":true}",
                "{\"interests\":[1]}"}) {
            mvc.perform(putProfile(TOKEN_USER_A, body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
        }

        mvc.perform(getProfile(TOKEN_USER_A))
                .andExpect(jsonPath("$.data.age").value(29))
                .andExpect(jsonPath("$.data.usualBudgetVnd").value(8000000))
                .andExpect(jsonPath("$.data.travelStyle").value("balanced"));
    }

    @Test
    void userB_cannotSeeUserAProfile() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A, FULL)).andExpect(status().isOk());

        mvc.perform(getProfile(TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.age").isEmpty())
                .andExpect(jsonPath("$.data.updatedAt").isEmpty());

        Integer rowsForB = jdbc.queryForObject("SELECT count(*) FROM travel_profile WHERE account_id = ?",
                Integer.class, MockAccountSeeder.USER_B_ID);
        assertThat(rowsForB).isZero();
    }

    @Test
    void savingProfile_doesNotChangeAccountRow() throws Exception {
        Timestamp before = accountUpdatedAt();
        mvc.perform(putProfile(TOKEN_USER_A, FULL)).andExpect(status().isOk());
        assertThat(accountUpdatedAt()).isEqualTo(before);
    }

    @Test
    void unregisteredUser_gets403() throws Exception {
        mvc.perform(getProfile(TOKEN_GOOGLE_NEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
        mvc.perform(putProfile(TOKEN_GOOGLE_NEW, FULL)).andExpect(status().isForbidden());
    }

    @Test
    void noToken_gets401() throws Exception {
        mvc.perform(get(ApiPaths.ACCOUNT_TRAVEL_PROFILE))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
    }

    private Timestamp accountUpdatedAt() {
        return jdbc.queryForObject("SELECT updated_at FROM account WHERE id = ?", Timestamp.class,
                MockAccountSeeder.USER_A_ID);
    }

    private static MockHttpServletRequestBuilder getProfile(String token) {
        return get(ApiPaths.ACCOUNT_TRAVEL_PROFILE).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static MockHttpServletRequestBuilder putProfile(String token, String body) {
        return put(ApiPaths.ACCOUNT_TRAVEL_PROFILE)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }
}
