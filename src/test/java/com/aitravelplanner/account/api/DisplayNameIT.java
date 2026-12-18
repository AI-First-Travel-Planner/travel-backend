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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.aitravelplanner.account.api.AccountApiTestSupport.getMe;
import static com.aitravelplanner.account.api.AccountApiTestSupport.postMe;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_EMAIL_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NO_NAME;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-067 TC-01 → TC-09 — tên hiển thị của tài khoản ({@code account-api.md} v1.2, {@code community-api.md} v0.1.3). */
@WebLayerTest
class DisplayNameIT {

    static final String CONSENT = "\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}";
    static final String GOOGLE_NO_NAME_SUB = "mock-google-no-name";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_profile WHERE account_id <> ?", MockAccountSeeder.USER_B_ID);
        TestData.reset(jdbc);
    }

    static String createBody(String displayNameJson) {
        return displayNameJson == null ? "{" + CONSENT + "}" : "{\"displayName\":" + displayNameJson + "," + CONSENT + "}";
    }

    static MockHttpServletRequestBuilder patchMe(String token, String body) {
        return patch(ApiPaths.ACCOUNT_ME)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    ResultActions expectDisplayNameError(ResultActions r) throws Exception {
        return r.andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("displayName"));
    }

    String storedName(java.util.UUID id) {
        return jdbc.queryForObject("SELECT display_name FROM account WHERE id = ?", String.class, id);
    }

    // TC-01
    @Test
    void emailSignUp_withName_storesStrippedName() throws Exception {
        mvc.perform(postMe(TOKEN_EMAIL_NEW, createBody("\"  An  \"")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.displayName").value("An"));
        mvc.perform(getMe(TOKEN_EMAIL_NEW))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("An"));
    }

    // TC-02
    @Test
    void emailSignUp_missingBlankOrTooLongName_422_noAccount() throws Exception {
        for (String name : new String[] {null, "null", "\"   \"", "\"" + "x".repeat(51) + "\"", "7"}) {
            expectDisplayNameError(mvc.perform(postMe(TOKEN_EMAIL_NEW, createBody(name))));
        }
        assertThat(TestData.countAccounts(jdbc, TestData.EMAIL_NEW_SUB)).isZero();
    }

    // TC-03
    @Test
    void googleSignUp_withoutName_usesTokenName_withName_usesBody() throws Exception {
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, createBody(null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.displayName").value("Google New"));
        TestData.reset(jdbc);
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, createBody("\"Khác\"")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.displayName").value("Khác"));
    }

    // TC-04
    @Test
    void googleSignUp_tokenWithoutName_requiresBodyName() throws Exception {
        expectDisplayNameError(mvc.perform(postMe(TOKEN_GOOGLE_NO_NAME, createBody(null))));
        assertThat(TestData.countAccounts(jdbc, GOOGLE_NO_NAME_SUB)).isZero();
        mvc.perform(postMe(TOKEN_GOOGLE_NO_NAME, createBody("\"Người Mới\"")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.displayName").value("Người Mới"));
    }

    // TC-05 · FR-T067-6
    @Test
    void existingAccount_postAgainOrGetMe_keepsName() throws Exception {
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, createBody(null))).andExpect(status().isCreated());
        mvc.perform(patchMe(TOKEN_GOOGLE_NEW, "{\"displayName\":\"Đã đổi\"}")).andExpect(status().isOk());
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, createBody(null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Đã đổi"));
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, createBody("\"Bỏ qua\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Đã đổi"));
        mvc.perform(getMe(TOKEN_GOOGLE_NEW))
                .andExpect(jsonPath("$.data.displayName").value("Đã đổi"));
        // Email đã có tài khoản: gọi lại không tên vẫn 200
        mvc.perform(postMe(TOKEN_USER_A, createBody(null))).andExpect(status().isOk());
    }

    // TC-06
    @Test
    void patchMe_validName_200_invalid_422() throws Exception {
        mvc.perform(patchMe(TOKEN_USER_A, "{\"displayName\":\"  Tên mới \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(MockAccountSeeder.USER_A_ID.toString()))
                .andExpect(jsonPath("$.data.displayName").value("Tên mới"));
        assertThat(storedName(MockAccountSeeder.USER_A_ID)).isEqualTo("Tên mới");
        for (String body : new String[] {"{}", "{\"displayName\":null}", "{\"displayName\":5}",
                "{\"displayName\":\"" + "x".repeat(51) + "\"}", "{\"displayName\":\"  \"}"}) {
            expectDisplayNameError(mvc.perform(patchMe(TOKEN_USER_A, body)));
        }
        assertThat(storedName(MockAccountSeeder.USER_A_ID)).isEqualTo("Tên mới");
    }

    @Test
    void patchMe_unregisteredOrUnauthenticated_rejected() throws Exception {
        mvc.perform(patchMe(TOKEN_GOOGLE_NO_NAME, "{\"displayName\":\"A\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
        mvc.perform(patch(ApiPaths.ACCOUNT_ME).contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"A\"}"))
                .andExpect(status().isUnauthorized());
    }

    // TC-07
    @Test
    void patchMe_nameShownInCommunityProfile_evenWithoutCommunityRow() throws Exception {
        mvc.perform(patchMe(TOKEN_USER_A, "{\"displayName\":\"Tên mới\"}")).andExpect(status().isOk());
        mvc.perform(get(ApiPaths.COMMUNITY_ME_PROFILE).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Tên mới"))
                .andExpect(jsonPath("$.data.username").isEmpty());
    }

    // TC-08
    @Test
    void communityPut_writesAccountName() throws Exception {
        mvc.perform(put(ApiPaths.COMMUNITY_ME_PROFILE).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Bình\",\"username\":\"mock_user_2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Bình"));
        mvc.perform(getMe(TOKEN_USER_B))
                .andExpect(jsonPath("$.data.displayName").value("Bình"));
        assertThat(storedName(MockAccountSeeder.USER_B_ID)).isEqualTo("Bình");
    }

    // TC-13: câu chép tên của V33 (chạy lại trên dữ liệu dựng tay)
    @Test
    void v33_copiesCommunityNameToAccount() throws Exception {
        jdbc.update("INSERT INTO community_profile (account_id, display_name, username, profile_visibility, created_at, "
                + "updated_at) VALUES (?, '  Tên Cũ  ', 'ten_cu', 'private', now(), now())", MockAccountSeeder.USER_A_ID);
        String sql = new String(getClass().getResourceAsStream("/db/migration/V33__account_display_name.sql")
                .readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        String update = sql.substring(sql.indexOf("UPDATE account"), sql.indexOf(';', sql.indexOf("UPDATE account")));
        jdbc.update(update);
        assertThat(storedName(MockAccountSeeder.USER_A_ID)).isEqualTo("Tên Cũ");
    }

    @Test
    void patchMe_withoutBody_422() throws Exception {
        expectDisplayNameError(mvc.perform(patch(ApiPaths.ACCOUNT_ME)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A)));
    }

    // TC-09
    @Test
    void seededAccounts_haveSampleNames() throws Exception {
        mvc.perform(getMe(TOKEN_USER_B)).andExpect(jsonPath("$.data.displayName").value("Mock User 2"));
        mvc.perform(getMe(TOKEN_USER_A))
                .andExpect(jsonPath("$.data.displayName").isEmpty())
                .andExpect(jsonPath("$.data.displayName").hasJsonPath());
    }
}
