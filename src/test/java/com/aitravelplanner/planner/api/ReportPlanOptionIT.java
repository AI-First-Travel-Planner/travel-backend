package com.aitravelplanner.planner.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.authed;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.awaitFinished;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createJob;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createTrip;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.insertJob;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-019 · FR-T019-1 → 5 · AC-T019-1 → 6, 8 — {@code POST /planner/plan-jobs/{jobId}/options/{optionId}/report}
 * ({@code itinerary-api.md} v0.4 §2.5). Phần xoá theo chủ (AC-T019-7) ở {@code DeleteAccountIT}, {@code DeleteTripIT}.
 */
@WebLayerTest
class ReportPlanOptionIT {

    /** Đường dẫn theo contract §2.5, viết nguyên văn để kiểm cả hằng trong {@code ApiPaths}. */
    static final String REPORT = "/api/app/v1/planner/plan-jobs/{jobId}/options/{optionId}/report";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager txManager;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    record Job(String tripId, String jobId, List<String> optionIds) {
    }

    Job succeededJob() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        String body = mvc.perform(createJob(tripId, TOKEN_USER_A, UUID.randomUUID().toString()))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String jobId = JsonPath.read(body, "$.data.id");
        String done = awaitFinished(mvc, jobId, TOKEN_USER_A);
        assertThat((String) JsonPath.read(done, "$.data.status")).isEqualTo("succeeded");
        String options = mvc.perform(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS, jobId), TOKEN_USER_A))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(options, "$.data[*].id");
        return new Job(tripId, jobId, ids);
    }

    static MockHttpServletRequestBuilder report(Object jobId, Object optionId, String token, String key, String body) {
        MockHttpServletRequestBuilder b = authed(post(REPORT, jobId, optionId), token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        return key == null ? b : b.header(IdempotencyInterceptor.HEADER, key);
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    MockHttpServletResponse report(Job job, String body) throws Exception {
        return send(report(job.jobId(), job.optionIds().get(0), TOKEN_USER_A, UUID.randomUUID().toString(), body));
    }

    static String code(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.error.code");
    }

    static String data(MockHttpServletResponse r, String field) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.data." + field);
    }

    int reports() {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM plan_option_report", Integer.class);
        return n == null ? 0 : n;
    }

    void selectOption(Job job, String optionId) throws Exception {
        String body = "{\"jobId\":\"" + job.jobId() + "\",\"optionId\":\"" + optionId + "\"}";
        mvc.perform(authed(post(ApiPaths.ITINERARY_TRIP_SELECTION, job.tripId()), TOKEN_USER_A)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    /** TC-1 · AC-T019-1. */
    @Test
    void firstReport_201_storedWithTripJobSnapshotAndReason() throws Exception {
        Job job = succeededJob();
        String optionId = job.optionIds().get(0);
        Instant before = Instant.now();

        MockHttpServletResponse r = report(job, "{\"reason\":\"Ngày 2 lịch quá dày, có chỗ đã đóng cửa.\"}");

        assertThat(r.getStatus()).isEqualTo(201);
        Map<String, Object> data = JsonPath.read(r.getContentAsString(), "$.data");
        assertThat(data.keySet()).containsExactlyInAnyOrder("reportId", "tripId", "optionId", "createdAt");
        assertThat(data.get("tripId")).isEqualTo(job.tripId());
        assertThat(data.get("optionId")).isEqualTo(optionId);
        assertThat((String) data.get("createdAt")).endsWith("Z");
        assertThat(Instant.parse((String) data.get("createdAt"))).isAfterOrEqualTo(before.minusSeconds(1));

        Map<String, Object> row = jdbc.queryForMap("SELECT account_id, trip_id, job_id, option_id, reason, "
                + "option_snapshot->>'id' AS snap_id, option_snapshot->>'jobId' AS snap_job, "
                + "jsonb_typeof(option_snapshot->'days') AS days_type FROM plan_option_report WHERE id = ?::uuid",
                data.get("reportId"));
        assertThat(row.get("trip_id").toString()).isEqualTo(job.tripId());
        assertThat(row.get("job_id").toString()).isEqualTo(job.jobId());
        assertThat(row.get("option_id").toString()).isEqualTo(optionId);
        assertThat(row.get("snap_id")).isEqualTo(optionId);
        assertThat(row.get("snap_job")).isEqualTo(job.jobId());
        assertThat(row.get("days_type")).isEqualTo("array");
        assertThat(row.get("reason")).isEqualTo("Ngày 2 lịch quá dày, có chỗ đã đóng cửa.");
        assertThat(row.get("account_id")).isNotNull();
    }

    /** TC-2 · AC-T019-2. */
    @Test
    void report_doesNotChangeOptionsOrJob() throws Exception {
        Job job = succeededJob();
        String optionsBefore = mvc.perform(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS, job.jobId()), TOKEN_USER_A))
                .andReturn().getResponse().getContentAsString();
        String jobBefore = PlanJobTestSupport.getJob(mvc, job.jobId(), TOKEN_USER_A);

        assertThat(report(job, "{}").getStatus()).isEqualTo(201);

        assertThat(mvc.perform(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS, job.jobId()), TOKEN_USER_A))
                .andReturn().getResponse().getContentAsString()).isEqualTo(optionsBefore);
        assertThat(PlanJobTestSupport.getJob(mvc, job.jobId(), TOKEN_USER_A)).isEqualTo(jobBefore);
    }

    /** TC-3 · AC-T019-3. */
    @Test
    void reportAgain_otherKey_200_sameReport_reasonNotOverwritten() throws Exception {
        Job job = succeededJob();
        MockHttpServletResponse first = report(job, "{\"reason\":\"lần đầu\"}");
        assertThat(first.getStatus()).isEqualTo(201);

        MockHttpServletResponse again = report(job, "{\"reason\":\"lần hai\"}");

        assertThat(again.getStatus()).isEqualTo(200);
        assertThat(data(again, "reportId")).isEqualTo(data(first, "reportId"));
        assertThat(data(again, "createdAt")).isEqualTo(data(first, "createdAt"));
        assertThat(reports()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT reason FROM plan_option_report", String.class)).isEqualTo("lần đầu");
    }

    /** TC-4 · AC-T019-3 — báo cáo có sẵn thắng việc phương án đã bị bỏ. */
    @Test
    void reportAgain_afterOptionsDiscarded_200_snapshotKept() throws Exception {
        Job job = succeededJob();
        MockHttpServletResponse first = report(job, "{}");
        assertThat(first.getStatus()).isEqualTo(201);
        selectOption(job, job.optionIds().get(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_option WHERE job_id = ?::uuid", Integer.class,
                job.jobId())).isZero();

        MockHttpServletResponse again = report(job, "{}");

        assertThat(again.getStatus()).isEqualTo(200);
        assertThat(data(again, "reportId")).isEqualTo(data(first, "reportId"));
        assertThat(jdbc.queryForObject("SELECT option_snapshot->>'id' FROM plan_option_report", String.class))
                .isEqualTo(job.optionIds().get(0));
    }

    /** TC-5 · AC-T019-6. */
    @Test
    void firstReport_afterOptionsDiscarded_410_nothingStored() throws Exception {
        Job job = succeededJob();
        selectOption(job, job.optionIds().get(0));

        MockHttpServletResponse r = report(job, "{}");

        assertThat(r.getStatus()).isEqualTo(410);
        assertThat(code(r)).isEqualTo("PLANNER_OPTIONS_DISCARDED");
        assertThat(reports()).isZero();
    }

    /**
     * Review TASK-019: chọn phương án (giữ khoá ghi chuyến đi rồi xoá phương án) đang chạy khi báo lần đầu ⇒ báo cáo
     * chờ chọn phương án commit rồi trả {@code 410}, không ghi báo cáo cho phương án đã bị bỏ.
     */
    @Test
    void firstReport_whileSelectionHoldsTripLock_waitsThen410() throws Exception {
        Job job = succeededJob();
        CountDownLatch locked = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> selection = pool.submit(() -> new TransactionTemplate(txManager).executeWithoutResult(s -> {
                jdbc.queryForList("SELECT id FROM trip WHERE id = ?::uuid FOR UPDATE", job.tripId());
                locked.countDown();
                try {
                    Thread.sleep(1_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                jdbc.update("DELETE FROM plan_option WHERE job_id = ?::uuid", job.jobId());
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

            MockHttpServletResponse r = report(job, "{}");

            selection.get(10, TimeUnit.SECONDS);
            assertThat(r.getStatus()).isEqualTo(410);
            assertThat(code(r)).isEqualTo("PLANNER_OPTIONS_DISCARDED");
            assertThat(reports()).isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    /** Review TASK-019: chuyến đi bị xoá trong lúc báo ⇒ {@code 404}, không {@code 500} vì vướng FK. */
    @Test
    void firstReport_whileTripBeingDeleted_404() throws Exception {
        Job job = succeededJob();
        CountDownLatch locked = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> deletion = pool.submit(() -> new TransactionTemplate(txManager).executeWithoutResult(s -> {
                jdbc.queryForList("SELECT id FROM trip WHERE id = ?::uuid FOR UPDATE", job.tripId());
                locked.countDown();
                try {
                    Thread.sleep(1_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                jdbc.update("DELETE FROM trip WHERE id = ?::uuid", job.tripId());
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

            MockHttpServletResponse r = report(job, "{}");

            deletion.get(10, TimeUnit.SECONDS);
            assertThat(r.getStatus()).isEqualTo(404);
            assertThat(code(r)).isEqualTo("PLANNER_OPTION_NOT_FOUND");
            assertThat(reports()).isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    /** TC-6 · AC-T019-4. */
    @Test
    void concurrentReports_twoKeys_oneRow_201And200SameReport() throws Exception {
        Job job = succeededJob();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<MockHttpServletResponse> results = new ArrayList<>();
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return report(job, "{}");
                }));
            }
            go.countDown();
            for (Future<MockHttpServletResponse> f : futures) {
                results.add(f.get(20, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(results).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(201, 200);
        assertThat(data(results.get(0), "reportId")).isEqualTo(data(results.get(1), "reportId"));
        assertThat(reports()).isEqualTo(1);
    }

    /** TC-7 · AC-T019-5 · FR-T019-3. */
    @Test
    void reason_validation() throws Exception {
        Job job = succeededJob();
        String optionA = job.optionIds().get(0);

        MockHttpServletResponse tooLong = report(job, "{\"reason\":\"" + "a".repeat(1001) + "\"}");
        assertThat(tooLong.getStatus()).isEqualTo(422);
        assertThat(code(tooLong)).isEqualTo("PLANNER_REPORT_INVALID");
        assertThat((List<String>) JsonPath.read(tooLong.getContentAsString(), "$.error.details.fieldErrors[*].field"))
                .containsExactly("reason");
        assertThat((List<String>) JsonPath.read(tooLong.getContentAsString(), "$.error.details.fieldErrors[*].code"))
                .containsExactly("PLANNER_REPORT_REASON_TOO_LONG");

        MockHttpServletResponse notString = report(job, "{\"reason\":5}");
        assertThat(notString.getStatus()).isEqualTo(422);
        assertThat(code(notString)).isEqualTo("PLANNER_REPORT_INVALID");
        assertThat((List<String>) JsonPath.read(notString.getContentAsString(), "$.error.details.fieldErrors[*].code"))
                .containsExactly("PLANNER_REPORT_INVALID");
        assertThat(reports()).isZero();

        // 1.000 ký tự có dấu (code point), cắt khoảng trắng hai đầu trước khi đếm
        String exact = "ệ".repeat(1000);
        MockHttpServletResponse ok = report(job, "{\"reason\":\"  " + exact + "  \"}");
        assertThat(ok.getStatus()).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT reason FROM plan_option_report WHERE option_id = ?::uuid",
                String.class, optionA)).isEqualTo(exact);
    }

    /** TC-7 · FR-T019-3 — lý do rỗng, chỉ khoảng trắng hoặc thiếu ⇒ lưu {@code null}. */
    @Test
    void blankOrMissingReason_storedAsNull() throws Exception {
        Job job = succeededJob();
        assertThat(job.optionIds()).hasSizeGreaterThanOrEqualTo(1);
        String optionId = job.optionIds().get(0);

        MockHttpServletResponse blank = send(report(job.jobId(), optionId, TOKEN_USER_A,
                UUID.randomUUID().toString(), "{\"reason\":\"   \"}"));
        assertThat(blank.getStatus()).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT reason FROM plan_option_report", String.class)).isNull();

        jdbc.update("DELETE FROM plan_option_report");
        MockHttpServletResponse empty = send(report(job.jobId(), optionId, TOKEN_USER_A,
                UUID.randomUUID().toString(), "{}"));
        assertThat(empty.getStatus()).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT reason FROM plan_option_report", String.class)).isNull();
    }

    /** TC-8 · AC-T019-6 · R-03. */
    @Test
    void notFound_cases_404() throws Exception {
        Job job = succeededJob();
        String optionId = job.optionIds().get(0);
        Job other = succeededJob();
        UUID running = insertJob(jdbc, createTrip(mvc, TOKEN_USER_A, 9_000_000L), "running");

        List<MockHttpServletResponse> responses = List.of(
                // job của tài khoản khác
                send(report(job.jobId(), optionId, TOKEN_USER_B, UUID.randomUUID().toString(), "{}")),
                // optionId của job khác
                send(report(job.jobId(), other.optionIds().get(0), TOKEN_USER_A, UUID.randomUUID().toString(), "{}")),
                // id hỏng
                send(report("not-a-uuid", optionId, TOKEN_USER_A, UUID.randomUUID().toString(), "{}")),
                send(report(job.jobId(), "not-a-uuid", TOKEN_USER_A, UUID.randomUUID().toString(), "{}")),
                // job đang chạy
                send(report(running, UUID.randomUUID(), TOKEN_USER_A, UUID.randomUUID().toString(), "{}")));

        for (MockHttpServletResponse r : responses) {
            assertThat(r.getStatus()).isEqualTo(404);
            assertThat(code(r)).isEqualTo("PLANNER_OPTION_NOT_FOUND");
        }
        assertThat(reports()).isZero();
    }

    /** Báo cáo có sẵn nhưng {@code jobId} trên path sai ⇒ {@code 404}, không lộ báo cáo. */
    @Test
    void existingReport_wrongJobInPath_404() throws Exception {
        Job job = succeededJob();
        Job other = succeededJob();
        assertThat(report(job, "{}").getStatus()).isEqualTo(201);

        MockHttpServletResponse r = send(report(other.jobId(), job.optionIds().get(0), TOKEN_USER_A,
                UUID.randomUUID().toString(), "{}"));

        assertThat(r.getStatus()).isEqualTo(404);
        assertThat(code(r)).isEqualTo("PLANNER_OPTION_NOT_FOUND");
    }

    /** TC-9 · AC-T019-6. */
    @Test
    void cancelledJob_410() throws Exception {
        UUID cancelled = insertJob(jdbc, createTrip(mvc, TOKEN_USER_A, 9_000_000L), "cancelled");

        MockHttpServletResponse r = send(report(cancelled, UUID.randomUUID(), TOKEN_USER_A,
                UUID.randomUUID().toString(), "{}"));

        assertThat(r.getStatus()).isEqualTo(410);
        assertThat(code(r)).isEqualTo("PLANNER_OPTIONS_DISCARDED");
    }

    /** TC-10 · AC-T019-8. */
    @Test
    void sameKeySameBody_replays201_oneRow_missingKey400() throws Exception {
        Job job = succeededJob();
        String optionId = job.optionIds().get(0);
        String key = UUID.randomUUID().toString();

        MockHttpServletResponse first = send(report(job.jobId(), optionId, TOKEN_USER_A, key, "{\"reason\":\"x\"}"));
        MockHttpServletResponse replay = send(report(job.jobId(), optionId, TOKEN_USER_A, key, "{\"reason\":\"x\"}"));

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(replay.getStatus()).isEqualTo(201);
        assertThat(replay.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(reports()).isEqualTo(1);

        MockHttpServletResponse noKey = send(report(job.jobId(), optionId, TOKEN_USER_A, null, "{}"));
        assertThat(noKey.getStatus()).isEqualTo(400);
        assertThat(code(noKey)).isEqualTo("COMMON_IDEMPOTENCY_KEY_REQUIRED");
    }
}
