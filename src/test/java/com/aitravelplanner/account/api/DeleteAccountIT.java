package com.aitravelplanner.account.api;

import com.aitravelplanner.account.application.IdentityDeleter;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.planner.application.PlanJobRunner;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** TASK-017 · FR-T017-3 → 6, 8 · AC-T017-4 → 8 — {@code DELETE /account/me}. TASK-019 AC-T019-7: báo cáo phương án. */
@WebLayerTest
class DeleteAccountIT {

    static final String SUB = TestData.GOOGLE_NEW_SUB;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    IdentityProvider identityProvider;

    @Autowired
    PlanJobRunner runner;

    @Autowired
    IdentityDeleter identityDeleter;

    MockIdentityProvider mockIdp() {
        return (MockIdentityProvider) identityProvider;
    }

    @BeforeEach
    @AfterEach
    void reset() {
        jdbc.execute("DROP TRIGGER IF EXISTS tg_fail_deletion_log ON deletion_log");
        jdbc.execute("DROP TRIGGER IF EXISTS tg_fail_identity_deletion ON identity_deletion");
        TestData.reset(jdbc);
        mockIdp().resetDeletions();
    }

    static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    static String code(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.error.code");
    }

    static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    MockHttpServletResponse deleteMe(String token) throws Exception {
        return send(authed(delete(ApiPaths.ACCOUNT_ME), token));
    }

    int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    /** Đăng ký google-new, tạo 2 chuyến đi, hồ sơ, job + phương án, lịch trình. Trả id tài khoản. */
    UUID registeredWithData() throws Exception {
        MockHttpServletResponse created = send(authed(post(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(AccountApiTestSupport.CONSENT_OK));
        assertThat(created.getStatus()).isEqualTo(201);
        UUID accountId = UUID.fromString(JsonPath.read(created.getContentAsString(), "$.data.id"));
        assertThat(send(authed(put(ApiPaths.ACCOUNT_TRAVEL_PROFILE), TOKEN_GOOGLE_NEW)
                .contentType(MediaType.APPLICATION_JSON).content("{\"age\":30}")).getStatus()).isEqualTo(200);
        List<UUID> trips = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10 + i);
            String json = "{\"destinationIds\":[\"01900000-0000-7000-8000-000000000002\"],\"startDate\":\"" + start
                    + "\",\"endDate\":\"" + start.plusDays(1) + "\",\"budgetVnd\":5000000}";
            MockHttpServletResponse r = send(authed(post(ApiPaths.TRIP_TRIPS), TOKEN_GOOGLE_NEW)
                    .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON).content(json));
            assertThat(r.getStatus()).isEqualTo(201);
            trips.add(UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.id")));
        }
        UUID job = UUID.randomUUID();
        jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at) VALUES (?, ?, 'initial', 'succeeded', now())",
                job, trips.get(0));
        jdbc.update("INSERT INTO plan_option (id, job_id, rank, kind, snapshot, created_at) "
                + "VALUES (?, ?, 1, 'valid', '{}'::jsonb, now())", UUID.randomUUID(), job);
        // TASK-019: báo cáo phương án gắn tài khoản và chuyến đi (AC-T019-7)
        jdbc.update("INSERT INTO plan_option_report (id, account_id, trip_id, job_id, option_id, option_snapshot, "
                + "reason, created_at) VALUES (?, ?, ?, ?, ?, '{}'::jsonb, 'lý do', now())",
                UUID.randomUUID(), accountId, trips.get(0), job, UUID.randomUUID());
        UUID itinerary = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary (id, trip_id, version, source_option_kind, source_option_id, timezone, "
                + "unscheduled_suggestions, lodging_options, selected_at, updated_at) "
                + "VALUES (?, ?, 1, 'valid', ?, 'Asia/Ho_Chi_Minh', '[]'::jsonb, '[]'::jsonb, now(), now())",
                itinerary, trips.get(1), UUID.randomUUID());
        jdbc.update("INSERT INTO itinerary_day (id, itinerary_id, day_date, day_index, destination_id, "
                + "is_intercity_travel_day, dining_options) VALUES (?, ?, current_date, 1, "
                + "'01900000-0000-7000-8000-000000000002', false, '[]'::jsonb)", UUID.randomUUID(), itinerary);
        return accountId;
    }

    void assertNoDataLeft(UUID accountId) {
        assertThat(count("SELECT count(*) FROM account WHERE id = ?", accountId)).isZero();
        assertThat(count("SELECT count(*) FROM account WHERE firebase_uid = ?", SUB)).isZero();
        assertThat(count("SELECT count(*) FROM consent WHERE account_id = ?", accountId)).isZero();
        assertThat(count("SELECT count(*) FROM travel_profile WHERE account_id = ?", accountId)).isZero();
        assertThat(count("SELECT count(*) FROM trip WHERE account_id = ?", accountId)).isZero();
        assertThat(count("SELECT count(*) FROM plan_job")).isZero();
        assertThat(count("SELECT count(*) FROM plan_option")).isZero();
        assertThat(count("SELECT count(*) FROM plan_option_report WHERE account_id = ?", accountId)).isZero();
        assertThat(count("SELECT count(*) FROM itinerary")).isZero();
        assertThat(count("SELECT count(*) FROM itinerary_day")).isZero();
        assertThat(count("SELECT count(*) FROM idempotency_key WHERE scope = ?", "sub:" + SUB)).isZero();
        assertThat(count("SELECT count(*) FROM revoked_token WHERE account_id = ?", accountId)).isZero();
    }

    @Test
    void delete_200_allDataGone_idpDeleted_logHasHashOnly() throws Exception {
        UUID accountId = registeredWithData();
        assertThat(count("SELECT count(*) FROM idempotency_key WHERE scope = ?", "sub:" + SUB)).isPositive();
        // dữ liệu của tài khoản khác không bị đụng
        int userATrips = count("SELECT count(*) FROM account WHERE firebase_uid = ?", TestData.USER_A_SUB);

        MockHttpServletResponse r = deleteMe(TOKEN_GOOGLE_NEW);

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.data.deletedAt")).isNotBlank();
        assertNoDataLeft(accountId);
        assertThat(mockIdp().deletedSubjects()).containsExactly(SUB);
        List<Map<String, Object>> log = jdbc.queryForList("SELECT * FROM deletion_log");
        assertThat(log).hasSize(1);
        assertThat(log.get(0).get("account_hash")).isEqualTo(sha256(SUB));
        assertThat(log.get(0).get("requested_via")).isEqualTo("app");
        assertThat(log.get(0).get("idp_deleted_at")).isNotNull();
        assertThat(log.get(0).toString()).doesNotContain("google-new@example.com");
        assertThat(count("SELECT count(*) FROM account WHERE firebase_uid = ?", TestData.USER_A_SUB))
                .isEqualTo(userATrips);
    }

    @Test
    void idpFails_503_dataAlreadyDeleted_retry200_thenIdempotent() throws Exception {
        UUID accountId = registeredWithData();
        mockIdp().failNextDeletes(1);

        MockHttpServletResponse first = deleteMe(TOKEN_GOOGLE_NEW);

        assertThat(first.getStatus()).isEqualTo(503);
        assertThat(code(first)).isEqualTo("COMMON_SERVICE_UNAVAILABLE");
        assertNoDataLeft(accountId);
        assertThat(jdbc.queryForObject("SELECT idp_deleted_at FROM deletion_log", Object.class)).isNull();

        MockHttpServletResponse retry = deleteMe(TOKEN_GOOGLE_NEW);
        assertThat(retry.getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT idp_deleted_at FROM deletion_log", Object.class)).isNotNull();
        assertThat(mockIdp().deletedSubjects()).containsExactly(SUB);

        MockHttpServletResponse third = deleteMe(TOKEN_GOOGLE_NEW);
        assertThat(third.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(third.getContentAsString(), "$.data.deletedAt"))
                .isEqualTo(JsonPath.read(retry.getContentAsString(), "$.data.deletedAt"));
        assertThat(count("SELECT count(*) FROM deletion_log")).isEqualTo(1);
    }

    @Test
    void afterDelete_oldTokenCannotRecreateOrRead() throws Exception {
        registeredWithData();
        assertThat(deleteMe(TOKEN_GOOGLE_NEW).getStatus()).isEqualTo(200);

        MockHttpServletResponse recreate = send(authed(post(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(AccountApiTestSupport.CONSENT_OK));
        assertThat(recreate.getStatus()).isEqualTo(401);
        assertThat(code(recreate)).isEqualTo("AUTH_SESSION_REVOKED");
        MockHttpServletResponse trips = send(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_GOOGLE_NEW));
        assertThat(trips.getStatus()).isEqualTo(401);
        assertThat(code(trips)).isEqualTo("AUTH_SESSION_REVOKED");
        assertThat(count("SELECT count(*) FROM account WHERE firebase_uid = ?", SUB)).isZero();
    }

    @Test
    void concurrentDeletes_both200_oneLogRow() throws Exception {
        registeredWithData();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    return deleteMe(TOKEN_GOOGLE_NEW).getStatus();
                }));
            }
            go.countDown();
            for (Future<Integer> f : results) {
                assertThat(f.get(20, TimeUnit.SECONDS)).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT count(*) FROM deletion_log")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM account WHERE firebase_uid = ?", SUB)).isZero();
        assertThat(mockIdp().deletedSubjects()).isNotEmpty().allMatch(SUB::equals);
    }

    @Test
    void dbWriteFails_500_nothingDeleted_idpNotCalled() throws Exception {
        UUID accountId = registeredWithData();
        jdbc.execute("CREATE OR REPLACE FUNCTION fail_deletion_log() RETURNS trigger AS $$ "
                + "BEGIN RAISE EXCEPTION 'simulated write failure'; END; $$ LANGUAGE plpgsql");
        jdbc.execute("CREATE TRIGGER tg_fail_deletion_log BEFORE INSERT ON deletion_log "
                + "FOR EACH ROW EXECUTE FUNCTION fail_deletion_log()");

        MockHttpServletResponse r = deleteMe(TOKEN_GOOGLE_NEW);

        assertThat(r.getStatus()).isEqualTo(500);
        assertThat(count("SELECT count(*) FROM account WHERE id = ?", accountId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM trip WHERE account_id = ?", accountId)).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM idempotency_key WHERE scope = ?", "sub:" + SUB)).isPositive();
        assertThat(mockIdp().deletedSubjects()).isEmpty();

        jdbc.execute("DROP TRIGGER tg_fail_deletion_log ON deletion_log");
        assertThat(deleteMe(TOKEN_GOOGLE_NEW).getStatus()).isEqualTo(200);
        assertNoDataLeft(accountId);
    }

    @Test
    void deleteWhileJobRunning_noJobRowsAfterRunnerFinishes() throws Exception {
        registeredWithData();
        UUID trip = jdbc.queryForObject("SELECT t.id FROM trip t JOIN account a ON a.id = t.account_id "
                + "WHERE a.firebase_uid = ? ORDER BY t.start_date LIMIT 1", UUID.class, SUB);
        UUID job = UUID.randomUUID();
        jdbc.update("DELETE FROM plan_job WHERE trip_id = ?", trip);
        jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at) VALUES (?, ?, 'initial', 'queued', now())",
                job, trip);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        runner.start(job, () -> {
            started.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return List.of(new PlanJobRunner.NewOption(1, "valid", "{}"));
        }, done::countDown);
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

        int status = deleteMe(TOKEN_GOOGLE_NEW).getStatus();
        release.countDown();
        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();

        assertThat(status).isEqualTo(200);
        assertThat(count("SELECT count(*) FROM plan_job WHERE id = ?", job)).isZero();
        assertThat(count("SELECT count(*) FROM plan_option WHERE job_id = ?", job)).isZero();
    }

    @Test
    void unregisteredIdentity_403_noLog() throws Exception {
        MockHttpServletResponse r = deleteMe(TOKEN_GOOGLE_NEW);
        assertThat(r.getStatus()).isEqualTo(403);
        assertThat(code(r)).isEqualTo("ACCOUNT_NOT_REGISTERED");
        assertThat(count("SELECT count(*) FROM deletion_log")).isZero();
        assertThat(mockIdp().deletedSubjects()).isEmpty();
    }

    /** Review TASK-017: tài khoản bị tạo lại (đua với lần xoá trước) vẫn xoá được, bước IdP chạy lại. */
    @Test
    void accountRecreatedAfterDeletion_deletableAgain() throws Exception {
        registeredWithData();
        assertThat(deleteMe(TOKEN_GOOGLE_NEW).getStatus()).isEqualTo(200);
        // dựng lại dòng tài khoản như request đăng ký đang bay commit sau lần xoá
        jdbc.update("INSERT INTO account (id, firebase_uid, email, email_verification, sign_in_methods, created_at, "
                + "updated_at) VALUES (?, ?, 'google-new@example.com', 'not_required', "
                + "ARRAY['google']::varchar(32)[], now(), now())", UUID.randomUUID(), SUB);

        MockHttpServletResponse again = deleteMe(TOKEN_GOOGLE_NEW);

        assertThat(again.getStatus()).isEqualTo(200);
        assertThat(count("SELECT count(*) FROM account WHERE firebase_uid = ?", SUB)).isZero();
        assertThat(count("SELECT count(*) FROM deletion_log")).isEqualTo(1);
        assertThat(mockIdp().deletedSubjects()).containsExactly(SUB, SUB);
    }

    /** TASK-184 TC-10 · AC-T184-5. */
    @Test
    void deleted_noFirebaseUidLeftAnywhere() throws Exception {
        registeredWithData();

        assertThat(deleteMe(TOKEN_GOOGLE_NEW).getStatus()).isEqualTo(200);

        assertThat(count("SELECT count(*) FROM identity_deletion")).isZero();
        assertThat(count("SELECT count(*) FROM account WHERE firebase_uid = ?", SUB)).isZero();
        assertThat(count("SELECT count(*) FROM idempotency_key WHERE scope LIKE ?", "%" + SUB + "%")).isZero();
    }

    /** TASK-184 TC-11 · AC-T184-6. */
    @Test
    void enqueueFails_500_nothingDeleted_idpNotCalled() throws Exception {
        UUID accountId = registeredWithData();
        jdbc.execute("CREATE OR REPLACE FUNCTION fail_identity_deletion() RETURNS trigger AS $$ "
                + "BEGIN RAISE EXCEPTION 'simulated write failure'; END; $$ LANGUAGE plpgsql");
        jdbc.execute("CREATE TRIGGER tg_fail_identity_deletion BEFORE INSERT ON identity_deletion "
                + "FOR EACH ROW EXECUTE FUNCTION fail_identity_deletion()");

        assertThat(deleteMe(TOKEN_GOOGLE_NEW).getStatus()).isEqualTo(500);

        assertThat(count("SELECT count(*) FROM account WHERE id = ?", accountId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM trip WHERE account_id = ?", accountId)).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM deletion_log")).isZero();
        assertThat(mockIdp().deletedSubjects()).isEmpty();
    }

    /** TASK-184 TC-12 · AC-T184-7: dòng kẹt từ trước V46 không có hàng chờ, app gọi lại thì được đưa vào. */
    @Test
    void stuckBeforeQueueExisted_callAgainFails_queuedThenFinishedByDeleter() throws Exception {
        registeredWithData();
        mockIdp().failNextDeletes(2);
        assertThat(deleteMe(TOKEN_GOOGLE_NEW).getStatus()).isEqualTo(503);
        jdbc.update("DELETE FROM identity_deletion");

        assertThat(deleteMe(TOKEN_GOOGLE_NEW).getStatus()).isEqualTo(503);

        assertThat(count("SELECT count(*) FROM identity_deletion WHERE firebase_uid = ?", SUB)).isEqualTo(1);
        assertThat(identityDeleter.run(Instant.now().plus(Duration.ofMinutes(3)))).isEqualTo(1);
        assertThat(mockIdp().deletedSubjects()).containsExactly(SUB);
        assertThat(count("SELECT count(*) FROM identity_deletion")).isZero();
        assertThat(count("SELECT count(*) FROM deletion_log WHERE idp_deleted_at IS NOT NULL")).isEqualTo(1);
    }

    @Test
    void otherAccountsUnaffected() throws Exception {
        registeredWithData();
        assertThat(deleteMe(TOKEN_GOOGLE_NEW).getStatus()).isEqualTo(200);
        assertThat(send(authed(get(ApiPaths.ACCOUNT_ME), TOKEN_USER_A)).getStatus()).isEqualTo(200);
    }
}
