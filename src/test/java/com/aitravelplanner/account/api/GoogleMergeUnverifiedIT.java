package com.aitravelplanner.account.api;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static com.aitravelplanner.account.api.AccountApiTestSupport.CONSENT_OK;
import static com.aitravelplanner.account.api.AccountApiTestSupport.getMe;
import static com.aitravelplanner.account.api.AccountApiTestSupport.postMe;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_UNVERIFIED;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_UNVERIFIED_GOOGLE;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-066 · FR-T066-1 → 5 · AC-F04.5 sửa 18/12/2026 — gộp Google vào tài khoản email chưa xác minh. */
@WebLayerTest
class GoogleMergeUnverifiedIT {

    static final String UNVERIFIED_SUB = "mock-user-unverified";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    IdentityProvider identityProvider;

    MockIdentityProvider idp() {
        return (MockIdentityProvider) identityProvider;
    }

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
        idp().resetPasswordLinks();
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    static String code(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.error.code");
    }

    static List<String> methods(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.data.signInMethods");
    }

    Instant mark(String firebaseUid) {
        Timestamp t = jdbc.queryForObject("SELECT email_sign_in_valid_after FROM account WHERE firebase_uid = ?",
                Timestamp.class, firebaseUid);
        return t == null ? null : t.toInstant();
    }

    String verification(String firebaseUid) {
        return jdbc.queryForObject("SELECT email_verification FROM account WHERE firebase_uid = ?", String.class,
                firebaseUid);
    }

    String storedMethods(String firebaseUid) {
        return jdbc.queryForObject("SELECT array_to_string(sign_in_methods, ',') FROM account WHERE firebase_uid = ?",
                String.class, firebaseUid);
    }

    static String at(String token, long epochSecond) {
        return token + "@" + epochSecond;
    }

    /** TC-01: gỡ mật khẩu, chỉ còn google, verified, có mốc. */
    @Test
    void googleIntoUnverifiedEmailAccount_unlinksPassword_setsMark() throws Exception {
        Instant before = Instant.now().minusSeconds(1);

        MockHttpServletResponse r = send(getMe(TOKEN_USER_UNVERIFIED_GOOGLE));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(methods(r)).containsExactly("google");
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.data.emailVerification")).isEqualTo("verified");
        assertThat(idp().unlinkedSubjects()).containsExactly(UNVERIFIED_SUB);
        assertThat(mark(UNVERIFIED_SUB)).isNotNull().isAfterOrEqualTo(before.truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        assertThat(storedMethods(UNVERIFIED_SUB)).isEqualTo("google");
        assertThat(verification(UNVERIFIED_SUB)).isEqualTo("verified");
    }

    /** TC-02: phiên mật khẩu mở trước hoặc đúng mốc ⇒ 401 AUTH_SESSION_REVOKED. */
    @Test
    void passwordSessionOpenedBeforeMark_isRevoked() throws Exception {
        assertThat(send(getMe(TOKEN_USER_UNVERIFIED_GOOGLE)).getStatus()).isEqualTo(200);
        long mark = mark(UNVERIFIED_SUB).getEpochSecond();

        for (long authTime : new long[]{mark - 60, mark}) {
            MockHttpServletResponse r = send(getMe(at(TOKEN_USER_UNVERIFIED, authTime)));
            assertThat(r.getStatus()).as("auth_time %s", authTime).isEqualTo(401);
            assertThat(code(r)).isEqualTo("AUTH_SESSION_REVOKED");
        }
    }

    /** TC-03: đăng nhập mật khẩu sau mốc (đã đặt lại) ⇒ qua, thêm lại email_password. */
    @Test
    void passwordSessionAfterMark_isAccepted_andMethodAddedBack() throws Exception {
        assertThat(send(getMe(TOKEN_USER_UNVERIFIED_GOOGLE)).getStatus()).isEqualTo(200);
        long mark = mark(UNVERIFIED_SUB).getEpochSecond();

        MockHttpServletResponse r = send(getMe(at(TOKEN_USER_UNVERIFIED, mark + 60)));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(methods(r)).containsExactlyInAnyOrder("google", "email_password");
    }

    /** TC-04: token Google của chính chủ, kể cả mở trước mốc, vẫn dùng được; gộp không chạy lại. */
    @Test
    void ownerGoogleSession_keepsWorking_noSecondUnlink() throws Exception {
        assertThat(send(getMe(TOKEN_USER_UNVERIFIED_GOOGLE)).getStatus()).isEqualTo(200);
        long mark = mark(UNVERIFIED_SUB).getEpochSecond();

        MockHttpServletResponse again = send(getMe(TOKEN_USER_UNVERIFIED_GOOGLE));
        MockHttpServletResponse olderGoogle = send(getMe(at(TOKEN_USER_UNVERIFIED_GOOGLE, mark - 60)));

        assertThat(again.getStatus()).isEqualTo(200);
        assertThat(olderGoogle.getStatus()).isEqualTo(200);
        assertThat(methods(again)).containsExactly("google");
        assertThat(idp().unlinkedSubjects()).hasSize(1);
    }

    /** TC-05: tài khoản email đã xác minh ⇒ giữ cả hai cách, không gỡ. */
    @Test
    void googleIntoVerifiedEmailAccount_keepsBothMethods() throws Exception {
        jdbc.update("UPDATE account SET email_verification = 'verified' WHERE id = ?",
                MockAccountSeeder.USER_UNVERIFIED_ID);

        MockHttpServletResponse r = send(getMe(TOKEN_USER_UNVERIFIED_GOOGLE));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(methods(r)).containsExactlyInAnyOrder("email_password", "google");
        assertThat(idp().unlinkedSubjects()).isEmpty();
        assertThat(mark(UNVERIFIED_SUB)).isNull();
    }

    /** TC-06: IdP lỗi ⇒ 503, tài khoản không đổi; gọi lại thì gộp. */
    @Test
    void unlinkFailure_returns503_accountUnchanged_thenRetrySucceeds() throws Exception {
        idp().failNextUnlink(1);

        MockHttpServletResponse r = send(getMe(TOKEN_USER_UNVERIFIED_GOOGLE));

        assertThat(r.getStatus()).isEqualTo(503);
        assertThat(code(r)).isEqualTo("COMMON_SERVICE_UNAVAILABLE");
        assertThat(verification(UNVERIFIED_SUB)).isEqualTo("unverified");
        assertThat(storedMethods(UNVERIFIED_SUB)).isEqualTo("email_password");
        assertThat(mark(UNVERIFIED_SUB)).isNull();

        MockHttpServletResponse retry = send(getMe(TOKEN_USER_UNVERIFIED_GOOGLE));
        assertThat(retry.getStatus()).isEqualTo(200);
        assertThat(methods(retry)).containsExactly("google");
        assertThat(mark(UNVERIFIED_SUB)).isNotNull();
    }

    /** TC-07: tạo tài khoản bằng Google cho danh tính còn mật khẩu ⇒ gỡ, đặt mốc. */
    @Test
    void createWithGoogle_identityHasPassword_unlinksAndSetsMark() throws Exception {
        idp().linkPassword(TestData.GOOGLE_NEW_SUB);

        MockHttpServletResponse r = send(postMe(TOKEN_GOOGLE_NEW, CONSENT_OK));

        assertThat(r.getStatus()).isEqualTo(201);
        assertThat(methods(r)).containsExactly("google");
        assertThat(idp().unlinkedSubjects()).containsExactly(TestData.GOOGLE_NEW_SUB);
        assertThat(mark(TestData.GOOGLE_NEW_SUB)).isNotNull();
    }

    /** TC-08: danh tính Google thuần ⇒ không gỡ, không mốc. */
    @Test
    void createWithGoogle_noPassword_noMark() throws Exception {
        MockHttpServletResponse r = send(postMe(TOKEN_GOOGLE_NEW, CONSENT_OK));

        assertThat(r.getStatus()).isEqualTo(201);
        assertThat(idp().unlinkedSubjects()).isEmpty();
        assertThat(mark(TestData.GOOGLE_NEW_SUB)).isNull();
    }

    /**
     * TC-12 (review): request mang phiên mật khẩu cũ đã qua kiểm phiên ngay trước khi gộp commit (giả lập bằng token không
     * auth_time) ⇒ không thêm lại email_password.
     */
    @Test
    void stalePasswordSessionAfterMerge_doesNotAddPasswordBack() throws Exception {
        jdbc.update("UPDATE account SET email_verification = 'verified', sign_in_methods = ARRAY['google']::varchar(32)[], "
                + "email_sign_in_valid_after = now() WHERE id = ?", MockAccountSeeder.USER_UNVERIFIED_ID);

        MockHttpServletResponse r = send(getMe(TOKEN_USER_UNVERIFIED));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(methods(r)).containsExactly("google");
        assertThat(storedMethods(UNVERIFIED_SUB)).isEqualTo("google");
    }

    /** TC-09: token mật khẩu không có auth_time (chỉ ở mock) ⇒ không áp mốc. */
    @Test
    void passwordTokenWithoutAuthTime_isNotRevoked() throws Exception {
        jdbc.update("UPDATE account SET email_sign_in_valid_after = now() WHERE id = ?",
                MockAccountSeeder.USER_A_ID);

        assertThat(send(getMe(TOKEN_USER_A)).getStatus()).isEqualTo(200);
    }
}
