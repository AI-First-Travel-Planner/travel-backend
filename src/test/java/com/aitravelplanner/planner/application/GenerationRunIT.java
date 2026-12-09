package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.api.ApiPaths;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** TASK-037 · FR-T037-1 → 5 · TC-05 → TC-08: bảng {@code generation_run} với job thật (AI mock). */
@WebLayerTest
class GenerationRunIT {

    static final String DA_NANG = "01900000-0000-7000-8000-000000000002";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    GenerationRunCleanupJob cleanup;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString());
    }

    /** Tạo chuyến Đà Nẵng 2 ngày, chạy job tới khi xong; trả {tripId, jobId}. */
    String[] runJob() throws Exception {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(7);
        String tripJson = "{\"destinationIds\":[\"" + DA_NANG + "\"],\"startDate\":\"" + start + "\",\"endDate\":\""
                + start.plusDays(1) + "\",\"budgetVnd\":9000000,\"travelerCount\":2}";
        String trip = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS)).contentType(MediaType.APPLICATION_JSON)
                .content(tripJson)).andReturn().getResponse().getContentAsString();
        String tripId = JsonPath.read(trip, "$.data.id");
        String job = mvc.perform(authed(post(ApiPaths.PLANNER_TRIP_PLAN_JOBS, tripId))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn().getResponse().getContentAsString();
        String jobId = JsonPath.read(job, "$.data.id");
        long deadline = System.currentTimeMillis() + 20_000;
        String status;
        do {
            Thread.sleep(100);
            status = JsonPath.read(mvc.perform(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, jobId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                    .andReturn().getResponse().getContentAsString(), "$.data.status");
        } while ((status.equals("queued") || status.equals("running")) && System.currentTimeMillis() < deadline);
        assertThat(status).isEqualTo("succeeded");
        return new String[] {tripId, jobId};
    }

    int rows(String jobId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM generation_run WHERE job_id = ?", Integer.class,
                UUID.fromString(jobId));
        return n == null ? 0 : n;
    }

    @Test
    void tc05_realJob_oneRowWithPromptModelCommitCandidatesOutput() throws Exception {
        String jobId = runJob()[1];

        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT attempt, prompt_version, model_id, app_commit, status, error,
                       cardinality(candidate_place_ids) AS candidates, raw_output IS NOT NULL AS has_output,
                       jsonb_exists(latency_ms, 'total') AS has_total
                FROM generation_run WHERE job_id = ?""", UUID.fromString(jobId));
        assertThat(rows).hasSize(1);
        Map<String, Object> row = rows.get(0);
        assertThat(((Number) row.get("attempt")).intValue()).isEqualTo(1);
        assertThat(row.get("prompt_version")).isEqualTo("mock");
        assertThat(row.get("model_id")).isEqualTo("mock");
        assertThat((String) row.get("app_commit")).isNotBlank();
        assertThat(row.get("status")).isEqualTo("succeeded");
        assertThat(row.get("error")).isNull();
        assertThat(((Number) row.get("candidates")).intValue()).isPositive();
        assertThat(row.get("has_output")).isEqualTo(true);
        assertThat(row.get("has_total")).isEqualTo(true);
    }

    @Test
    void tc06_tripDeleted_rowsDeleted() throws Exception {
        String[] ids = runJob();
        assertThat(rows(ids[1])).isEqualTo(1);

        jdbc.update("DELETE FROM trip WHERE id = ?", UUID.fromString(ids[0]));

        assertThat(rows(ids[1])).isZero();
    }

    @Test
    void tc07_cleanup_deletesRowsOlderThan30Days_keepsRecent() throws Exception {
        String jobId = runJob()[1];
        jdbc.update("""
                INSERT INTO generation_run (id, job_id, attempt, prompt_version, model_id, app_commit,
                                            candidate_place_ids, latency_ms, status, created_at)
                VALUES (gen_random_uuid(), ?, 2, 'mock', 'mock', 'unknown', '{}', '{"model": 1}', 'failed',
                        now() - interval '31 days')""", UUID.fromString(jobId));
        assertThat(rows(jobId)).isEqualTo(2);

        int deleted = cleanup.deleteExpired();

        assertThat(deleted).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT attempt FROM generation_run WHERE job_id = ?", Integer.class,
                UUID.fromString(jobId))).containsExactly(1);
    }

    @Test
    void tc08_noPersonalDataColumns() {
        List<String> columns = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns WHERE table_name = 'generation_run'""",
                String.class);

        assertThat(columns).isNotEmpty();
        assertThat(columns).noneMatch(c -> c.contains("email") || c.contains("name") || c.contains("uid")
                || c.contains("account"));
    }
}
