package com.aitravelplanner.planner.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyFaults;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.authed;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.awaitFinished;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createJob;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createTrip;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

/**
 * BUG-005 · Đua giữa {@code POST plan-jobs} và sửa chuyến đi, cả hai thứ tự commit: job chỉ tạo từ bản chuyến đi hợp lệ
 * lúc ghi job; sửa dữ liệu lập kế hoạch sau khi job đã tạo ⇒ job {@code cancelled trip_changed}, phương án bị bỏ.
 */
@WebLayerTest
class PlanJobTripRaceIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    IdempotencyFaults faults;

    @Autowired
    PlatformTransactionManager txManager;

    ExecutorService pool;

    @BeforeEach
    void setUp() {
        faults.clear();
        TestData.reset(jdbc);
        pool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void tearDown() {
        faults.clear();
        pool.shutdownNow();
        TestData.reset(jdbc);
    }

    Future<MockHttpServletResponse> postJob(String tripId) {
        return pool.submit(() -> mvc.perform(createJob(tripId, TOKEN_USER_A, UUID.randomUUID().toString()))
                .andReturn().getResponse());
    }

    /** Thứ tự 1: giao dịch tạo job (đang giữ khoá chuyến đi) chưa commit thì PATCH tới ⇒ PATCH chờ, rồi huỷ job. */
    @Test
    void jobCommitsFirst_patchWaits_thenCancelsJobTripChanged() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        faults.pauseBeforeCommit(inside, release);

        Future<MockHttpServletResponse> job = postJob(tripId);
        assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue();
        Future<MockHttpServletResponse> edit = pool.submit(() -> mvc.perform(
                        authed(patch(ApiPaths.TRIP_TRIP_BY_ID, tripId), TOKEN_USER_A)
                                .contentType(MediaType.parseMediaType("application/merge-patch+json"))
                                .content("{\"version\":1,\"budgetVnd\":8000000}"))
                .andReturn().getResponse());
        Thread.sleep(500);
        assertThat(edit.isDone()).as("PATCH phải chờ khoá chuyến đi").isFalse();

        release.countDown();
        MockHttpServletResponse created = job.get(10, TimeUnit.SECONDS);
        MockHttpServletResponse edited = edit.get(10, TimeUnit.SECONDS);

        assertThat(created.getStatus()).isEqualTo(202);
        assertThat(edited.getStatus()).isEqualTo(200);
        String jobId = JsonPath.read(created.getContentAsString(), "$.data.id");
        awaitFinished(mvc, jobId, TOKEN_USER_A);
        Map<String, Object> row = jdbc.queryForMap("SELECT status, cancel_reason FROM plan_job WHERE id = ?",
                UUID.fromString(jobId));
        assertThat(row.get("status")).isEqualTo("cancelled");
        assertThat(row.get("cancel_reason")).isEqualTo("trip_changed");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_option WHERE job_id = ?", Integer.class,
                UUID.fromString(jobId))).isZero();
        assertThat((Object) JsonPath.read(edited.getContentAsString(), "$.data.planning")).isNull();
    }

    /**
     * Thứ tự 2: giao dịch sửa chuyến đi (đang giữ dòng) chưa commit thì tạo job ⇒ tạo job chờ, rồi lập kế hoạch từ bản
     * chuyến đi mới. Giao dịch sửa được mô phỏng bằng lệnh UPDATE giữ khoá dòng như lúc {@code PATCH} flush.
     */
    @Test
    void tripEditCommitsFirst_jobWaits_thenPlansFromNewTrip() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        TransactionTemplate editTx = new TransactionTemplate(txManager);
        editTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Future<?> edit = pool.submit(() -> editTx.executeWithoutResult(s -> {
            jdbc.update("UPDATE trip SET budget_vnd = 8000000, version = version + 1, updated_at = now() WHERE id = ?",
                    UUID.fromString(tripId));
            locked.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

        Future<MockHttpServletResponse> job = postJob(tripId);
        Thread.sleep(500);
        assertThat(job.isDone()).as("tạo job phải chờ giao dịch sửa chuyến đi").isFalse();
        release.countDown();
        edit.get(10, TimeUnit.SECONDS);
        MockHttpServletResponse created = job.get(10, TimeUnit.SECONDS);

        assertThat(created.getStatus()).isEqualTo(202);
        String jobId = JsonPath.read(created.getContentAsString(), "$.data.id");
        String done = awaitFinished(mvc, jobId, TOKEN_USER_A);
        assertThat((String) JsonPath.read(done, "$.data.status")).isEqualTo("succeeded");
        Long budget = jdbc.queryForObject("SELECT (snapshot -> 'costEstimate' ->> 'budgetVnd')::bigint FROM plan_option "
                + "WHERE job_id = ? AND rank = 1", Long.class, UUID.fromString(jobId));
        assertThat(budget).isEqualTo(8_000_000L);
    }
}
