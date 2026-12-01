package com.aitravelplanner.trip.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyFaults;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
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

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * BUG-003 · Idempotency-Key của {@code POST /trip/trips}: gửi lại sau khi gián đoạn ở ranh giới lưu chuyến ↔ chốt
 * idempotency, gửi đồng thời, khác nội dung. Postgres thật (Testcontainers); mọi ca xác nhận số chuyến bằng truy vấn DB.
 */
@WebLayerTest
class TripIdempotencyIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    IdempotencyFaults faults;

    @BeforeEach
    @AfterEach
    void reset() {
        faults.clear();
        TestData.reset(jdbc);
    }

    static String body(long budget) {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        return "{\"destinationIds\":[\"01900000-0000-7000-8000-000000000002\"],\"startDate\":\"" + start
                + "\",\"endDate\":\"" + start.plusDays(1) + "\",\"budgetVnd\":" + budget + "}";
    }

    static MockHttpServletRequestBuilder create(String key, String json) {
        return post(ApiPaths.TRIP_TRIPS)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A)
                .header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json);
    }

    MockHttpServletResponse send(String key, String json) throws Exception {
        MockHttpServletResponse r = mvc.perform(create(key, json)).andReturn().getResponse();
        evidence(r);
        return r;
    }

    /** Ghi bằng chứng vào system-out của báo cáo test: HTTP, mã lỗi hoặc id chuyến, header phát lại, số chuyến trong DB. */
    void evidence(MockHttpServletResponse r) throws Exception {
        String content = r.getContentAsString();
        String what = content.contains("\"error\"") ? JsonPath.read(content, "$.error.code")
                : content.contains("\"id\"") ? "tripId=" + JsonPath.read(content, "$.data.id") : content;
        System.out.println("EVIDENCE http=" + r.getStatus() + " " + what + " replayed="
                + r.getHeader(IdempotencyInterceptor.REPLAYED_HEADER) + " tripsInDb=" + trips());
    }

    int trips() {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM trip", Integer.class);
        return n == null ? 0 : n;
    }

    String state(String key) {
        return jdbc.queryForObject("SELECT state FROM idempotency_key WHERE idem_key = ?", String.class, key);
    }

    static String tripId(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.data.id");
    }

    static String errorCode(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.error.code");
    }

    /** Ca 1 — tạo bình thường rồi gửi lại cùng khoá, cùng nội dung. */
    @Test
    void case1_normalCreate_thenSameKeySameBody_replaysSameTrip() throws Exception {
        String key = UUID.randomUUID().toString();

        MockHttpServletResponse first = send(key, body(9_000_000L));
        MockHttpServletResponse again = send(key, body(9_000_000L));

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(first.getHeader(IdempotencyInterceptor.REPLAYED_HEADER)).isNull();
        assertThat(again.getStatus()).isEqualTo(201);
        assertThat(again.getHeader(IdempotencyInterceptor.REPLAYED_HEADER)).isEqualTo("true");
        assertThat(tripId(again)).isEqualTo(tripId(first));
        assertThat(again.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(trips()).isEqualTo(1);
    }

    /** Ca 2a — chết NGAY SAU khi chuyến đi commit, trước bước chốt của interceptor; gửi lại ⇒ đúng chuyến đã tạo. */
    @Test
    void case2a_crashAfterTripCommitted_retryReturnsCreatedTrip_oneTripInDb() throws Exception {
        String key = UUID.randomUUID().toString();
        faults.crashAfterCommit();

        MockHttpServletResponse crashed = send(key, body(9_000_000L));

        assertThat(crashed.getStatus()).isEqualTo(500);
        assertThat(trips()).isEqualTo(1);
        assertThat(state(key)).isEqualTo("completed");
        String storedId = jdbc.queryForObject("SELECT id::text FROM trip", String.class);

        MockHttpServletResponse retry = send(key, body(9_000_000L));

        assertThat(retry.getStatus()).isEqualTo(201);
        assertThat(retry.getHeader(IdempotencyInterceptor.REPLAYED_HEADER)).isEqualTo("true");
        assertThat(tripId(retry)).isEqualTo(storedId);
        assertThat(trips()).isEqualTo(1);
    }

    /**
     * Ca 2b — chết TRƯỚC khi giao dịch commit (không dọn dẹp): không có chuyến, bản ghi kẹt {@code in_progress};
     * trong thời hạn giữ chỗ ⇒ 409; hết hạn ⇒ lần gửi sau tạo đúng một chuyến, lần sau nữa phát lại.
     */
    @Test
    void case2b_crashBeforeCommit_noTrip_leaseExpires_retryCreatesExactlyOne() throws Exception {
        String key = UUID.randomUUID().toString();
        faults.crashBeforeCommit();

        MockHttpServletResponse crashed = send(key, body(9_000_000L));

        assertThat(crashed.getStatus()).isEqualTo(500);
        assertThat(trips()).isZero();
        assertThat(state(key)).isEqualTo("in_progress");

        MockHttpServletResponse whileLeased = send(key, body(9_000_000L));
        assertThat(whileLeased.getStatus()).isEqualTo(409);
        assertThat(errorCode(whileLeased)).isEqualTo("COMMON_IDEMPOTENCY_IN_PROGRESS");
        assertThat(trips()).isZero();

        jdbc.update("UPDATE idempotency_key SET lease_until = now() - interval '1 second' WHERE idem_key = ?", key);
        MockHttpServletResponse afterLease = send(key, body(9_000_000L));
        MockHttpServletResponse replay = send(key, body(9_000_000L));

        assertThat(afterLease.getStatus()).isEqualTo(201);
        assertThat(replay.getStatus()).isEqualTo(201);
        assertThat(replay.getHeader(IdempotencyInterceptor.REPLAYED_HEADER)).isEqualTo("true");
        assertThat(tripId(replay)).isEqualTo(tripId(afterLease));
        assertThat(trips()).isEqualTo(1);
    }

    /** Lỗi 5xx sau khi chuyến đã commit (có dọn dẹp) không được xoá bản ghi đã chốt ⇒ gửi lại không tạo trùng. */
    @Test
    void serverErrorAfterCommit_doesNotReleaseKey_noDuplicate() throws Exception {
        String key = UUID.randomUUID().toString();
        faults.failAfterCommit();

        assertThat(send(key, body(9_000_000L)).getStatus()).isEqualTo(500);
        MockHttpServletResponse retry = send(key, body(9_000_000L));

        assertThat(retry.getStatus()).isEqualTo(201);
        assertThat(trips()).isEqualTo(1);
    }

    /** Ca 3 — hai yêu cầu đồng thời cùng khoá, cùng nội dung. */
    @Test
    void case3_concurrentSameKeySameBody_oneTripOnly() throws Exception {
        String key = UUID.randomUUID().toString();
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        faults.pauseBeforeCommit(inside, release);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<MockHttpServletResponse> first = pool.submit(() -> send(key, body(9_000_000L)));
            assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue();

            MockHttpServletResponse second = send(key, body(9_000_000L));
            release.countDown();
            MockHttpServletResponse firstResponse = first.get(10, TimeUnit.SECONDS);

            assertThat(firstResponse.getStatus()).isEqualTo(201);
            assertThat(second.getStatus()).isEqualTo(409);
            assertThat(errorCode(second)).isEqualTo("COMMON_IDEMPOTENCY_IN_PROGRESS");
            assertThat(trips()).isEqualTo(1);

            MockHttpServletResponse after = send(key, body(9_000_000L));
            assertThat(after.getStatus()).isEqualTo(201);
            assertThat(tripId(after)).isEqualTo(tripId(firstResponse));
            assertThat(trips()).isEqualTo(1);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    /**
     * Request cũ mất quyền (giữ chỗ hết hạn, request mới đã giành) rồi mới dọn dẹp: không được chốt bản ghi của request
     * mới bằng response 409 của mình. Request mới vẫn tạo đúng một chuyến.
     */
    @Test
    void staleOwnerConflict_doesNotCompleteRecordTakenOver() throws Exception {
        staleOwnerScenario(false, 409, "COMMON_IDEMPOTENCY_IN_PROGRESS");
    }

    /** Như trên nhưng request cũ lỗi 5xx: bước dọn dẹp không được xoá bản ghi request mới đang giữ. */
    @Test
    void staleOwnerServerError_doesNotDeleteRecordTakenOver() throws Exception {
        staleOwnerScenario(true, 500, "COMMON_INTERNAL_ERROR");
    }

    void staleOwnerScenario(boolean oldFails, int oldStatus, String oldCode) throws Exception {
        String key = UUID.randomUUID().toString();
        CountDownLatch aInside = new CountDownLatch(1);
        CountDownLatch aRelease = new CountDownLatch(1);
        CountDownLatch bInside = new CountDownLatch(1);
        CountDownLatch bRelease = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            faults.pauseBeforeLock(aInside, aRelease, oldFails);
            Future<MockHttpServletResponse> a = pool.submit(() -> send(key, body(9_000_000L)));
            assertThat(aInside.await(10, TimeUnit.SECONDS)).isTrue();

            jdbc.update("UPDATE idempotency_key SET lease_until = now() - interval '1 second' WHERE idem_key = ?", key);
            String tokenA = jdbc.queryForObject("SELECT owner_token::text FROM idempotency_key WHERE idem_key = ?",
                    String.class, key);
            faults.pauseBeforeLock(bInside, bRelease, false);
            Future<MockHttpServletResponse> b = pool.submit(() -> send(key, body(9_000_000L)));
            assertThat(bInside.await(10, TimeUnit.SECONDS)).isTrue();
            String tokenB = jdbc.queryForObject("SELECT owner_token::text FROM idempotency_key WHERE idem_key = ?",
                    String.class, key);
            assertThat(tokenB).isNotEqualTo(tokenA);

            aRelease.countDown();
            MockHttpServletResponse oldResponse = a.get(10, TimeUnit.SECONDS);
            assertThat(oldResponse.getStatus()).isEqualTo(oldStatus);
            assertThat(errorCode(oldResponse)).isEqualTo(oldCode);
            // Bản ghi vẫn của request mới, còn in_progress — không bị chốt hay xoá bởi request cũ.
            assertThat(state(key)).isEqualTo("in_progress");
            assertThat(jdbc.queryForObject("SELECT owner_token::text FROM idempotency_key WHERE idem_key = ?",
                    String.class, key)).isEqualTo(tokenB);
            assertThat(trips()).isZero();

            bRelease.countDown();
            MockHttpServletResponse newResponse = b.get(10, TimeUnit.SECONDS);
            assertThat(newResponse.getStatus()).isEqualTo(201);
            assertThat(state(key)).isEqualTo("completed");
            assertThat(jdbc.queryForObject("SELECT response_status FROM idempotency_key WHERE idem_key = ?",
                    Integer.class, key)).isEqualTo(201);
            assertThat(trips()).isEqualTo(1);

            MockHttpServletResponse retry = send(key, body(9_000_000L));
            assertThat(retry.getStatus()).isEqualTo(201);
            assertThat(retry.getHeader(IdempotencyInterceptor.REPLAYED_HEADER)).isEqualTo("true");
            assertThat(tripId(retry)).isEqualTo(tripId(newResponse));
            assertThat(trips()).isEqualTo(1);
        } finally {
            aRelease.countDown();
            bRelease.countDown();
            pool.shutdownNow();
        }
    }

    /** Ca 4 — cùng khoá, khác nội dung. */
    @Test
    void case4_sameKeyDifferentBody_422Mismatch_noSecondTrip() throws Exception {
        String key = UUID.randomUUID().toString();
        assertThat(send(key, body(9_000_000L)).getStatus()).isEqualTo(201);

        MockHttpServletResponse other = send(key, body(5_000_000L));

        assertThat(other.getStatus()).isEqualTo(422);
        assertThat(errorCode(other)).isEqualTo("COMMON_IDEMPOTENCY_KEY_MISMATCH");
        assertThat(trips()).isEqualTo(1);
    }

    /** Bản ghi {@code in_progress} từ phiên bản cũ (không có {@code lease_until}): giữ 409 tới hết TTL, không giành quyền. */
    @Test
    void legacyInProgressWithoutLease_keeps409_noNewTrip() throws Exception {
        String key = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO idempotency_key (id, scope, method, path, idem_key, request_hash, state, created_at, "
                        + "expires_at) VALUES (?, ?, 'POST', ?, ?, 'old', 'in_progress', now() - interval '1 hour', "
                        + "now() + interval '23 hour')",
                UUID.randomUUID(), "sub:" + TestData.USER_A_SUB, ApiPaths.TRIP_TRIPS, key);

        MockHttpServletResponse r = send(key, body(9_000_000L));

        assertThat(r.getStatus()).isEqualTo(409);
        assertThat(errorCode(r)).isEqualTo("COMMON_IDEMPOTENCY_IN_PROGRESS");
        assertThat(trips()).isZero();
    }
}
