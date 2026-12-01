package com.aitravelplanner.planner.api;

import com.aitravelplanner.planner.application.PlanJobRunner;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createJob;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createTrip;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.getJob;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * BUG-003 (review PR #22) · Thread pool từ chối job SAU khi giao dịch tạo job đã commit: trạng thái {@code failed} phải
 * được ghi bằng giao dịch độc lập, không "tham gia" giao dịch vừa commit (ghi sẽ mất, job kẹt {@code queued}).
 */
@WebLayerTest
class PlanJobRejectedIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlanJobRunner runner;

    Object original;

    @BeforeEach
    void setUp() {
        TestData.reset(jdbc);
        original = ReflectionTestUtils.getField(runner, "executor");
        ReflectionTestUtils.setField(runner, "executor", new RejectingExecutor());
    }

    @AfterEach
    void tearDown() {
        ReflectionTestUtils.setField(runner, "executor", original);
        TestData.reset(jdbc);
    }

    @Test
    void executorRejectsAfterCommit_jobFailedInternalError_contractUnchanged() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);

        MockHttpServletResponse created = mvc.perform(createJob(tripId, TOKEN_USER_A, UUID.randomUUID().toString()))
                .andReturn().getResponse();

        assertThat(created.getStatus()).isEqualTo(202);
        String jobId = JsonPath.read(created.getContentAsString(), "$.data.id");
        assertThat((String) JsonPath.read(created.getContentAsString(), "$.data.status")).isEqualTo("queued");

        Map<String, Object> row = jdbc.queryForMap("SELECT status, failure_code, finished_at FROM plan_job WHERE id = ?",
                UUID.fromString(jobId));
        assertThat(row.get("status")).isEqualTo("failed");
        assertThat(row.get("failure_code")).isEqualTo("PLANNER_INTERNAL_ERROR");
        assertThat(row.get("finished_at")).isNotNull();

        String body = getJob(mvc, jobId, TOKEN_USER_A);
        assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("failed");
        assertThat((String) JsonPath.read(body, "$.data.failure.code")).isEqualTo("PLANNER_INTERNAL_ERROR");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_job WHERE trip_id = ? AND status IN ('queued','running')",
                Integer.class, UUID.fromString(tripId))).isZero();
    }

    /** Thread pool luôn từ chối (hàng đợi đầy). */
    static final class RejectingExecutor extends ThreadPoolTaskExecutor {
        @Override
        public void execute(Runnable task) {
            throw new TaskRejectedException("queue full (test)");
        }
    }
}
