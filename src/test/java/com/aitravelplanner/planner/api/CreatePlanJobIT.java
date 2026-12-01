package com.aitravelplanner.planner.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.authed;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.awaitFinished;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.count;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createJob;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createTrip;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.insertJob;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-015 · FR-T015-1 → FR-T015-3 · AC-T015-1, 2, 6, 9 — {@code POST /planner/trips/{tripId}/plan-jobs}, {@code GET}. */
@WebLayerTest
class CreatePlanJobIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    @Test
    void create_returns202Queued_allElevenFields() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);

        String body = mvc.perform(createJob(tripId, TOKEN_USER_A, UUID.randomUUID().toString()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.tripId").value(tripId))
                .andExpect(jsonPath("$.data.kind").value("initial"))
                .andExpect(jsonPath("$.data.status").value("queued"))
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> data = JsonPath.read(body, "$.data");
        assertThat(data.keySet()).containsExactlyInAnyOrder("id", "tripId", "kind", "status", "stage", "optionCount",
                "failure", "cancelReason", "createdAt", "startedAt", "finishedAt");
        assertThat(data.get("stage")).isNull();
        assertThat(data.get("optionCount")).isNull();
        assertThat(data.get("failure")).isNull();
        assertThat(data.get("cancelReason")).isNull();
        assertThat((String) data.get("createdAt")).endsWith("Z");
        awaitFinished(mvc, (String) data.get("id"), TOKEN_USER_A);
    }

    @Test
    void sameKey_returnsSameJob_noSecondJob() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        String key = UUID.randomUUID().toString();

        String first = mvc.perform(createJob(tripId, TOKEN_USER_A, key))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String second = mvc.perform(createJob(tripId, TOKEN_USER_A, key))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();

        String id = JsonPath.read(first, "$.data.id");
        assertThat((String) JsonPath.read(second, "$.data.id")).isEqualTo(id);
        assertThat(count(jdbc, "SELECT count(*) FROM plan_job WHERE trip_id = ?", UUID.fromString(tripId)))
                .isEqualTo(1);
        awaitFinished(mvc, id, TOKEN_USER_A);
    }

    @Test
    void activeJobExists_otherKey_409WithActiveJobId() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        UUID active = insertJob(jdbc, tripId, "running");

        mvc.perform(createJob(tripId, TOKEN_USER_A, UUID.randomUUID().toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("PLANNER_JOB_ALREADY_RUNNING"))
                .andExpect(jsonPath("$.error.messageVi").value("Chuyến đi đang được tạo lịch trình, vui lòng chờ."))
                .andExpect(jsonPath("$.error.details.activeJobId").value(active.toString()));
        assertThat(count(jdbc, "SELECT count(*) FROM plan_job WHERE trip_id = ?", UUID.fromString(tripId)))
                .isEqualTo(1);
    }

    @Test
    void secondActiveJobForSameTrip_rejectedByDatabase() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        insertJob(jdbc, tripId, "queued");

        assertThatThrownBy(() -> insertJob(jdbc, tripId, "running"))
                .isInstanceOf(DataIntegrityViolationException.class);
        // Job đã kết thúc không chặn job mới.
        insertJob(jdbc, tripId, "failed");
    }

    @Test
    void otherUsersTripOrUnknownTrip_404TripNotFound() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);

        mvc.perform(createJob(tripId, TOKEN_USER_B, UUID.randomUUID().toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        mvc.perform(createJob("not-a-uuid", TOKEN_USER_A, UUID.randomUUID().toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        assertThat(count(jdbc, "SELECT count(*) FROM plan_job")).isZero();
    }

    @Test
    void missingIdempotencyKey_400() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);

        mvc.perform(createJob(tripId, TOKEN_USER_A, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_IDEMPOTENCY_KEY_REQUIRED"));
    }

    @Test
    void getOtherUsersJobOrUnknownJob_404PlanJobNotFound() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        UUID job = insertJob(jdbc, tripId, "failed");

        for (String[] call : new String[][]{{job.toString(), TOKEN_USER_B}, {UUID.randomUUID().toString(), TOKEN_USER_A},
                {"abc", TOKEN_USER_A}}) {
            mvc.perform(authed(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, call[0]), call[1]))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("PLANNER_JOB_NOT_FOUND"));
        }
        mvc.perform(authed(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, job.toString()), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(job.toString()));
    }

    @Test
    void newJob_discardsPendingOptionsOfPreviousJob() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        UUID old = insertJob(jdbc, tripId, "succeeded");
        jdbc.update("INSERT INTO plan_option (id, job_id, rank, kind, snapshot, created_at) "
                + "VALUES (?, ?, 1, 'valid', '{}'::jsonb, now())", UUID.randomUUID(), old);

        String body = mvc.perform(createJob(tripId, TOKEN_USER_A, UUID.randomUUID().toString()))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();

        assertThat(count(jdbc, "SELECT count(*) FROM plan_option WHERE job_id = ?", old)).isZero();
        awaitFinished(mvc, JsonPath.read(body, "$.data.id"), TOKEN_USER_A);
    }
}
