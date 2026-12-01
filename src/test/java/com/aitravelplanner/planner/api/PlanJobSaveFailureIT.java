package com.aitravelplanner.planner.api;

import com.aitravelplanner.planner.application.PlanJobRunner;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.awaitFinished;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createJob;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createTrip;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.insertJob;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BUG-004 · Pipeline xong nhưng giao dịch lưu kết quả thất bại: phương án rollback, job {@code failed
 * PLANNER_INTERNAL_ERROR} (giao dịch độc lập), không ghi đè job đã huỷ; chuyến đi tạo job mới được.
 */
@WebLayerTest
class PlanJobSaveFailureIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlanJobRunner runner;

    @Autowired
    com.aitravelplanner.planner.application.PlanJobRecovery recovery;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    /** Bản chụp không phải JSON ⇒ lệnh chèn {@code plan_option} (jsonb) lỗi một lần, như lỗi CSDL khi lưu kết quả. */
    static List<PlanJobRunner.NewOption> unsavable() {
        return List.of(new PlanJobRunner.NewOption(1, "valid", "{\"ok\":true}"),
                new PlanJobRunner.NewOption(2, "valid", "not-json"));
    }

    Map<String, Object> row(UUID job) {
        return jdbc.queryForMap("SELECT status, failure_code, finished_at FROM plan_job WHERE id = ?", job);
    }

    @Test
    void saveFails_optionsRolledBack_jobFailedInternal_newJobAllowed() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        UUID job = insertJob(jdbc, tripId, "queued");
        CountDownLatch done = new CountDownLatch(1);

        runner.start(job, PlanJobSaveFailureIT::unsavable, done::countDown);
        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();

        Map<String, Object> r = row(job);
        assertThat(r.get("status")).isEqualTo("failed");
        assertThat(r.get("failure_code")).isEqualTo("PLANNER_INTERNAL_ERROR");
        assertThat(r.get("finished_at")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_option WHERE job_id = ?", Integer.class, job))
                .isZero();

        // Không còn job đang chạy ⇒ tạo job mới được và chạy tới succeeded.
        String body = mvc.perform(createJob(tripId, TOKEN_USER_A, UUID.randomUUID().toString()))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String next = awaitFinished(mvc, JsonPath.read(body, "$.data.id"), TOKEN_USER_A);
        assertThat((String) JsonPath.read(next, "$.data.status")).isEqualTo("succeeded");
    }

    @Test
    void jobCancelledWhileRunning_thenSaveWouldFail_staysCancelled() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        UUID job = insertJob(jdbc, tripId, "queued");
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);

        runner.start(job, () -> {
            running.countDown();
            await(release);
            return unsavable();
        }, done::countDown);
        assertThat(running.await(5, TimeUnit.SECONDS)).isTrue();
        jdbc.update("UPDATE plan_job SET status = 'cancelled', cancel_reason = 'trip_changed', finished_at = now() "
                + "WHERE id = ?", job);
        release.countDown();
        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();

        Map<String, Object> r = row(job);
        assertThat(r.get("status")).isEqualTo("cancelled");
        assertThat(r.get("failure_code")).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_option WHERE job_id = ?", Integer.class, job))
                .isZero();
    }

    /**
     * Review: lưu kết quả lỗi và CSDL cũng không ghi được {@code failed} ⇒ job còn {@code running}. Quét định kỳ đánh
     * dấu job quá ngưỡng (timeout + biên) là {@code failed} để chuyến đi không bị chặn tới khi khởi động lại.
     */
    @Test
    void staleRunningJob_sweptToFailed_freshJobUntouched() throws Exception {
        String tripA = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        String tripB = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        UUID stale = insertJob(jdbc, tripA, "running");
        jdbc.update("UPDATE plan_job SET created_at = now() - interval '10 minutes' WHERE id = ?", stale);
        UUID fresh = insertJob(jdbc, tripB, "running");

        recovery.sweepStale();

        assertThat(row(stale).get("status")).isEqualTo("failed");
        assertThat(row(stale).get("failure_code")).isEqualTo("PLANNER_INTERNAL_ERROR");
        assertThat(row(fresh).get("status")).isEqualTo("running");
    }

    static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
