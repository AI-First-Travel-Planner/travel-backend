package com.aitravelplanner.account.api;

import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static com.aitravelplanner.account.api.AccountApiTestSupport.CONSENT_OK;
import static com.aitravelplanner.account.api.AccountApiTestSupport.getMe;
import static com.aitravelplanner.account.api.AccountApiTestSupport.postMe;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-003 · FR-BE-03 (AC-BE-03.1, 03.2, 03.4, 03.5, 03.7) · FR-BE-01 (AC-BE-01.1, 01.2). */
@WebLayerTest
@ExtendWith(OutputCaptureExtension.class)
class CreateAccountIT {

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
    void googleFirstSignIn_fullFlow() throws Exception {
        mvc.perform(getMe(TOKEN_GOOGLE_NEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));

        String id = com.jayway.jsonpath.JsonPath.read(
                mvc.perform(postMe(TOKEN_GOOGLE_NEW, CONSENT_OK))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.success").value(true))
                        .andExpect(jsonPath("$.data.email").value("google-new@example.com"))
                        .andExpect(jsonPath("$.data.signInMethods[0]").value("google"))
                        .andExpect(jsonPath("$.data.signInMethods.length()").value(1))
                        .andExpect(jsonPath("$.data.emailVerification").value("not_required"))
                        .andExpect(jsonPath("$.data.consent.termsVersion").value("mock-1"))
                        .andExpect(jsonPath("$.data.consent.acceptedAt").isNotEmpty())
                        .andExpect(jsonPath("$.data.createdAt").isNotEmpty())
                        .andReturn().getResponse().getContentAsString(),
                "$.data.id");

        assertThat(id).matches("[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
        Integer consents = jdbc.queryForObject("SELECT count(*) FROM consent WHERE account_id = ?::uuid",
                Integer.class, id);
        assertThat(consents).isEqualTo(1);

        mvc.perform(getMe(TOKEN_GOOGLE_NEW))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id));
    }

    @Test
    void consentNotAccepted_returns422AndCreatesNothing() throws Exception {
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, "{\"consent\":{\"accepted\":false,\"termsVersion\":\"mock-1\"}}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_CONSENT_REQUIRED"));
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, "{\"consent\":{\"termsVersion\":\"mock-1\"}}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_CONSENT_REQUIRED"));
        assertThat(TestData.countAccounts(jdbc, TestData.GOOGLE_NEW_SUB)).isZero();
    }

    @Test
    void outdatedTermsVersion_returns409() throws Exception {
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, "{\"consent\":{\"accepted\":true,\"termsVersion\":\"old\"}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_TERMS_VERSION_OUTDATED"));
        assertThat(TestData.countAccounts(jdbc, TestData.GOOGLE_NEW_SUB)).isZero();
    }

    @Test
    void missingConsentObject_returns422WithFieldError() throws Exception {
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, "{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("consent"));
    }

    @Test
    void blankTermsVersion_returns422AtField() throws Exception {
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, "{\"consent\":{\"accepted\":true,\"termsVersion\":\"\"}}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("consent.termsVersion"));
    }

    @Test
    void creatingAccount_doesNotLogPii(CapturedOutput output) throws Exception {
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, CONSENT_OK)).andExpect(status().isCreated());
        assertThat(output.getAll())
                .doesNotContain("google-new@example.com")
                .doesNotContain(TestData.GOOGLE_NEW_SUB)
                .doesNotContain(TOKEN_GOOGLE_NEW);
    }

    /** AC-BE-03.7: bảng account không có cột nào chứa mật khẩu. */
    @Test
    void accountTable_hasNoPasswordColumn() {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_name IN ('account', 'consent') AND column_name ILIKE '%pass%'", Integer.class);
        assertThat(n).isZero();
    }
}
