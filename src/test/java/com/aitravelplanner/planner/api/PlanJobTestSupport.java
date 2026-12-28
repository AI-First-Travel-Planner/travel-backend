package com.aitravelplanner.planner.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.jayway.jsonpath.JsonPath;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Thao tác dùng chung cho IT của TASK-015. */
final class PlanJobTestSupport {

    static final String DA_NANG = "01900000-0000-7000-8000-000000000002";

    private PlanJobTestSupport() {
    }

    static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    /** Chuyến đi 2 ngày Đà Nẵng bắt đầu sau 10 ngày; {@code budget} chọn kịch bản mock (TASK-011 §6). */
    static String createTrip(MockMvc mvc, String token, long budget) throws Exception {
        return createTrip(mvc, token, budget, 2);
    }

    static String createTrip(MockMvc mvc, String token, long budget, int days) throws Exception {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        String json = "{\"destinationIds\":[\"" + DA_NANG + "\"],\"startDate\":\"" + start + "\",\"endDate\":\""
                + start.plusDays(days - 1L) + "\",\"budgetVnd\":" + budget + ",\"travelerCount\":2}";
        String response = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    static MockHttpServletRequestBuilder createJob(String tripId, String token, String key) {
        MockHttpServletRequestBuilder b = authed(post(ApiPaths.PLANNER_TRIP_PLAN_JOBS, tripId), token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}");
        return key == null ? b : b.header(IdempotencyInterceptor.HEADER, key);
    }

    static String getJob(MockMvc mvc, String jobId, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, jobId), token))
                .andReturn().getResponse().getContentAsString();
    }

    /** Hỏi trạng thái tới khi kết thúc (tối đa 20 giây); trả body cuối. */
    static String awaitFinished(MockMvc mvc, String jobId, String token) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        while (true) {
            String body = getJob(mvc, jobId, token);
            String status = JsonPath.read(body, "$.data.status");
            if (!status.equals("queued") && !status.equals("running")) {
                return body;
            }
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("job not finished: " + body);
            }
            Thread.sleep(100);
        }
    }

    /** Chèn job trực tiếp vào CSDL (dựng trạng thái khó tạo qua API). */
    static UUID insertJob(JdbcTemplate jdbc, String tripId, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at) VALUES (?, ?, 'initial', ?, now())",
                id, UUID.fromString(tripId), status);
        return id;
    }

    static int count(JdbcTemplate jdbc, String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
