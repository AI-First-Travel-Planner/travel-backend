package com.aitravelplanner.trip.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * TASK-012 · FR-T012-3 → 5 · AC-T012-4 → 7 — {@code Trip.planning} lấy từ job thật; sửa chuyến đi huỷ job và bỏ
 * phương án; xoá chuyến đi khi job đang chạy.
 */
@WebLayerTest
class TripPlanningIT {

    static final MediaType MERGE_PATCH = MediaType.parseMediaType("application/merge-patch+json");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlanJobRunner runner;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A);
    }

    String createTrip() throws Exception {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        String json = "{\"destinationIds\":[\"01900000-0000-7000-8000-000000000002\"],\"startDate\":\"" + start
                + "\",\"endDate\":\"" + start.plusDays(1) + "\",\"budgetVnd\":9000000}";
        String body = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS))
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andReturn().getResponse().getContentAsString();
        assertThat((Object) JsonPath.read(body, "$.data.planning")).isNull();
        return JsonPath.read(body, "$.data.id");
    }

    String trip(String id) throws Exception {
        return mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, id))).andReturn().getResponse().getContentAsString();
    }

    int patchTrip(String id, String fields) throws Exception {
        int version = JsonPath.read(trip(id), "$.data.version");
        return mvc.perform(authed(patch(ApiPaths.TRIP_TRIP_BY_ID, id)).contentType(MERGE_PATCH)
                        .content("{\"version\":" + version + "," + fields + "}"))
                .andReturn().getResponse().getStatus();
    }

    UUID insertJob(String tripId, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at) VALUES (?, ?, 'initial', ?, now())",
                id, UUID.fromString(tripId), status);
        return id;
    }

    String startRealJob(String tripId) throws Exception {
        String body = mvc.perform(authed(post(ApiPaths.PLANNER_TRIP_PLAN_JOBS, tripId))
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn().getResponse().getContentAsString();
        String jobId = JsonPath.read(body, "$.data.id");
        long deadline = System.currentTimeMillis() + 20_000;
        while (true) {
            String s = jdbc.queryForObject("SELECT status FROM plan_job WHERE id = ?", String.class,
                    UUID.fromString(jobId));
            if (!s.equals("queued") && !s.equals("running")) {
                assertThat(s).isEqualTo("succeeded");
                return jobId;
            }
            assertThat(System.currentTimeMillis()).isLessThan(deadline);
            Thread.sleep(50);
        }
    }

    Map<String, Object> jobRow(String jobId) {
        return jdbc.queryForMap("SELECT status, cancel_reason, finished_at FROM plan_job WHERE id = ?",
                UUID.fromString(jobId));
    }

    int options(String jobId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM plan_option WHERE job_id = ?", Integer.class,
                UUID.fromString(jobId));
        return n == null ? 0 : n;
    }

    @Test
    void runningJob_planningRunning_inTripAndList() throws Exception {
        String id = createTrip();
        UUID job = insertJob(id, "running");

        String body = trip(id);
        assertThat((String) JsonPath.read(body, "$.data.planning.jobId")).isEqualTo(job.toString());
        assertThat((String) JsonPath.read(body, "$.data.planning.jobStatus")).isEqualTo("running");
        assertThat((Boolean) JsonPath.read(body, "$.data.planning.optionsPending")).isFalse();

        String other = createTrip();
        String list = mvc.perform(authed(get(ApiPaths.TRIP_TRIPS))).andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> items = JsonPath.read(list, "$.data");
        Map<String, Object> withJob = items.stream().filter(t -> id.equals(t.get("id"))).findFirst().orElseThrow();
        Map<String, Object> without = items.stream().filter(t -> other.equals(t.get("id"))).findFirst().orElseThrow();
        assertThat(withJob.get("planning")).isEqualTo(Map.of("jobId", job.toString(), "jobStatus", "running",
                "optionsPending", false));
        assertThat(without.get("planning")).isNull();
    }

    @Test
    void succeededJob_planningSucceededOptionsPending() throws Exception {
        String id = createTrip();
        String job = startRealJob(id);

        String body = trip(id);
        assertThat((String) JsonPath.read(body, "$.data.planning.jobId")).isEqualTo(job);
        assertThat((String) JsonPath.read(body, "$.data.planning.jobStatus")).isEqualTo("succeeded");
        assertThat((Boolean) JsonPath.read(body, "$.data.planning.optionsPending")).isTrue();
    }

    @Test
    void patchBudget_cancelsRunningJob_tripChanged_planningNull() throws Exception {
        String id = createTrip();
        UUID job = insertJob(id, "running");

        assertThat(patchTrip(id, "\"budgetVnd\":8000000")).isEqualTo(200);

        Map<String, Object> row = jobRow(job.toString());
        assertThat(row.get("status")).isEqualTo("cancelled");
        assertThat(row.get("cancel_reason")).isEqualTo("trip_changed");
        assertThat(row.get("finished_at")).isNotNull();
        assertThat((Object) JsonPath.read(trip(id), "$.data.planning")).isNull();
    }

    @Test
    void patchBudget_discardsPendingOptions_options410() throws Exception {
        String id = createTrip();
        String job = startRealJob(id);
        assertThat(options(job)).isPositive();

        assertThat(patchTrip(id, "\"budgetVnd\":8000000")).isEqualTo(200);

        assertThat(options(job)).isZero();
        assertThat((Object) JsonPath.read(trip(id), "$.data.planning")).isNull();
        String r = mvc.perform(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS, job))).andReturn().getResponse()
                .getContentAsString();
        assertThat((String) JsonPath.read(r, "$.error.code")).isEqualTo("PLANNER_OPTIONS_DISCARDED");
    }

    @Test
    void patchDatesDestinationsTravelers_cancel() throws Exception {
        for (String fields : List.of("\"endDate\":\"" + LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(12) + "\"",
                "\"destinationIds\":[\"01900000-0000-7000-8000-000000000003\"]", "\"travelerCount\":3")) {
            String id = createTrip();
            UUID job = insertJob(id, "queued");
            assertThat(patchTrip(id, fields)).as(fields).isEqualTo(200);
            assertThat(jobRow(job.toString()).get("status")).as(fields).isEqualTo("cancelled");
        }
    }

    @Test
    void patchInterestsOrTimesOrSameBudget_doesNotCancel() throws Exception {
        String id = createTrip();
        UUID job = insertJob(id, "running");

        assertThat(patchTrip(id, "\"interests\":[\"food\"]")).isEqualTo(200);
        assertThat(patchTrip(id, "\"departureTime\":\"09:00\"")).isEqualTo(200);
        assertThat(patchTrip(id, "\"budgetVnd\":9000000")).isEqualTo(200);

        assertThat(jobRow(job.toString()).get("status")).isEqualTo("running");
        assertThat((String) JsonPath.read(trip(id), "$.data.planning.jobStatus")).isEqualTo("running");
    }

    @Test
    void deleteTripWhileRunning_200_noRecordLeftAfterWorker() throws Exception {
        String id = createTrip();
        UUID job = insertJob(id, "queued");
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

        int status = mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, id))).andReturn().getResponse().getStatus();
        release.countDown();
        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();

        assertThat(status).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_job WHERE trip_id = ?", Integer.class,
                UUID.fromString(id))).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_option WHERE job_id = ?", Integer.class, job))
                .isZero();
    }
}
