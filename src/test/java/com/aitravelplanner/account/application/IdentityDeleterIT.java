package com.aitravelplanner.account.application;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import com.aitravelplanner.common.security.Sha256;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.integrations.identity.SignInMethod;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** TASK-184 · AC-T184-1 → 4: máy chủ tự chạy tiếp bước xoá danh tính ở IdP, không cần app gọi lại. */
@WebLayerTest
@ExtendWith(OutputCaptureExtension.class)
class IdentityDeleterIT {

    static final String SUB = TestData.GOOGLE_NEW_SUB;
    static final String EMAIL = "google-new@example.com";
    static final String CONSENT = "{\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}";
    static final String SECOND_SUB = "mock-google-new-again";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    IdentityProvider identityProvider;

    @Autowired
    IdentityDeleter deleter;

    @Autowired
    AccountService accountService;

    MockIdentityProvider mockIdp() {
        return (MockIdentityProvider) identityProvider;
    }

    @BeforeEach
    @AfterEach
    void reset() {
        jdbc.execute("DROP TRIGGER IF EXISTS tg_fail_idp_mark ON deletion_log");
        TestData.reset(jdbc);
        jdbc.update("DELETE FROM account WHERE firebase_uid = ?", SECOND_SUB);
        mockIdp().resetDeletions();
    }

    MockHttpServletResponse deleteMe() throws Exception {
        return mvc.perform(delete(ApiPaths.ACCOUNT_ME)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_GOOGLE_NEW)).andReturn().getResponse();
    }

    MockHttpServletResponse postJson(String path, String json) throws Exception {
        return mvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_GOOGLE_NEW)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn().getResponse();
    }

    int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    Instant instant(String sql) {
        Timestamp t = jdbc.queryForObject(sql, Timestamp.class);
        return t == null ? null : t.toInstant();
    }

    /** Tài khoản có một chuyến đi; IdP lỗi ở request nên app nhận 503 và không gọi lại. Trả lúc ghi hàng chờ. */
    Instant deletedButIdpFailed() throws Exception {
        assertThat(postJson(ApiPaths.ACCOUNT_ME, CONSENT).getStatus()).isEqualTo(201);
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        assertThat(postJson(ApiPaths.TRIP_TRIPS, "{\"destinationIds\":[\"01900000-0000-7000-8000-000000000002\"],"
                + "\"startDate\":\"" + start + "\",\"endDate\":\"" + start.plusDays(1)
                + "\",\"budgetVnd\":5000000}").getStatus()).isEqualTo(201);
        mockIdp().failNextDeletes(1);
        assertThat(deleteMe().getStatus()).isEqualTo(503);
        return instant("SELECT created_at FROM identity_deletion");
    }

    void assertFinished() {
        assertThat(count("SELECT count(*) FROM identity_deletion")).isZero();
        assertThat(count("SELECT count(*) FROM deletion_log")).isEqualTo(1);
        assertThat(instant("SELECT idp_deleted_at FROM deletion_log")).isNotNull();
    }

    /** TC-01 · AC-T184-1. */
    @Test
    void appNeverCallsAgain_deleterFinishes() throws Exception {
        Instant t0 = deletedButIdpFailed();

        assertThat(deleter.run(t0.plus(Duration.ofMinutes(1)))).isZero();
        assertThat(mockIdp().deletedSubjects()).isEmpty();

        assertThat(deleter.run(t0.plus(Duration.ofMinutes(2)))).isEqualTo(1);
        assertThat(mockIdp().deletedSubjects()).containsExactly(SUB);
        assertFinished();
    }

    /** TC-02 · AC-T184-2: 1, 5, 30 phút, rồi 6 giờ; không bỏ dòng. */
    @Test
    void idpKeepsFailing_retriesWithBackoff_keepsRow() throws Exception {
        Instant at = deletedButIdpFailed().plus(Duration.ofMinutes(2));
        mockIdp().failNextDeletes(5);

        int attempts = 0;
        for (Duration next : List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
                Duration.ofHours(6), Duration.ofHours(6))) {
            assertThat(deleter.run(at)).isZero();
            attempts++;
            assertThat(count("SELECT attempts FROM identity_deletion")).isEqualTo(attempts);
            assertThat(instant("SELECT next_attempt_at FROM identity_deletion")).isEqualTo(at.plus(next));
            at = at.plus(next);
        }
        assertThat(mockIdp().deletedSubjects()).isEmpty();
        assertThat(instant("SELECT idp_deleted_at FROM deletion_log")).isNull();

        assertThat(deleter.run(at)).isEqualTo(1);
        assertFinished();
    }

    /** TC-03 · AC-T184-2: ngoại lệ gốc của bản giả chứa uid. */
    @Test
    void failureLog_warnsWithoutUidOrEmail(CapturedOutput output) throws Exception {
        Instant t0 = deletedButIdpFailed();
        String logId = jdbc.queryForObject("SELECT id::text FROM deletion_log", String.class);
        mockIdp().failNextDeletes(2);

        deleter.run(t0.plus(Duration.ofMinutes(2)));
        assertThat(output.getAll()).contains("WARN").contains("identity deletion retry deletionLogId=" + logId)
                .doesNotContain("overdue=true");

        deleter.run(t0.plus(Duration.ofHours(25)));
        assertThat(output.getAll()).contains("overdue=true").doesNotContain(SUB).doesNotContain(EMAIL);
    }

    /** TC-04. */
    @Test
    void waitingFortyDays_stillDeleted() throws Exception {
        Instant t0 = deletedButIdpFailed();

        assertThat(deleter.run(t0.plus(Duration.ofDays(40)))).isEqualTo(1);

        assertThat(mockIdp().deletedSubjects()).containsExactly(SUB);
        assertFinished();
    }

    /** TC-05 · AC-T184-3. */
    @Test
    void appCallsWhileDeleterIsCallingIdp_bothSucceed() throws Exception {
        Instant t0 = deletedButIdpFailed();
        CountDownLatch inIdp = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        mockIdp().onNextDelete(() -> {
            inIdp.countDown();
            try {
                release.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> job = pool.submit(() -> deleter.run(t0.plus(Duration.ofMinutes(2))));
            assertThat(inIdp.await(10, TimeUnit.SECONDS)).isTrue();

            assertThat(deleteMe().getStatus()).isEqualTo(200);
            assertFinished();

            release.countDown();
            assertThat(job.get(20, TimeUnit.SECONDS)).isEqualTo(1);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertFinished();
    }

    /** TC-06 · AC-T184-3. */
    @Test
    void appCallsAfterDeleterFinished_200SameDeletedAt_idpNotCalledAgain() throws Exception {
        Instant t0 = deletedButIdpFailed();
        assertThat(deleter.run(t0.plus(Duration.ofMinutes(2)))).isEqualTo(1);
        Instant deletedAt = instant("SELECT deleted_at FROM deletion_log");

        for (int i = 0; i < 2; i++) {
            MockHttpServletResponse r = deleteMe();
            assertThat(r.getStatus()).isEqualTo(200);
            assertThat(Instant.parse(JsonPath.read(r.getContentAsString(), "$.data.deletedAt"))).isEqualTo(deletedAt);
        }

        assertThat(mockIdp().deletedSubjects()).containsExactly(SUB);
        assertFinished();
    }

    /** TC-07: chết sau khi IdP đã xoá, trước khi ghi xong. */
    @Test
    void recordingFails_rowKept_finishedAfterLease() throws Exception {
        Instant at = deletedButIdpFailed().plus(Duration.ofMinutes(2));
        jdbc.execute("CREATE OR REPLACE FUNCTION fail_idp_mark() RETURNS trigger AS $$ "
                + "BEGIN RAISE EXCEPTION 'simulated write failure'; END; $$ LANGUAGE plpgsql");
        jdbc.execute("CREATE TRIGGER tg_fail_idp_mark BEFORE UPDATE ON deletion_log "
                + "FOR EACH ROW EXECUTE FUNCTION fail_idp_mark()");

        assertThat(deleter.run(at)).isZero();

        assertThat(count("SELECT count(*) FROM identity_deletion")).isEqualTo(1);
        assertThat(instant("SELECT idp_deleted_at FROM deletion_log")).isNull();

        jdbc.execute("DROP TRIGGER tg_fail_idp_mark ON deletion_log");
        assertThat(deleter.run(at.plus(Duration.ofMinutes(5)))).isEqualTo(1);
        assertThat(mockIdp().deletedSubjects()).containsExactly(SUB, SUB);
        assertFinished();
    }

    /** TC-08: IdP đang lỗi thì dừng lượt, không gọi tiếp các dòng sau. */
    @Test
    void firstFailureStopsRun_othersContinueNextRun() {
        Instant now = Instant.parse("2027-01-10T00:00:00Z");
        List<String> subs = List.of("mock-gone-1", "mock-gone-2", "mock-gone-3");
        for (int i = 0; i < subs.size(); i++) {
            UUID logId = UUID.randomUUID();
            jdbc.update("INSERT INTO deletion_log (id, account_hash, requested_via, deleted_at, purge_after) "
                    + "VALUES (?, ?, 'app', now(), now() + interval '30 days')", logId, Sha256.hex(subs.get(i)));
            jdbc.update("INSERT INTO identity_deletion (deletion_log_id, firebase_uid, created_at, next_attempt_at) "
                    + "VALUES (?, ?, ?, ?)", logId, subs.get(i), Timestamp.from(now.minusSeconds(600)),
                    Timestamp.from(now.minusSeconds(60 - i)));
        }
        mockIdp().failNextDeletes(1);

        assertThat(deleter.run(now)).isZero();
        assertThat(mockIdp().deletedSubjects()).isEmpty();

        assertThat(deleter.run(now)).isEqualTo(2);
        assertThat(mockIdp().deletedSubjects()).containsExactly("mock-gone-2", "mock-gone-3");

        assertThat(deleter.run(now.plus(Duration.ofMinutes(1)))).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM identity_deletion")).isZero();
        assertThat(count("SELECT count(*) FROM deletion_log WHERE idp_deleted_at IS NULL")).isZero();
    }

    /** TC-09 · AC-T184-4: IdP cấp mã danh tính mới cho cùng email. */
    @Test
    void registerAgainWithSameEmail_newEmptyAccount() throws Exception {
        Instant t0 = deletedButIdpFailed();
        assertThat(deleter.run(t0.plus(Duration.ofMinutes(2)))).isEqualTo(1);

        AccountService.CreateResult again = accountService.create(new AuthenticatedIdentity(SECOND_SUB, EMAIL, true,
                SignInMethod.GOOGLE, null, false, null, "Lan"), true, "mock-1", null);

        assertThat(again.created()).isTrue();
        assertThat(count("SELECT count(*) FROM trip WHERE account_id = ?", again.account().id())).isZero();
    }
}
