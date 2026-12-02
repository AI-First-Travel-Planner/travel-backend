package com.aitravelplanner.planner.api;

import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.planner.application.PlanJobRunner;
import com.aitravelplanner.planner.application.PlanPipeline;
import com.aitravelplanner.planner.application.PlannerExecutorConfig;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.awaitFinished;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createJob;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createTrip;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.insertJob;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BUG-007 · Nhiều job chạy song song không chờ nhau; thời hạn toàn job tính từ lúc tạo, gồm thời gian chờ; job đã hết giờ
 * hoặc bị huỷ không gọi AI thêm lần nào.
 */
@WebLayerTest
class PlanJobQueueIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlanJobRunner runner;

    @Autowired
    PlanPipeline pipeline;

    @Autowired
    @Qualifier(PlannerExecutorConfig.PLAN_JOB_EXECUTOR)
    ThreadPoolTaskExecutor executor;

    CountDownLatch release;
    Object originalTimeout;
    Object originalModel;

    @BeforeEach
    void setUp() {
        TestData.reset(jdbc);
        release = new CountDownLatch(1);
        originalTimeout = ReflectionTestUtils.getField(runner, "timeout");
        originalModel = ReflectionTestUtils.getField(pipeline, "model");
    }

    @AfterEach
    void tearDown() {
        release.countDown();
        ReflectionTestUtils.setField(runner, "timeout", originalTimeout);
        ReflectionTestUtils.setField(pipeline, "model", originalModel);
        TestData.reset(jdbc);
    }

    /** Chiếm hết thread lõi tới khi {@code release}; job giao sau đó phải chờ trong hàng đợi. */
    void occupyAllCoreThreads() throws InterruptedException {
        CountDownLatch busy = new CountDownLatch(executor.getCorePoolSize());
        for (int i = 0; i < executor.getCorePoolSize(); i++) {
            executor.execute(() -> {
                busy.countDown();
                await(release, 30);
            });
        }
        assertThat(busy.await(10, TimeUnit.SECONDS)).isTrue();
    }

    void setTimeout(long millis) {
        ReflectionTestUtils.setField(runner, "timeout", Duration.ofMillis(millis));
    }

    String statusOf(UUID job) {
        return jdbc.queryForObject("SELECT status FROM plan_job WHERE id = ?", String.class, job);
    }

    static List<PlanJobRunner.NewOption> oneOption() {
        return List.of(new PlanJobRunner.NewOption(1, "valid", "{}"));
    }

    @Test
    void eightJobs_allRunAtOnce_noneWaits() throws Exception {
        CountDownLatch started = new CountDownLatch(8);
        CountDownLatch done = new CountDownLatch(8);
        for (int i = 0; i < 8; i++) {
            UUID job = insertJob(jdbc, createTrip(mvc, TOKEN_USER_A, 9_000_000L), "queued");
            runner.start(job, () -> {
                started.countDown();
                await(release, 30);
                return oneOption();
            }, done::countDown);
        }

        assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
        release.countDown();
        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_job WHERE status = 'succeeded'", Integer.class))
                .isEqualTo(8);
    }

    @Test
    void waitsInQueueOverTimeout_failedTimeout_neverRuns() throws Exception {
        UUID job = insertJob(jdbc, createTrip(mvc, TOKEN_USER_A, 9_000_000L), "queued");
        occupyAllCoreThreads();
        setTimeout(500);
        AtomicInteger runs = new AtomicInteger();
        CountDownLatch done = new CountDownLatch(1);

        runner.start(job, () -> {
            runs.incrementAndGet();
            return oneOption();
        }, done::countDown);

        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        Map<String, Object> row = jdbc.queryForMap("SELECT status, failure_code FROM plan_job WHERE id = ?", job);
        assertThat(row.get("status")).isEqualTo("failed");
        assertThat(row.get("failure_code")).isEqualTo("PLANNER_TIMEOUT");
        release.countDown();
        awaitIdle();
        assertThat(runs).hasValue(0);
    }

    @Test
    void timedOutDuringFirstAiCall_noSecondCall() throws Exception {
        setTimeout(3_000);
        AtomicInteger calls = new AtomicInteger();
        ReflectionTestUtils.setField(pipeline, "model", (PlannerModel) request -> {
            calls.incrementAndGet();
            await(release, 10);
            throw new PlannerModel.PlannerModelException("down");
        });

        String body = awaitFinished(mvc, startJob(), TOKEN_USER_A);

        assertThat((String) JsonPath.read(body, "$.data.failure.code")).isEqualTo("PLANNER_TIMEOUT");
        release.countDown();
        awaitIdle();
        assertThat(calls).hasValue(1);
    }

    @Test
    void cancelledDuringFirstAiCall_noSecondCall_staysCancelled() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch inCall = new CountDownLatch(1);
        ReflectionTestUtils.setField(pipeline, "model", (PlannerModel) request -> {
            calls.incrementAndGet();
            inCall.countDown();
            await(release, 10);
            throw new PlannerModel.PlannerModelException("down");
        });

        UUID job = UUID.fromString(startJob());
        assertThat(inCall.await(10, TimeUnit.SECONDS)).isTrue();
        jdbc.update("UPDATE plan_job SET status = 'cancelled', cancel_reason = 'trip_changed', stage = NULL, "
                + "finished_at = now() WHERE id = ?", job);
        release.countDown();
        awaitIdle();

        assertThat(calls).hasValue(1);
        assertThat(statusOf(job)).isEqualTo("cancelled");
    }

    /** Chờ thread pool rảnh: phần việc đã chạy qua điểm thử lại. */
    void awaitIdle() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (executor.getActiveCount() > 0 || executor.getQueueSize() > 0) {
            assertThat(System.currentTimeMillis()).isLessThan(deadline);
            Thread.sleep(20);
        }
    }

    String startJob() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        String body = mvc.perform(createJob(tripId, TOKEN_USER_A, UUID.randomUUID().toString()))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    static void await(CountDownLatch latch, long seconds) {
        try {
            latch.await(seconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
