package com.aitravelplanner.planner.api;

import com.aitravelplanner.planner.application.PlanJobRecovery;
import com.aitravelplanner.planner.application.PlanJobRunner;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.authed;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.awaitFinished;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.count;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createJob;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createTrip;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.getJob;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.insertJob;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-015 · FR-T015-4 → FR-T015-6 · AC-T015-3, 4, 5, 7, 8 — vòng đời job chạy nền với AI mock. */
@WebLayerTest
class PlanJobLifecycleIT {

    static final List<String> STAGES = List.of("analyzing_request", "loading_place_data", "generating_candidates",
            "validating_and_costing");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlanJobRunner runner;

    @Autowired
    PlanJobRecovery recovery;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    String startJob(long budget) throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, budget);
        String body = mvc.perform(createJob(tripId, TOKEN_USER_A, UUID.randomUUID().toString()))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    @Test
    void job_runsThroughStages_succeeded_optionsSaved() throws Exception {
        String jobId = startJob(9_000_000L);
        List<String> seen = new ArrayList<>();
        long deadline = System.currentTimeMillis() + 20_000;
        String body;
        while (true) {
            body = getJob(mvc, jobId, TOKEN_USER_A);
            String stage = JsonPath.read(body, "$.data.stage");
            if (stage != null && (seen.isEmpty() || !seen.get(seen.size() - 1).equals(stage))) {
                seen.add(stage);
            }
            String s = JsonPath.read(body, "$.data.status");
            if (!s.equals("queued") && !s.equals("running")) {
                break;
            }
            assertThat(System.currentTimeMillis()).isLessThan(deadline);
            Thread.sleep(20);
        }

        // Job mock chạy nhanh nên có thể không bắt được stage nào; stage nào bắt được phải đúng thứ tự.
        // (AssertJ containsSubsequence với danh sách rỗng báo lỗi — từng làm CI đỏ khi không bắt được stage.)
        assertThat(STAGES).containsAll(seen);
        assertThat(seen.stream().map(STAGES::indexOf).toList()).isSorted();
        assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("succeeded");
        assertThat((Integer) JsonPath.read(body, "$.data.optionCount")).isBetween(1, 3);
        assertThat((Object) JsonPath.read(body, "$.data.stage")).isNull();
        assertThat((Object) JsonPath.read(body, "$.data.failure")).isNull();
        assertThat((String) JsonPath.read(body, "$.data.startedAt")).endsWith("Z");
        assertThat((String) JsonPath.read(body, "$.data.finishedAt")).endsWith("Z");

        int optionCount = JsonPath.read(body, "$.data.optionCount");
        UUID job = UUID.fromString(jobId);
        assertThat(count(jdbc, "SELECT count(*) FROM plan_option WHERE job_id = ?", job)).isEqualTo(optionCount);
        assertThat(jdbc.queryForList("SELECT rank FROM plan_option WHERE job_id = ? ORDER BY rank", Integer.class, job))
                .containsExactly(java.util.stream.IntStream.rangeClosed(1, optionCount).boxed().toArray(Integer[]::new));
        String snapshot = jdbc.queryForObject("SELECT snapshot::text FROM plan_option WHERE job_id = ? AND rank = 1",
                String.class, job);
        assertThat((Integer) JsonPath.read(snapshot, "$.calendarDays")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(snapshot, "$.days.length()")).isEqualTo(2);
        assertThat((String) JsonPath.read(snapshot, "$.timezone")).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat((Boolean) JsonPath.read(snapshot, "$.costEstimate.isEstimate")).isTrue();
        assertThat((String) JsonPath.read(snapshot, "$.days[0].activities[0].startTime")).matches("\\d{2}:\\d{2}");
        Map<String, Object> place = JsonPath.read(snapshot, "$.days[0].activities[0].place");
        assertThat(place).containsKeys("id", "destinationId", "type", "name", "openingHours", "visitDuration", "price");
    }

    /** TASK-140 TC-06: chuyến mẫu 1 ngày ⇒ ba nhịp; {@code 1000005} ⇒ hai phương án khác nhịp. */
    @Test
    void task140_tc06_oneDayMock_pacesByBudget() throws Exception {
        assertThat(savedPaces(9_000_000L)).containsExactly("packed", "balanced", "relaxed");
        assertThat(savedPaces(1_000_005L)).hasSize(2).doesNotContainNull().doesNotHaveDuplicates();
    }

    private List<String> savedPaces(long budget) throws Exception {
        String body = mvc.perform(createJob(createTrip(mvc, TOKEN_USER_A, budget, 1), TOKEN_USER_A,
                        UUID.randomUUID().toString()))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String jobId = JsonPath.read(body, "$.data.id");
        assertThat((String) JsonPath.read(awaitFinished(mvc, jobId, TOKEN_USER_A), "$.data.status"))
                .isEqualTo("succeeded");
        return jdbc.queryForList("SELECT snapshot ->> 'pace' FROM plan_option WHERE job_id = ? ORDER BY rank",
                String.class, UUID.fromString(jobId));
    }

    @Test
    void mockBudget1000001_failedAiUnavailable_noOptions() throws Exception {
        String jobId = startJob(1_000_001L);

        String body = awaitFinished(mvc, jobId, TOKEN_USER_A);

        assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("failed");
        assertThat((String) JsonPath.read(body, "$.data.failure.code")).isEqualTo("PLANNER_AI_UNAVAILABLE");
        assertThat((String) JsonPath.read(body, "$.data.failure.messageVi")).isEqualTo(
                "Chưa tạo được lịch trình do dịch vụ AI đang lỗi. Lịch trình đã lưu (nếu có) được giữ nguyên.");
        assertThat((String) JsonPath.read(body, "$.data.failure.messageEn")).isEqualTo(
                "Could not generate itineraries: AI service error. Your saved itinerary is unchanged.");
        assertThat((Object) JsonPath.read(body, "$.data.optionCount")).isNull();
        assertThat(count(jdbc, "SELECT count(*) FROM plan_option WHERE job_id = ?", UUID.fromString(jobId))).isZero();
    }

    @Test
    void mockBudget1000002_failedNoOption() throws Exception {
        String body = awaitFinished(mvc, startJob(1_000_002L), TOKEN_USER_A);

        assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("failed");
        assertThat((String) JsonPath.read(body, "$.data.failure.code")).isEqualTo("PLANNER_NO_OPTION");
    }

    @Test
    void restart_marksQueuedAndRunningJobsFailed() throws Exception {
        String tripA = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        String tripB = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        UUID queued = insertJob(jdbc, tripA, "queued");
        UUID running = insertJob(jdbc, tripB, "running");

        int recovered = recovery.recover();

        assertThat(recovered).isGreaterThanOrEqualTo(2);
        for (UUID id : List.of(queued, running)) {
            String body = getJob(mvc, id.toString(), TOKEN_USER_A);
            assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("failed");
            assertThat((String) JsonPath.read(body, "$.data.failure.code")).isEqualTo("PLANNER_INTERNAL_ERROR");
            assertThat((String) JsonPath.read(body, "$.data.finishedAt")).endsWith("Z");
        }
    }

    @Test
    void tripDeletedWhileRunning_noRecordLeft() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        UUID job = insertJob(jdbc, tripId, "queued");
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);

        runner.start(job, () -> {
            started.countDown();
            await(release);
            return List.of(new PlanJobRunner.NewOption(1, "valid", "{}"));
        }, done::countDown);
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        mvc.perform(authed(delete(com.aitravelplanner.common.api.ApiPaths.TRIP_TRIP_BY_ID, tripId), TOKEN_USER_A))
                .andExpect(status().isOk());
        release.countDown();
        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();

        assertThat(count(jdbc, "SELECT count(*) FROM plan_job WHERE trip_id = ?", UUID.fromString(tripId))).isZero();
        assertThat(count(jdbc, "SELECT count(*) FROM plan_option WHERE job_id = ?", job)).isZero();
    }

    @Test
    void overTimeout_failedTimeout_lateResultDropped() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        UUID job = insertJob(jdbc, tripId, "queued");
        Duration original = (Duration) ReflectionTestUtils.getField(runner, "timeout");
        ReflectionTestUtils.setField(runner, "timeout", Duration.ofMillis(500));
        CountDownLatch lateDone = new CountDownLatch(1);
        try {
            runner.start(job, () -> {
                sleep(2_000);
                lateDone.countDown();
                return List.of(new PlanJobRunner.NewOption(1, "valid", "{}"));
            }, () -> { });

            String body = awaitFinished(mvc, job.toString(), TOKEN_USER_A);
            assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("failed");
            assertThat((String) JsonPath.read(body, "$.data.failure.code")).isEqualTo("PLANNER_TIMEOUT");
            assertThat(lateDone.await(5, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(300);
            assertThat(count(jdbc, "SELECT count(*) FROM plan_option WHERE job_id = ?", job)).isZero();
            assertThat((String) JsonPath.read(getJob(mvc, job.toString(), TOKEN_USER_A), "$.data.status"))
                    .isEqualTo("failed");
        } finally {
            ReflectionTestUtils.setField(runner, "timeout", original);
        }
    }

    static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
