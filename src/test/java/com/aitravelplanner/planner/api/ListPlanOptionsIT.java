package com.aitravelplanner.planner.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.authed;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.awaitFinished;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createJob;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createTrip;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.insertJob;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-012 · FR-T012-1, 2 · AC-T012-1 → 3 — {@code GET /planner/plan-jobs/{jobId}/options}. */
@WebLayerTest
class ListPlanOptionsIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    MockHttpServletResponse options(String jobId, String token, String query) throws Exception {
        return mvc.perform(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS + query, jobId), token))
                .andReturn().getResponse();
    }

    String succeededJob(String tripId) throws Exception {
        String body = mvc.perform(createJob(tripId, TOKEN_USER_A, UUID.randomUUID().toString()))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String jobId = JsonPath.read(body, "$.data.id");
        String done = awaitFinished(mvc, jobId, TOKEN_USER_A);
        assertThat((String) JsonPath.read(done, "$.data.status")).isEqualTo("succeeded");
        return jobId;
    }

    static String code(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.error.code");
    }

    @Test
    void succeededJob_optionsByRank_allPlanOptionFields() throws Exception {
        String jobId = succeededJob(createTrip(mvc, TOKEN_USER_A, 9_000_000L));
        int optionCount = jdbc.queryForObject("SELECT option_count FROM plan_job WHERE id = ?", Integer.class,
                UUID.fromString(jobId));

        MockHttpServletResponse r = options(jobId, TOKEN_USER_A, "");

        assertThat(r.getStatus()).isEqualTo(200);
        String json = r.getContentAsString();
        List<Map<String, Object>> data = JsonPath.read(json, "$.data");
        assertThat(data).hasSize(optionCount);
        assertThat(data).extracting(o -> o.get("rank")).isSorted()
                .containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, optionCount).boxed().toList());
        assertThat(data.get(0).keySet()).containsExactlyInAnyOrder("id", "jobId", "rank", "pace", "kind", "violations",
                "calendarDays", "timezone", "days", "unscheduledSuggestions", "lodgingOptions", "costEstimate",
                "createdAt");
        assertThat(data).allSatisfy(o -> {
            assertThat(o.get("jobId")).isEqualTo(jobId);
            assertThat(o.get("kind")).isEqualTo("valid");
            assertThat((List<?>) o.get("violations")).isEmpty();
            assertThat(o.get("timezone")).isEqualTo("Asia/Ho_Chi_Minh");
        });
        Map<String, Object> cost = JsonPath.read(json, "$.data[0].costEstimate");
        assertThat(cost).containsKeys("totalVnd", "overBudgetVnd", "isIncomplete");
        assertThat((String) JsonPath.read(json, "$.data[0].days[0].activities[0].startTime")).matches("\\d{2}:\\d{2}");
        assertThat((Integer) JsonPath.read(json, "$.pagination.total")).isEqualTo(optionCount);
        assertThat((Integer) JsonPath.read(json, "$.pagination.limit")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(json, "$.pagination.offset")).isEqualTo(0);

        // Không có hạn tự xoá: đọc lại vẫn còn (AC-BE-33.5).
        assertThat(options(jobId, TOKEN_USER_A, "").getStatus()).isEqualTo(200);
    }

    /** TASK-140 TC-04 · AC-T140-2: chuyến mẫu 1 ngày đủ ba nhịp, {@code pace} theo thứ tự {@code rank}. */
    @Test
    void task140_tc04_newJob_paceInRankOrder() throws Exception {
        String jobId = succeededJob(createTrip(mvc, TOKEN_USER_A, 9_000_000L, 1));

        String json = options(jobId, TOKEN_USER_A, "").getContentAsString();

        assertThat((List<Integer>) JsonPath.read(json, "$.data[*].rank")).containsExactly(1, 2, 3);
        assertThat((List<String>) JsonPath.read(json, "$.data[*].pace"))
                .containsExactly("packed", "balanced", "relaxed");
    }

    /**
     * TASK-140 TC-05 · AC-T140-3: phương án lưu trước v0.14, xếp theo ngân sách, bản chụp không có {@code pace} ⇒ trả
     * khoá {@code pace} là {@code null}, giữ {@code rank} đã lưu.
     */
    @Test
    void task140_tc05_legacySnapshot_paceNull_rankKept() throws Exception {
        String jobId = succeededJob(createTrip(mvc, TOKEN_USER_A, 9_000_000L, 1));
        UUID job = UUID.fromString(jobId);
        List<String> ids = JsonPath.read(options(jobId, TOKEN_USER_A, "").getContentAsString(), "$.data[*].id");
        jdbc.update("DELETE FROM plan_option WHERE job_id = ? AND rank = 2", job);
        jdbc.update("UPDATE plan_option SET rank = 2 WHERE job_id = ? AND rank = 1", job);
        jdbc.update("UPDATE plan_option SET rank = 1 WHERE job_id = ? AND rank = 3", job);
        jdbc.update("UPDATE plan_option SET snapshot = snapshot - 'pace' WHERE job_id = ?", job);

        List<Map<String, Object>> data = JsonPath.read(options(jobId, TOKEN_USER_A, "").getContentAsString(), "$.data");

        assertThat(data).extracting(o -> o.get("id")).containsExactly(ids.get(2), ids.get(0));
        assertThat(data).extracting(o -> o.get("rank")).containsExactly(1, 2);
        assertThat(data).allSatisfy(o -> assertThat(o).containsEntry("pace", null));
    }

    /** TASK-032 TC-03: đường vẽ lưu trong bản chụp không lộ ra danh sách phương án ({@code Leg} không có field này). */
    @Test
    void task032_tc03_snapshotPolylineNotExposed() throws Exception {
        String jobId = succeededJob(createTrip(mvc, TOKEN_USER_A, 9_000_000L));
        jdbc.update("""
                UPDATE plan_option SET snapshot = jsonb_set(snapshot, '{days,0,legs}', '[{"id":"01900000-0000-7000-8000-0000000a2001",
                  "scope":"intracity","routeStatus":"available","encodedPolyline":"_p~iF~ps|U"}]'::jsonb)
                WHERE job_id = ?""", UUID.fromString(jobId));

        MockHttpServletResponse r = options(jobId, TOKEN_USER_A, "");

        assertThat(r.getStatus()).isEqualTo(200);
        String json = r.getContentAsString();
        assertThat((List<String>) JsonPath.read(json, "$.data[*].days[0].legs[0].routeStatus")).isNotEmpty()
                .containsOnly("available");
        assertThat(json).doesNotContain("encodedPolyline").doesNotContain("_p~iF~ps|U");
    }

    /** TASK-028 TC-09: mọi phương án có lựa chọn lưu trú/ăn uống từ dữ liệu, giống nhau giữa các phương án. */
    @Test
    void tc09_everyOptionHasSameStayChoices() throws Exception {
        String jobId = succeededJob(createTrip(mvc, TOKEN_USER_A, 9_000_000L));

        String json = options(jobId, TOKEN_USER_A, "").getContentAsString();

        List<Object> lodging = JsonPath.read(json, "$.data[*].lodgingOptions");
        List<Object> dining = JsonPath.read(json, "$.data[*].days[*].diningOptions");
        assertThat(lodging).isNotEmpty().allSatisfy(l -> assertThat(l).isEqualTo(lodging.get(0)));
        assertThat((List<?>) lodging.get(0)).hasSize(1);
        List<String> lodgingIds = JsonPath.read(json, "$.data[0].lodgingOptions[0].choices[*].place.id");
        assertThat(lodgingIds).isNotEmpty().hasSizeLessThanOrEqualTo(3);
        List<String> types = JsonPath.read(json, "$.data[*].days[*].diningOptions[*].place.type");
        assertThat(types).isNotEmpty().containsOnly("dining");
        assertThat(dining).allSatisfy(d -> assertThat((List<?>) d).hasSizeLessThanOrEqualTo(3));
        List<Boolean> topFlags = JsonPath.read(json, "$.data[*].days[*].diningOptions[0].isUsedForCost");
        assertThat(topFlags).isNotEmpty().containsOnly(true);
    }

    /** Chuyến 1 ngày: chuyến 2 ngày có thứ Hai thì dữ liệu giả không đủ nơi cho hai phương án (BUG-016). */
    @Test
    void limitOffset_pagesByRank_outOfRange422() throws Exception {
        String jobId = succeededJob(createTrip(mvc, TOKEN_USER_A, 9_000_000L, 1));
        int optionCount = jdbc.queryForObject("SELECT option_count FROM plan_job WHERE id = ?", Integer.class,
                UUID.fromString(jobId));
        assertThat(optionCount).isGreaterThanOrEqualTo(2);

        MockHttpServletResponse page = options(jobId, TOKEN_USER_A, "?limit=1&offset=1");
        assertThat(page.getStatus()).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(page.getContentAsString(), "$.data")).hasSize(1);
        assertThat((Integer) JsonPath.read(page.getContentAsString(), "$.data[0].rank")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(page.getContentAsString(), "$.pagination.total")).isEqualTo(optionCount);

        for (String q : List.of("?limit=4", "?limit=0", "?offset=3", "?offset=-1")) {
            MockHttpServletResponse bad = options(jobId, TOKEN_USER_A, q);
            assertThat(bad.getStatus()).as(q).isEqualTo(422);
            assertThat(code(bad)).isEqualTo("COMMON_VALIDATION_FAILED");
        }
    }

    @Test
    void notSucceeded_409NotCompleted() throws Exception {
        String tripA = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        String tripB = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        UUID running = insertJob(jdbc, tripA, "running");
        UUID failed = insertJob(jdbc, tripB, "failed");

        for (UUID job : List.of(running, failed)) {
            MockHttpServletResponse r = options(job.toString(), TOKEN_USER_A, "");
            assertThat(r.getStatus()).isEqualTo(409);
            assertThat(code(r)).isEqualTo("PLANNER_JOB_NOT_COMPLETED");
        }
    }

    @Test
    void otherUsersJobOrUnknown_404() throws Exception {
        String jobId = succeededJob(createTrip(mvc, TOKEN_USER_A, 9_000_000L));

        for (String[] call : new String[][]{{jobId, TOKEN_USER_B}, {UUID.randomUUID().toString(), TOKEN_USER_A},
                {"abc", TOKEN_USER_A}}) {
            MockHttpServletResponse r = options(call[0], call[1], "");
            assertThat(r.getStatus()).isEqualTo(404);
            assertThat(code(r)).isEqualTo("PLANNER_JOB_NOT_FOUND");
        }
    }

    @Test
    void newJobDiscardsOldOptions_410_cancelledJob_410() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        String old = succeededJob(tripId);
        succeededJob(tripId);

        MockHttpServletResponse r = options(old, TOKEN_USER_A, "");
        assertThat(r.getStatus()).isEqualTo(410);
        assertThat(code(r)).isEqualTo("PLANNER_OPTIONS_DISCARDED");
        assertThat(JsonPath.<String>read(r.getContentAsString(), "$.error.messageVi"))
                .isEqualTo("Các phương án này không còn. Vui lòng mở lại chuyến đi.");

        UUID cancelled = insertJob(jdbc, createTrip(mvc, TOKEN_USER_A, 9_000_000L), "cancelled");
        MockHttpServletResponse c = options(cancelled.toString(), TOKEN_USER_A, "");
        assertThat(c.getStatus()).isEqualTo(410);
        assertThat(code(c)).isEqualTo("PLANNER_OPTIONS_DISCARDED");
    }

    /** TASK-038 TC-04: phương án một điểm đến, không có chặng liên tỉnh ⇒ cờ {@code false}. */
    @Test
    void task038_tc04_noIntercityLeg_flagFalse() throws Exception {
        String jobId = succeededJob(createTrip(mvc, TOKEN_USER_A, 9_000_000L));

        String json = options(jobId, TOKEN_USER_A, "").getContentAsString();

        assertThat((List<Boolean>) JsonPath.read(json, "$.data[*].costEstimate.excludesIntercityTransport"))
                .isNotEmpty().containsOnly(false);
    }

    /**
     * TASK-038 TC-03, TC-05: bản chụp đã lưu (không có field cờ) có chặng liên tỉnh chưa có tiền ⇒ cờ {@code true},
     * {@code isIncomplete = true}, tổng giữ nguyên; bản chụp không bị ghi lại.
     */
    @Test
    void task038_tc03_tc05_storedSnapshotWithUnpricedIntercityLeg_flagTrue() throws Exception {
        String jobId = succeededJob(createTrip(mvc, TOKEN_USER_A, 9_000_000L));
        String before = options(jobId, TOKEN_USER_A, "").getContentAsString();
        jdbc.update("""
                UPDATE plan_option SET snapshot = jsonb_set(snapshot, '{days,0,legs}',
                  (snapshot #> '{days,0,legs}') || '[{"id":"01900000-0000-7000-8000-0000000a3801","scope":"intercity",
                  "transportMode":"plane","cost":{"amountVnd":null,"status":"unknown"},"routeStatus":"unavailable"}]'::jsonb)
                WHERE job_id = ?""", UUID.fromString(jobId));

        String json = options(jobId, TOKEN_USER_A, "").getContentAsString();

        assertThat((List<Boolean>) JsonPath.read(json, "$.data[*].costEstimate.excludesIntercityTransport"))
                .isNotEmpty().containsOnly(true);
        assertThat((List<Boolean>) JsonPath.read(json, "$.data[*].costEstimate.isIncomplete")).containsOnly(true);
        assertThat((List<Object>) JsonPath.read(json, "$.data[*].costEstimate.totalVnd"))
                .isEqualTo(JsonPath.read(before, "$.data[*].costEstimate.totalVnd"));
        assertThat((List<Object>) JsonPath.read(json, "$.data[*].costEstimate.notIncluded"))
                .isEqualTo(JsonPath.read(before, "$.data[*].costEstimate.notIncluded"));
        assertThat(count(jdbc, "SELECT count(*) FROM plan_option WHERE job_id = ? AND snapshot::text LIKE ?",
                UUID.fromString(jobId), "%excludesIntercityTransport%")).isZero();
    }

    /** Ngày có 2 quán ăn và 1 quán cà phê, lưu trước v0.13 (không có {@code meal}, {@code isSelected}). */
    static final String LEGACY_DINING = """
            [{"rank":1,"place":{"id":"01900000-0000-7000-8000-0000000e0209","name":"Quán ăn mẫu 02-09","type":"dining"},
              "isUsedForCost":true},
             {"rank":2,"place":{"id":"01900000-0000-7000-8000-0000000eff98","name":"Cà phê mẫu","type":"dining"},
              "isUsedForCost":false},
             {"rank":3,"place":{"id":"01900000-0000-7000-8000-0000000e0210","name":"Quán ăn mẫu 02-10","type":"dining"},
              "isUsedForCost":false}]""";

    /** TASK-080 TC-10: bản chụp phương án cũ ⇒ trưa, tối, cà phê, đúng {@code isSelected}; {@code costEstimate} như đã lưu. */
    @Test
    void task080_tc10_legacySnapshot_mealsDerived_costEstimateKept() throws Exception {
        String jobId = succeededJob(createTrip(mvc, TOKEN_USER_A, 9_000_000L));
        String before = options(jobId, TOKEN_USER_A, "").getContentAsString();
        jdbc.update("UPDATE plan_option SET snapshot = jsonb_set(snapshot, '{days,0,diningOptions}', ?::jsonb) "
                + "WHERE job_id = ?", LEGACY_DINING, UUID.fromString(jobId));

        String json = options(jobId, TOKEN_USER_A, "").getContentAsString();

        List<Map<String, Object>> day = JsonPath.read(json, "$.data[0].days[0].diningOptions");
        assertThat(day).extracting(r -> r.get("meal")).containsExactly("lunch", "dinner", "cafe");
        assertThat(day).extracting(r -> r.get("rank")).containsExactly(1, 1, 1);
        assertThat(day).extracting(r -> r.get("isSelected")).containsExactly(true, true, true);
        assertThat(day).extracting(r -> r.get("isUsedForCost")).containsExactly(true, true, false);
        assertThat(day).extracting(r -> (Object) ((Map<?, ?>) r.get("place")).get("id")).containsExactly(
                "01900000-0000-7000-8000-0000000e0209", "01900000-0000-7000-8000-0000000e0210",
                "01900000-0000-7000-8000-0000000eff98");
        assertThat((Object) JsonPath.read(json, "$.data[*].costEstimate"))
                .isEqualTo(JsonPath.read(before, "$.data[*].costEstimate"));
    }

    static int count(JdbcTemplate jdbc, String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    // TASK-169 TC-12 · AC-T169-8 — bản chụp lưu trước phiếu này không có id
    @Test
    void task169_tc12_unscheduledSuggestion_hasIdEvenWhenStoredWithout() throws Exception {
        String jobId = succeededJob(createTrip(mvc, TOKEN_USER_A, 9_000_000L, 1));
        String p01 = "01900000-0000-7000-8000-0000000e0201";
        String p03 = "01900000-0000-7000-8000-0000000e0203";
        jdbc.update("UPDATE plan_option SET snapshot = jsonb_set(snapshot, '{unscheduledSuggestions}', ?::jsonb) "
                + "WHERE job_id = ?", "[{\"place\":{\"id\":\"" + p01 + "\"},\"reason\":\"no_time_slot\",\"date\":null},"
                + "{\"place\":{\"id\":\"" + p03 + "\"},\"reason\":\"visit_duration_unknown\",\"date\":null}]",
                UUID.fromString(jobId));

        String json = options(jobId, TOKEN_USER_A, "").getContentAsString();

        List<List<Map<String, Object>>> rows = JsonPath.read(json, "$.data[*].unscheduledSuggestions");
        assertThat(rows).isNotEmpty().allSatisfy(r -> {
            assertThat(r).hasSize(2);
            assertThat(r).allSatisfy(s -> assertThat((String) s.get("id")).isNotBlank());
            assertThat(r.get(0).get("id")).isNotEqualTo(r.get(1).get("id"));
        });
    }
}
