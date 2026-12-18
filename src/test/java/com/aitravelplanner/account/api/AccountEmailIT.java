package com.aitravelplanner.account.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.identity.AccountEmailSender;
import com.aitravelplanner.integrations.identity.EmailSendFailedException;
import com.aitravelplanner.integrations.identity.MockAccountEmailSender;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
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

import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.account.api.AccountApiTestSupport.CONSENT_OK;
import static com.aitravelplanner.account.api.AccountApiTestSupport.CONSENT_WITH_NAME;
import static com.aitravelplanner.account.api.AccountApiTestSupport.postMe;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-034 §10 TC-01 → TC-14 — gửi thư xác minh, đặt lại mật khẩu ({@code account-api.md} v0.3 §2.2, §2.4, §2.5). */
@WebLayerTest
class AccountEmailIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    AccountEmailSender sender;

    MockAccountEmailSender mockSender() {
        return (MockAccountEmailSender) sender;
    }

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
        mockSender().reset();
    }

    static MockHttpServletRequestBuilder resetRequest(String key, String body) {
        MockHttpServletRequestBuilder b = post(ApiPaths.ACCOUNT_PASSWORD_RESET_REQUESTS)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        return key == null ? b : b.header(IdempotencyInterceptor.HEADER, key);
    }

    static MockHttpServletRequestBuilder resetRequest(String body) {
        return resetRequest(UUID.randomUUID().toString(), body);
    }

    static String emailBody(String email) {
        return "{\"email\":\"" + email + "\"}";
    }

    static MockHttpServletRequestBuilder resend(String token, String key) {
        return post(ApiPaths.ACCOUNT_EMAIL_VERIFICATION)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}");
    }

    static MockHttpServletRequestBuilder resend(String token) {
        return resend(token, UUID.randomUUID().toString());
    }

    // --- §2.5 đặt lại mật khẩu ---

    @Test
    void tc01_reset_verifiedPasswordAccount_sendsOnce() throws Exception {
        mvc.perform(resetRequest(emailBody("user-a@example.com")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accepted").value(true));

        assertThat(mockSender().sent()).containsExactly(
                new MockAccountEmailSender.Sent(MockAccountEmailSender.Kind.PASSWORD_RESET, "user-a@example.com"));
    }

    @Test
    void tc02_reset_unknownEmail_409NotFound() throws Exception {
        mvc.perform(resetRequest(emailBody("nobody@example.com")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_PASSWORD_RESET_NOT_AVAILABLE"))
                .andExpect(jsonPath("$.error.details.reason").value("not_found"));
        assertThat(mockSender().sent()).isEmpty();
    }

    @Test
    void tc03_reset_googleOnly_409GoogleOnly() throws Exception {
        mvc.perform(postMe(MockIdentityProvider.TOKEN_GOOGLE_NEW, CONSENT_OK)).andExpect(status().isCreated());

        mvc.perform(resetRequest(emailBody("google-new@example.com")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_PASSWORD_RESET_NOT_AVAILABLE"))
                .andExpect(jsonPath("$.error.details.reason").value("google_only"));
        assertThat(mockSender().sent()).isEmpty();
    }

    @Test
    void tc04_reset_unverified_409EmailUnverified() throws Exception {
        mvc.perform(resetRequest(emailBody("user-unverified@example.com")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_PASSWORD_RESET_NOT_AVAILABLE"))
                .andExpect(jsonPath("$.error.details.reason").value("email_unverified"));
        assertThat(mockSender().sent()).isEmpty();
    }

    @Test
    void tc05_reset_differentCase_matches() throws Exception {
        mvc.perform(resetRequest(emailBody("User-A@Example.COM")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.accepted").value(true));
        assertThat(mockSender().sent()).hasSize(1);
    }

    @Test
    void tc06_reset_invalidEmail_422() throws Exception {
        for (String body : List.of(emailBody("not-an-email"), "{}", emailBody(""),
                emailBody("a".repeat(243) + "@example.com"))) {
            mvc.perform(resetRequest(body))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("ACCOUNT_EMAIL_INVALID"));
        }
        assertThat(mockSender().sent()).isEmpty();
    }

    @Test
    void tc07_reset_sameKeyTwice_sendsOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        String first = mvc.perform(resetRequest(key, emailBody("user-a@example.com")))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String second = mvc.perform(resetRequest(key, emailBody("user-a@example.com")))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        assertThat(mockSender().sent()).hasSize(1);
    }

    @Test
    void tc08_reset_isPublic() throws Exception {
        mvc.perform(resetRequest(emailBody("user-a@example.com")))
                .andExpect(status().isAccepted());
        mvc.perform(resetRequest(null, emailBody("user-a@example.com")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_IDEMPOTENCY_KEY_REQUIRED"));
    }

    // --- §2.4 gửi lại thư xác minh ---

    @Test
    void tc09_resend_unverified_202WithSentAt() throws Exception {
        mvc.perform(resend(MockIdentityProvider.TOKEN_USER_UNVERIFIED))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.sentAt").isString());

        assertThat(mockSender().sent()).containsExactly(new MockAccountEmailSender.Sent(
                MockAccountEmailSender.Kind.VERIFY_EMAIL, MockIdentityProvider.TOKEN_USER_UNVERIFIED));
    }

    @Test
    void tc10_resend_alreadyVerified_409() throws Exception {
        mvc.perform(resend(MockIdentityProvider.TOKEN_USER_A))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_EMAIL_ALREADY_VERIFIED"));
        assertThat(mockSender().sent()).isEmpty();
    }

    @Test
    void tc11_resend_google_409NotRequired() throws Exception {
        mvc.perform(postMe(MockIdentityProvider.TOKEN_GOOGLE_NEW, CONSENT_OK)).andExpect(status().isCreated());

        mvc.perform(resend(MockIdentityProvider.TOKEN_GOOGLE_NEW))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_EMAIL_VERIFICATION_NOT_REQUIRED"));
        assertThat(mockSender().sent()).isEmpty();
    }

    @Test
    void tc12_resend_mailDown_503() throws Exception {
        mvc.perform(resend(MockIdentityProvider.TOKEN_MAIL_DOWN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_EMAIL_SEND_FAILED"));
    }

    // --- §2.2 gửi sau khi tạo tài khoản ---

    @Test
    void tc13_createEmailAccount_sendsVerificationOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        mvc.perform(postMe(MockIdentityProvider.TOKEN_EMAIL_NEW, key, CONSENT_WITH_NAME))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.emailVerification").value("unverified"));
        mvc.perform(postMe(MockIdentityProvider.TOKEN_EMAIL_NEW, key, CONSENT_WITH_NAME))
                .andExpect(status().isCreated());

        assertThat(mockSender().sent()).containsExactly(new MockAccountEmailSender.Sent(
                MockAccountEmailSender.Kind.VERIFY_EMAIL, MockIdentityProvider.TOKEN_EMAIL_NEW));
    }

    @Test
    void tc14_createEmailAccount_sendFails_stillCreated() throws Exception {
        mockSender().failNextWith(new EmailSendFailedException("mock send failure"));

        mvc.perform(postMe(MockIdentityProvider.TOKEN_EMAIL_NEW, CONSENT_WITH_NAME))
                .andExpect(status().isCreated());
        assertThat(TestData.countAccounts(jdbc, TestData.EMAIL_NEW_SUB)).isEqualTo(1);
    }

    @Test
    void createGoogleAccount_sendsNothing() throws Exception {
        mvc.perform(postMe(MockIdentityProvider.TOKEN_GOOGLE_NEW, CONSENT_OK)).andExpect(status().isCreated());
        assertThat(mockSender().sent()).isEmpty();
    }
}
