package com.aitravelplanner.account.api;

import com.aitravelplanner.account.application.SignInAttempts;
import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.identity.IdentityProvider;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-044 §10 TC-01 → TC-21 — đăng ký, đăng nhập, đặt lại mật khẩu bằng số điện thoại ({@code account-api.md} v1.0.1). */
@WebLayerTest
class PhoneAccountIT {

    static final String PHONE_NEW = "+84900000001";
    static final String PHONE_USER = "+84900000002";
    static final String PASSWORD_OK = "mat-khau-8";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    IdentityProvider identityProvider;

    @Autowired
    SignInAttempts attempts;

    MockIdentityProvider idp() {
        return (MockIdentityProvider) identityProvider;
    }

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
        idp().resetPhone();
    }

    static String registration(String password, Boolean accepted, String termsVersion) {
        String pw = password == null ? "" : "\"password\":\"" + password + "\",";
        return "{" + pw + "\"displayName\":\"Số Mới\",\"consent\":{\"accepted\":" + accepted + ",\"termsVersion\":\"" + termsVersion + "\"}}";
    }

    static MockHttpServletRequestBuilder register(String token, String key, String body) {
        return post(ApiPaths.ACCOUNT_PHONE_REGISTRATIONS)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    static MockHttpServletRequestBuilder register(String token, String body) {
        return register(token, UUID.randomUUID().toString(), body);
    }

    static MockHttpServletRequestBuilder signIn(String phone, String password) {
        return post(ApiPaths.ACCOUNT_SESSIONS)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phoneNumber\":\"" + phone + "\",\"password\":\"" + password + "\"}");
    }

    static MockHttpServletRequestBuilder resetPassword(String token, String newPassword) {
        return post(ApiPaths.ACCOUNT_PHONE_PASSWORD_RESETS)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"newPassword\":\"" + newPassword + "\"}");
    }

    static MockHttpServletRequestBuilder getMe(String token) {
        return get(ApiPaths.ACCOUNT_ME).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    int accountsWithPhone(String phone) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM account WHERE phone_number = ?", Integer.class, phone);
        return n == null ? 0 : n;
    }

    int attemptRows(String phone) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM sign_in_attempt WHERE key_hash = ?", Integer.class,
                attempts.keyOf(phone));
        return n == null ? 0 : n;
    }

    // --- §2.11 đăng ký ---

    /** TASK-067 TC-10: tên hiển thị bắt buộc, lỗi gom vào {@code ACCOUNT_REGISTRATION_INVALID}. */
    @Test
    void tc067_register_displayNameRequired_storedOnAccount() throws Exception {
        String consent = "\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}";
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW,
                        "{\"password\":\"" + PASSWORD_OK + "\"," + consent + "}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_REGISTRATION_INVALID"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("displayName"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("COMMON_VALIDATION_FAILED"));
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW,
                        "{\"password\":\"short\",\"displayName\":\"  \"," + consent + "}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors.length()").value(2));
        assertThat(accountsWithPhone(PHONE_NEW)).isZero();
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW, registration(PASSWORD_OK, true, "mock-1")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.account.displayName").value("Số Mới"));
    }

    @Test
    void tc01_register_newPhone_201_customToken_accountWithoutEmail() throws Exception {
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW, registration(PASSWORD_OK, true, "mock-1")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.customToken").value(MockIdentityProvider.CUSTOM_TOKEN))
                .andExpect(jsonPath("$.data.account.phoneNumber").value(PHONE_NEW))
                .andExpect(jsonPath("$.data.account.email").isEmpty())
                .andExpect(jsonPath("$.data.account.signInMethods[0]").value("phone_password"))
                .andExpect(jsonPath("$.data.account.signInMethods.length()").value(1))
                .andExpect(jsonPath("$.data.account.emailVerification").value("not_required"))
                .andExpect(jsonPath("$.data.account.contactEmail").isEmpty())
                .andExpect(jsonPath("$.data.account.contactEmailVerification").isEmpty())
                .andExpect(jsonPath("$.data.account.consent.termsVersion").value("mock-1"));
        assertThat(accountsWithPhone(PHONE_NEW)).isEqualTo(1);
        assertThat(idp().emailOf(MockIdentityProvider.PHONE_NEW_SUB)).isEqualTo("84900000001@phone.invalid");
        assertThat(idp().passwordOf(MockIdentityProvider.PHONE_NEW_SUB)).isEqualTo(PASSWORD_OK);
    }

    @Test
    void tc02_register_phoneAlreadyRegistered_409_passwordUnchanged() throws Exception {
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_USER, registration(PASSWORD_OK, true, "mock-1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_PHONE_ALREADY_REGISTERED"));
        assertThat(idp().passwordOf(MockIdentityProvider.PHONE_USER_SUB))
                .isEqualTo(MockIdentityProvider.PHONE_USER_PASSWORD);
        assertThat(idp().attachCount()).isZero();
    }

    @Test
    void tc03_register_foreignPhone_422() throws Exception {
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_FOREIGN, registration(PASSWORD_OK, true, "mock-1")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_PHONE_NOT_SUPPORTED"));
        assertThat(idp().attachCount()).isZero();
    }

    @Test
    void tc04_register_invalidPasswordOrConsent_422_fieldErrors() throws Exception {
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW, registration("1234567", true, "mock-1")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_REGISTRATION_INVALID"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("password"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("ACCOUNT_PASSWORD_LENGTH_INVALID"));
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW, registration("x".repeat(129), true, "mock-1")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("ACCOUNT_PASSWORD_LENGTH_INVALID"));
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW, registration(null, true, "mock-1")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_REGISTRATION_INVALID"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("password"));
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW, registration(PASSWORD_OK, false, "mock-1")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_REGISTRATION_INVALID"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("consent.accepted"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("ACCOUNT_CONSENT_REQUIRED"));
        assertThat(accountsWithPhone(PHONE_NEW)).isZero();
        assertThat(idp().attachCount()).isZero();
    }

    @Test
    void tc05_register_outdatedTerms_409() throws Exception {
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW, registration(PASSWORD_OK, true, "old")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_TERMS_VERSION_OUTDATED"));
    }

    @Test
    void tc06_register_nonOtpToken_401() throws Exception {
        mvc.perform(register(MockIdentityProvider.TOKEN_USER_A, registration(PASSWORD_OK, true, "mock-1")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_INVALID"));
    }

    @Test
    void tc07_register_sameIdempotencyKey_replays_attachOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = registration(PASSWORD_OK, true, "mock-1");
        String first = mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW, key, body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String second = mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW, key, body))
                .andExpect(status().isCreated())
                .andExpect(header().string(IdempotencyInterceptor.REPLAYED_HEADER, "true"))
                .andReturn().getResponse().getContentAsString();
        assertThat(second).isEqualTo(first);
        assertThat(idp().attachCount()).isEqualTo(1);
    }

    @Test
    void tc08_register_idpFails_503_noAccountLeft() throws Exception {
        idp().failNextAttach(1);
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW, registration(PASSWORD_OK, true, "mock-1")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("COMMON_SERVICE_UNAVAILABLE"));
        assertThat(accountsWithPhone(PHONE_NEW)).isZero();
        assertThat(TestData.countAccounts(jdbc, MockIdentityProvider.PHONE_NEW_SUB)).isZero();
    }

    @Test
    void tc09_otpToken_elsewhere_401() throws Exception {
        mvc.perform(getMe(MockIdentityProvider.TOKEN_PHONE_NEW))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_INVALID"));
        mvc.perform(getMe(MockIdentityProvider.TOKEN_PHONE_USER))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_INVALID"));
        mvc.perform(get(ApiPaths.TRIP_TRIPS).header(HttpHeaders.AUTHORIZATION,
                        "Bearer " + MockIdentityProvider.TOKEN_PHONE_USER))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_INVALID"));
        mvc.perform(post(ApiPaths.ACCOUNT_ME)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + MockIdentityProvider.TOKEN_PHONE_NEW)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(AccountApiTestSupport.CONSENT_OK))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_INVALID"));
    }

    // --- §2.12 đăng nhập ---

    @Test
    void tc10_signIn_e164AndLocalForm_200() throws Exception {
        for (String phone : new String[]{PHONE_USER, "0900000002"}) {
            mvc.perform(signIn(phone, MockIdentityProvider.PHONE_USER_PASSWORD))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.customToken").value(MockIdentityProvider.CUSTOM_TOKEN))
                    .andExpect(jsonPath("$.data.account.id").value(MockAccountSeeder.PHONE_USER_ID.toString()))
                    .andExpect(jsonPath("$.data.account.phoneNumber").value(PHONE_USER))
                    .andExpect(jsonPath("$.data.account.signInMethods[0]").value("phone_password"));
        }
    }

    @Test
    void tc11_signIn_wrongPasswordAndUnknownPhone_sameError() throws Exception {
        MockHttpServletResponse wrong = mvc.perform(signIn(PHONE_USER, "sai-mat-khau"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_INVALID_CREDENTIALS"))
                .andReturn().getResponse();
        MockHttpServletResponse unknown = mvc.perform(signIn("+84900000003", "sai-mat-khau"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_INVALID_CREDENTIALS"))
                .andReturn().getResponse();
        assertThat(withoutCorrelation(wrong.getContentAsString()))
                .isEqualTo(withoutCorrelation(unknown.getContentAsString()));
        assertThat(attemptRows(PHONE_USER)).isEqualTo(1);
        assertThat(attemptRows("+84900000003")).isEqualTo(1);
    }

    static String withoutCorrelation(String body) {
        return body.replaceAll("\"correlationId\":\"[^\"]*\"", "");
    }

    @Test
    void tc12_signIn_fiveFailures_locks_evenCorrectPassword() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(signIn(PHONE_USER, "sai-" + i))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("AUTH_INVALID_CREDENTIALS"));
        }
        MockHttpServletResponse locked = mvc.perform(signIn(PHONE_USER, MockIdentityProvider.PHONE_USER_PASSWORD))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("AUTH_SIGN_IN_LOCKED"))
                .andReturn().getResponse();
        int retryAfter = Integer.parseInt(locked.getHeader(HttpHeaders.RETRY_AFTER));
        assertThat(retryAfter).isGreaterThan(0).isLessThanOrEqualTo(900);
    }

    @Test
    void tc13_signIn_successResetsCounter() throws Exception {
        for (int i = 0; i < 4; i++) {
            mvc.perform(signIn(PHONE_USER, "sai-" + i)).andExpect(status().isUnauthorized());
        }
        mvc.perform(signIn(PHONE_USER, MockIdentityProvider.PHONE_USER_PASSWORD)).andExpect(status().isOk());
        for (int i = 0; i < 4; i++) {
            mvc.perform(signIn(PHONE_USER, "sai-" + i)).andExpect(status().isUnauthorized());
        }
        mvc.perform(signIn(PHONE_USER, MockIdentityProvider.PHONE_USER_PASSWORD)).andExpect(status().isOk());
    }

    @Test
    void tc14_signIn_seededLock_429() throws Exception {
        mvc.perform(signIn("+84900000009", "bat-ky"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("AUTH_SIGN_IN_LOCKED"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void tc15_signIn_unsupportedPhone_422() throws Exception {
        for (String phone : new String[]{"+14155550100", "12345"}) {
            mvc.perform(signIn(phone, "bat-ky"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("ACCOUNT_PHONE_NOT_SUPPORTED"));
        }
    }

    // --- §2.13 đặt lại mật khẩu ---

    @Test
    void tc16_reset_registeredPhone_200_passwordChanged_sessionsRevoked_counterCleared() throws Exception {
        mvc.perform(signIn(PHONE_USER, "sai-1")).andExpect(status().isUnauthorized());
        assertThat(attemptRows(PHONE_USER)).isEqualTo(1);
        mvc.perform(resetPassword(MockIdentityProvider.TOKEN_PHONE_USER, "mat-khau-moi"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customToken").value(MockIdentityProvider.CUSTOM_TOKEN))
                .andExpect(jsonPath("$.data.account.phoneNumber").value(PHONE_USER));
        assertThat(idp().passwordOf(MockIdentityProvider.PHONE_USER_SUB)).isEqualTo("mat-khau-moi");
        assertThat(idp().revokedSubjects()).contains(MockIdentityProvider.PHONE_USER_SUB);
        assertThat(attemptRows(PHONE_USER)).isZero();
        mvc.perform(signIn(PHONE_USER, "mat-khau-moi")).andExpect(status().isOk());
        mvc.perform(signIn(PHONE_USER, MockIdentityProvider.PHONE_USER_PASSWORD)).andExpect(status().isUnauthorized());
    }

    @Test
    void tc17_reset_unregisteredPhone_403() throws Exception {
        mvc.perform(resetPassword(MockIdentityProvider.TOKEN_PHONE_NEW, "mat-khau-moi"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }

    @Test
    void tc18_reset_shortPassword_422() throws Exception {
        mvc.perform(resetPassword(MockIdentityProvider.TOKEN_PHONE_USER, "1234567"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_REGISTRATION_INVALID"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("newPassword"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("ACCOUNT_PASSWORD_LENGTH_INVALID"));
        assertThat(idp().passwordOf(MockIdentityProvider.PHONE_USER_SUB))
                .isEqualTo(MockIdentityProvider.PHONE_USER_PASSWORD);
    }

    @Test
    void tc19_reset_revokesTokensIssuedBefore() throws Exception {
        String oldToken = MockIdentityProvider.TOKEN_PHONE_USER_SESSION + "@"
                + Instant.now().minusSeconds(3600).getEpochSecond();
        mvc.perform(getMe(oldToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phoneNumber").value(PHONE_USER))
                .andExpect(jsonPath("$.data.email").isEmpty());
        mvc.perform(resetPassword(MockIdentityProvider.TOKEN_PHONE_USER, "mat-khau-moi")).andExpect(status().isOk());
        mvc.perform(getMe(oldToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_SESSION_REVOKED"));
        String newToken = MockIdentityProvider.TOKEN_PHONE_USER_SESSION + "@"
                + Instant.now().plusSeconds(5).getEpochSecond();
        mvc.perform(getMe(newToken)).andExpect(status().isOk());
    }

    /** TASK-185 TC-11: phiên mở bằng custom token cấp trước lần đặt lại mật khẩu bị từ chối dù {@code iat} mới. */
    @Test
    void t185_tc11_reset_rejectsSessionsFromOlderCustomTokens() throws Exception {
        mvc.perform(resetPassword(MockIdentityProvider.TOKEN_PHONE_USER, "mat-khau-moi")).andExpect(status().isOk());
        long mark = jdbc.queryForObject("SELECT extract(epoch FROM sessions_valid_after)::bigint FROM account "
                + "WHERE firebase_uid = ?", Long.class, MockIdentityProvider.PHONE_USER_SUB);
        String session = MockIdentityProvider.TOKEN_PHONE_USER_SESSION + "@" + (mark + 5);
        mvc.perform(getMe(session + "~" + (mark - 1))).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_SESSION_REVOKED"));
        mvc.perform(getMe(session + "~" + mark)).andExpect(status().isOk());
        mvc.perform(getMe(session)).andExpect(status().isOk());
    }

    @Test
    void tc20_phoneAccount_directPasswordToken_401() throws Exception {
        mvc.perform(getMe(MockIdentityProvider.TOKEN_PHONE_USER_PASSWORD))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_INVALID"));
    }

    @Test
    void tc21_deletePhoneAccount_removesCounter() throws Exception {
        mvc.perform(register(MockIdentityProvider.TOKEN_PHONE_NEW, registration(PASSWORD_OK, true, "mock-1")))
                .andExpect(status().isCreated());
        mvc.perform(signIn(PHONE_NEW, "sai-1")).andExpect(status().isUnauthorized());
        assertThat(attemptRows(PHONE_NEW)).isEqualTo(1);
        mvc.perform(delete(ApiPaths.ACCOUNT_ME).header(HttpHeaders.AUTHORIZATION,
                        "Bearer " + MockIdentityProvider.TOKEN_PHONE_NEW_SESSION))
                .andExpect(status().isOk());
        assertThat(attemptRows(PHONE_NEW)).isZero();
        assertThat(accountsWithPhone(PHONE_NEW)).isZero();
        assertThat(idp().deletedSubjects()).contains(MockIdentityProvider.PHONE_NEW_SUB);
    }
}
