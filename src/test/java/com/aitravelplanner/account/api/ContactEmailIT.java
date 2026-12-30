package com.aitravelplanner.account.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.identity.AccountEmailSender;
import com.aitravelplanner.integrations.identity.ContactVerificationSender;
import com.aitravelplanner.integrations.identity.EmailRateLimitedException;
import com.aitravelplanner.integrations.identity.EmailSendFailedException;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.MockAccountEmailSender;
import com.aitravelplanner.integrations.identity.MockContactVerificationSender;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-045 §10 TC-01 → TC-18 ({@code tcNN_}) và TASK-185 §10 TC-01 → TC-10 ({@code t185_tcNN_}) — email liên hệ của tài
 * khoản số điện thoại ({@code account-api.md} v1.3 §2.14, §2.15).
 */
@WebLayerTest
@ExtendWith(OutputCaptureExtension.class)
class ContactEmailIT {

    static final String USER = MockIdentityProvider.TOKEN_PHONE_USER_SESSION;
    static final String INTERNAL = "84900000002@phone.invalid";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    IdentityProvider identityProvider;

    @Autowired
    AccountEmailSender sender;

    @Autowired
    ContactVerificationSender contactSender;

    MockIdentityProvider idp() {
        return (MockIdentityProvider) identityProvider;
    }

    MockAccountEmailSender mails() {
        return (MockAccountEmailSender) sender;
    }

    @BeforeEach
    @AfterEach
    void reset() {
        jdbc.execute("DROP TRIGGER IF EXISTS tg_fail_contact_email ON account");
        ((MockContactVerificationSender) contactSender).reset();
        TestData.reset(jdbc);
        idp().resetPhone();
        mails().reset();
    }

    static MockHttpServletRequestBuilder putContact(String token, String body) {
        return put(ApiPaths.ACCOUNT_CONTACT_EMAIL)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    static MockHttpServletRequestBuilder putEmail(String token, String email) {
        return putContact(token, "{\"email\":\"" + email + "\"}");
    }

    static MockHttpServletRequestBuilder deleteContact(String token) {
        return delete(ApiPaths.ACCOUNT_CONTACT_EMAIL).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    static MockHttpServletRequestBuilder resend(String token, String key) {
        return post(ApiPaths.ACCOUNT_CONTACT_EMAIL_VERIFICATION)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}");
    }

    static MockHttpServletRequestBuilder resend(String token) {
        return resend(token, UUID.randomUUID().toString());
    }

    static MockHttpServletRequestBuilder getMe(String token) {
        return get(ApiPaths.ACCOUNT_ME).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    long verifyMails() {
        return mails().sent().stream().filter(s -> s.kind() == MockAccountEmailSender.Kind.VERIFY_EMAIL).count();
    }

    String contactColumn() {
        return jdbc.queryForObject("SELECT contact_email FROM account WHERE firebase_uid = ?", String.class,
                MockIdentityProvider.PHONE_USER_SUB);
    }

    void addContact() throws Exception {
        mvc.perform(putEmail(USER, "an@example.com")).andExpect(status().isOk());
    }

    @Test
    void tc01_put_phoneAccount_savesUnverified_changesIdpEmail_sendsVerification() throws Exception {
        mvc.perform(putEmail(USER, "an@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account.contactEmail").value("an@example.com"))
                .andExpect(jsonPath("$.data.account.contactEmailVerification").value("unverified"))
                .andExpect(jsonPath("$.data.account.emailVerification").value("not_required"))
                .andExpect(jsonPath("$.data.account.phoneNumber").value("+84900000002"));
        assertThat(idp().emailOf(MockIdentityProvider.PHONE_USER_SUB)).isEqualTo("an@example.com");
        assertThat(mails().sent()).containsExactly(
                new MockAccountEmailSender.Sent(MockAccountEmailSender.Kind.VERIFY_EMAIL, MockIdentityProvider.CUSTOM_TOKEN));
    }

    @Test
    void tc02_put_sameEmailDifferentCase_noIdpCall_noMail() throws Exception {
        addContact();
        int updates = idp().emailUpdateCount();
        mvc.perform(putEmail(USER, "AN@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account.contactEmail").value("an@example.com"));
        assertThat(idp().emailUpdateCount()).isEqualTo(updates);
        assertThat(verifyMails()).isEqualTo(1);
    }

    @Test
    void tc03_put_otherEmail_unverifiedAgain_sendsAgain() throws Exception {
        addContact();
        idp().markVerifiedAtIdp(MockIdentityProvider.PHONE_USER_SUB);
        mvc.perform(getMe(USER)).andExpect(jsonPath("$.data.contactEmailVerification").value("verified"));
        mvc.perform(putEmail(USER, "b@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account.contactEmail").value("b@example.com"))
                .andExpect(jsonPath("$.data.account.contactEmailVerification").value("unverified"));
        assertThat(idp().emailOf(MockIdentityProvider.PHONE_USER_SUB)).isEqualTo("b@example.com");
        assertThat(idp().isEmailVerified(MockIdentityProvider.PHONE_USER_SUB)).isFalse();
        assertThat(verifyMails()).isEqualTo(2);
    }

    @Test
    void tc04_put_takenAtIdp_409_unchanged() throws Exception {
        mvc.perform(putEmail(USER, "taken@example.com"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_CONTACT_EMAIL_IN_USE"));
        assertThat(contactColumn()).isNull();
        assertThat(idp().emailOf(MockIdentityProvider.PHONE_USER_SUB)).isEqualTo(INTERNAL);
        assertThat(verifyMails()).isZero();
    }

    @Test
    void tc05_put_emailOfOtherAccount_409_noIdpCall() throws Exception {
        mvc.perform(putEmail(USER, "User-A@Example.com"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_CONTACT_EMAIL_IN_USE"));
        assertThat(idp().emailUpdateCount()).isZero();
        assertThat(contactColumn()).isNull();
    }

    @Test
    void tc06_put_invalidEmail_422() throws Exception {
        for (String body : new String[]{"{\"email\":\"abc\"}", "{\"email\":\"" + "a".repeat(243) + "@example.com\"}",
                "{\"email\":\"x@phone.invalid\"}", "{}", "{\"email\":\"\"}"}) {
            mvc.perform(putContact(USER, body))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("ACCOUNT_EMAIL_INVALID"));
        }
        assertThat(idp().emailUpdateCount()).isZero();
    }

    @Test
    void tc07_put_idpFails_503_unchanged() throws Exception {
        idp().failNextEmailUpdate(1);
        mvc.perform(putEmail(USER, "an@example.com"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("COMMON_SERVICE_UNAVAILABLE"));
        assertThat(contactColumn()).isNull();
        assertThat(idp().emailOf(MockIdentityProvider.PHONE_USER_SUB)).isEqualTo(INTERNAL);
    }

    @Test
    void tc08_put_mailFailsOrRateLimited_emailKept() throws Exception {
        mails().failNextWith(new EmailSendFailedException("mock"));
        mvc.perform(putEmail(USER, "an@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verificationEmailSent").value(false));
        mvc.perform(getMe(USER)).andExpect(jsonPath("$.data.contactEmail").value("an@example.com"));

        mails().failNextWith(new EmailRateLimitedException("mock"));
        mvc.perform(putEmail(USER, "b@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verificationEmailSent").value(false));
        mvc.perform(getMe(USER)).andExpect(jsonPath("$.data.contactEmail").value("b@example.com"));
    }

    @Test
    void tc09_delete_restoresInternalEmail() throws Exception {
        addContact();
        mvc.perform(deleteContact(USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account.contactEmail").doesNotExist())
                .andExpect(jsonPath("$.data.account.contactEmailVerification").doesNotExist())
                .andExpect(jsonPath("$.data.account.phoneNumber").value("+84900000002"));
        assertThat(contactColumn()).isNull();
        assertThat(idp().emailOf(MockIdentityProvider.PHONE_USER_SUB)).isEqualTo(INTERNAL);
    }

    @Test
    void tc10_delete_none_200_noIdpCall() throws Exception {
        mvc.perform(deleteContact(USER)).andExpect(status().isOk());
        assertThat(idp().emailUpdateCount()).isZero();
    }

    @Test
    void tc11_emailAccount_409NotApplicable() throws Exception {
        String a = MockIdentityProvider.TOKEN_USER_A;
        mvc.perform(putEmail(a, "an@example.com")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_CONTACT_EMAIL_NOT_APPLICABLE"));
        mvc.perform(deleteContact(a)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_CONTACT_EMAIL_NOT_APPLICABLE"));
        mvc.perform(resend(a)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_CONTACT_EMAIL_NOT_APPLICABLE"));
        assertThat(idp().emailUpdateCount()).isZero();
    }

    @Test
    void tc12_resend_noContact_409NotSet() throws Exception {
        mvc.perform(resend(USER)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_CONTACT_EMAIL_NOT_SET"));
    }

    @Test
    void tc13_resend_202_idempotent() throws Exception {
        addContact();
        String key = UUID.randomUUID().toString();
        mvc.perform(resend(USER, key)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.sentAt").isNotEmpty());
        mvc.perform(resend(USER, key)).andExpect(status().isAccepted());
        assertThat(verifyMails()).isEqualTo(2);
    }

    @Test
    void tc14_resend_verifiedAtIdp_409_andSyncs() throws Exception {
        addContact();
        idp().markVerifiedAtIdp(MockIdentityProvider.PHONE_USER_SUB);
        mvc.perform(resend(USER)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_EMAIL_ALREADY_VERIFIED"));
        assertThat(jdbc.queryForObject("SELECT contact_email_verification FROM account WHERE firebase_uid = ?",
                String.class, MockIdentityProvider.PHONE_USER_SUB)).isEqualTo("verified");
        assertThat(verifyMails()).isEqualTo(1);
    }

    @Test
    void tc15_getMe_tokenVerified_syncsContactOnly() throws Exception {
        addContact();
        idp().markVerifiedAtIdp(MockIdentityProvider.PHONE_USER_SUB);
        mvc.perform(getMe(USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contactEmailVerification").value("verified"))
                .andExpect(jsonPath("$.data.emailVerification").value("not_required"))
                .andExpect(jsonPath("$.data.email").doesNotExist());
    }

    @Test
    void tc16_signIn_withContactEmail_stillWorks() throws Exception {
        addContact();
        mvc.perform(PhoneAccountIT.signIn("+84900000002", MockIdentityProvider.PHONE_USER_PASSWORD))
                .andExpect(status().isOk());
    }

    @Test
    void tc17_passwordReset_byContactEmail_notFound() throws Exception {
        addContact();
        mvc.perform(post(ApiPaths.ACCOUNT_PASSWORD_RESET_REQUESTS)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"an@example.com\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_PASSWORD_RESET_NOT_AVAILABLE"))
                .andExpect(jsonPath("$.error.details.reason").value("not_found"));
    }

    @Test
    void tc18_deleteAccount_freesContactEmail() throws Exception {
        String other = MockIdentityProvider.TOKEN_PHONE_NEW_SESSION;
        mvc.perform(PhoneAccountIT.register(MockIdentityProvider.TOKEN_PHONE_NEW,
                        PhoneAccountIT.registration(PhoneAccountIT.PASSWORD_OK, true, "mock-1")))
                .andExpect(status().isCreated());
        mvc.perform(putEmail(other, "an@example.com")).andExpect(status().isOk());
        mvc.perform(putEmail(USER, "an@example.com")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_CONTACT_EMAIL_IN_USE"));
        mvc.perform(delete(ApiPaths.ACCOUNT_ME).header(HttpHeaders.AUTHORIZATION, "Bearer " + other))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM account WHERE firebase_uid = ?", Integer.class,
                MockIdentityProvider.PHONE_NEW_SUB)).isZero();
        mvc.perform(putEmail(USER, "an@example.com")).andExpect(status().isOk());
    }

    // --- TASK-185: phiên mới sau khi đổi email ---

    static final String SUB = MockIdentityProvider.PHONE_USER_SUB;

    ResultActions expectChanged(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customToken").value(MockIdentityProvider.CUSTOM_TOKEN));
    }

    void expectNoMailNeeded(MockHttpServletRequestBuilder request) throws Exception {
        String json = expectChanged(request).andReturn().getResponse().getContentAsString();
        assertThat(json).contains("\"verificationEmailSent\":null");
    }

    void expectUnavailable(MockHttpServletRequestBuilder request) throws Exception {
        mvc.perform(request).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("COMMON_SERVICE_UNAVAILABLE"));
    }

    /** CSDL từ chối lưu email liên hệ, sau khi IdP đã đổi. */
    void failSaving(String sqlState) {
        jdbc.execute("CREATE OR REPLACE FUNCTION fail_contact_email() RETURNS trigger AS $$ BEGIN "
                + "RAISE EXCEPTION 'simulated write failure' USING ERRCODE = '" + sqlState + "'; END; $$ LANGUAGE plpgsql");
        jdbc.execute("CREATE TRIGGER tg_fail_contact_email BEFORE UPDATE OF contact_email ON account "
                + "FOR EACH ROW WHEN (NEW.contact_email IS DISTINCT FROM OLD.contact_email) "
                + "EXECUTE FUNCTION fail_contact_email()");
    }

    void allowSaving() {
        jdbc.execute("DROP TRIGGER tg_fail_contact_email ON account");
    }

    void addVerifiedContact() throws Exception {
        addContact();
        idp().markVerifiedAtIdp(SUB);
        mvc.perform(getMe(USER)).andExpect(jsonPath("$.data.contactEmailVerification").value("verified"));
    }

    @Test
    void t185_tc01_put_returnsCustomToken_mailUsesNewSession() throws Exception {
        expectChanged(putEmail(USER, "an@example.com"))
                .andExpect(jsonPath("$.data.verificationEmailSent").value(true))
                .andExpect(jsonPath("$.data.account.contactEmail").value("an@example.com"));
        assertThat(mails().sent()).extracting(MockAccountEmailSender.Sent::target)
                .containsExactly(MockIdentityProvider.CUSTOM_TOKEN);
    }

    @Test
    void t185_tc02_putSameEmail_customToken_noMail() throws Exception {
        addContact();
        int updates = idp().emailUpdateCount();
        expectNoMailNeeded(putEmail(USER, "AN@example.com"));
        assertThat(verifyMails()).isEqualTo(1);
        assertThat(idp().emailUpdateCount()).isEqualTo(updates);
    }

    @Test
    void t185_tc03_delete_withAndWithoutEmail_customToken() throws Exception {
        addContact();
        for (int i = 0; i < 2; i++) {
            expectNoMailNeeded(deleteContact(USER));
            assertThat(contactColumn()).isNull();
        }
        assertThat(verifyMails()).isEqualTo(1);
    }

    @Test
    void t185_tc04_mailCannotBeSent_200_emailKept() throws Exception {
        ((MockContactVerificationSender) contactSender).failNextExchange();
        expectChanged(putEmail(USER, "a1@example.com")).andExpect(jsonPath("$.data.verificationEmailSent").value(false));
        assertThat(contactColumn()).isEqualTo("a1@example.com");
        mails().failNextWith(new EmailSendFailedException("mock"));
        expectChanged(putEmail(USER, "a2@example.com")).andExpect(jsonPath("$.data.verificationEmailSent").value(false));
        assertThat(contactColumn()).isEqualTo("a2@example.com");
        mails().failNextWith(new EmailRateLimitedException("mock"));
        expectChanged(putEmail(USER, "a3@example.com")).andExpect(jsonPath("$.data.verificationEmailSent").value(false));
        assertThat(contactColumn()).isEqualTo("a3@example.com");
        expectChanged(putEmail(USER, "contact-mail-down@example.com"))
                .andExpect(jsonPath("$.data.verificationEmailSent").value(false));
        assertThat(contactColumn()).isEqualTo("contact-mail-down@example.com");
        assertThat(verifyMails()).isZero();
    }

    @Test
    void t185_tc05_savingFailsAfterIdpChanged_503_idpRestored() throws Exception {
        addVerifiedContact();
        for (String sqlState : new String[]{"23505", "P0001"}) {
            failSaving(sqlState);
            expectUnavailable(putEmail(USER, "b@example.com"));
            assertThat(idp().emailOf(SUB)).as(sqlState).isEqualTo("an@example.com");
            assertThat(idp().isEmailVerified(SUB)).as(sqlState).isTrue();
            expectUnavailable(deleteContact(USER));
            assertThat(idp().emailOf(SUB)).as(sqlState).isEqualTo("an@example.com");
            assertThat(contactColumn()).isEqualTo("an@example.com");
            allowSaving();
        }
        assertThat(verifyMails()).isEqualTo(1);
    }

    @Test
    void t185_tc06_idpTimesOutAfterChanging_503_restored_retryWorks() throws Exception {
        idp().timeoutNextEmailUpdate();
        expectUnavailable(putEmail(USER, "an@example.com"));
        assertThat(contactColumn()).isNull();
        assertThat(idp().emailOf(SUB)).isEqualTo(INTERNAL);
        expectChanged(putEmail(USER, "an@example.com")).andExpect(jsonPath("$.data.verificationEmailSent").value(true));
        assertThat(idp().emailOf(SUB)).isEqualTo("an@example.com");
    }

    @Test
    void t185_tc07_restoreAlsoFails_nextCallRealigns() throws Exception {
        failSaving("23505");
        idp().failNextCurrentEmail(1);
        expectUnavailable(putEmail(USER, "an@example.com"));
        assertThat(idp().emailOf(SUB)).isEqualTo("an@example.com");
        expectNoMailNeeded(deleteContact(USER));
        assertThat(idp().emailOf(SUB)).isEqualTo(INTERNAL);
        allowSaving();

        addVerifiedContact();
        failSaving("23505");
        idp().failNextCurrentEmail(1);
        expectUnavailable(putEmail(USER, "b@example.com"));
        assertThat(idp().emailOf(SUB)).isEqualTo("b@example.com");
        expectNoMailNeeded(putEmail(USER, "an@example.com"));
        assertThat(idp().emailOf(SUB)).isEqualTo("an@example.com");
        assertThat(idp().isEmailVerified(SUB)).isTrue();
    }

    @Test
    void t185_tc08_resend_idpHasOtherVerifiedEmail_503_notMarkedVerified() throws Exception {
        addContact();
        idp().updateEmail(SUB, "b@example.com", true);
        mvc.perform(resend(USER)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_EMAIL_SEND_FAILED"));
        assertThat(verifyMails()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT contact_email_verification FROM account WHERE firebase_uid = ?",
                String.class, SUB)).isEqualTo("unverified");
    }

    @Test
    void t185_tc09_customTokenFails_503_retryReturnsIt() throws Exception {
        idp().failNextCustomToken(1);
        expectUnavailable(putEmail(USER, "an@example.com"));
        assertThat(contactColumn()).isEqualTo("an@example.com");
        expectNoMailNeeded(putEmail(USER, "an@example.com"));
        assertThat(verifyMails()).isZero();
    }

    @Test
    void t185_tc10_logsHaveNoTokenOrEmail(CapturedOutput output) throws Exception {
        expectChanged(putEmail(USER, "log-a@example.com"));
        mails().failNextWith(new EmailSendFailedException("mock"));
        expectChanged(putEmail(USER, "log-b@example.com"));
        failSaving("23505");
        expectUnavailable(putEmail(USER, "log-c@example.com"));
        assertThat(output.getAll()).contains("Contact email set")
                .doesNotContain(MockIdentityProvider.CUSTOM_TOKEN, USER, "log-a@", "log-b@", "log-c@");
    }
}
