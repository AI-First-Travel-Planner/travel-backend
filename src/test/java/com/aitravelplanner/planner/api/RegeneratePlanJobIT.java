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
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.DA_NANG;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.authed;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.awaitFinished;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createJob;
import static com.aitravelplanner.planner.api.PlanJobTestSupport.createTrip;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-023 · FR-T023-1 → 6 · AC-T023-1 → 9 — tạo lại lịch trình ({@code itinerary-api.md} §2.1, {@code kind =
 * regenerate}). Cờ ghim/sửa tay bật thẳng trong CSDL (API F-GD1-28, 29 chưa có — phiếu §11).
 */
@WebLayerTest
class RegeneratePlanJobIT {

    static final String HOI_AN = "01900000-0000-7000-8000-000000000003";
    static final MediaType MERGE_PATCH = MediaType.parseMediaType("application/merge-patch+json");
    /** Ngân sách làm mock AI lỗi (TASK-011 §6). */
    static final long AI_UNAVAILABLE = 1_000_001L;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    /** Hoạt động như {@code GET …/itinerary} trả. */
    record Act(String id, String date, String start, String end, String placeId, boolean pinned, boolean edited) {
        static Act of(Map<String, Object> m) {
            @SuppressWarnings("unchecked")
            Map<String, Object> place = (Map<String, Object>) m.get("place");
            return new Act((String) m.get("id"), (String) m.get("date"), (String) m.get("startTime"),
                    (String) m.get("endTime"), (String) place.get("id"), (Boolean) m.get("isPinned"),
                    (Boolean) m.get("isManuallyEdited"));
        }

        boolean sameSlot(Act o) {
            return date.equals(o.date) && start.equals(o.start) && end.equals(o.end) && placeId.equals(o.placeId)
                    && pinned == o.pinned && edited == o.edited;
        }
    }

    String newJob(String tripId) throws Exception {
        String body = mvc.perform(createJob(tripId, TOKEN_USER_A, UUID.randomUUID().toString()))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    String options(String jobId) throws Exception {
        return mvc.perform(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS, jobId), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    void select(String tripId, String jobId, String optionId) throws Exception {
        mvc.perform(authed(post(ApiPaths.ITINERARY_TRIP_SELECTION, tripId), TOKEN_USER_A)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobId\":\"" + jobId + "\",\"optionId\":\"" + optionId + "\"}"))
                .andExpect(status().isCreated());
    }

    String itinerary(String tripId) throws Exception {
        return mvc.perform(authed(get(ApiPaths.ITINERARY_TRIP_ITINERARY, tripId), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** Chạy job lần đầu, chọn phương án hạng 1 ⇒ chuyến đi có lịch trình. */
    void planAndSelect(String tripId) throws Exception {
        String job = newJob(tripId);
        assertThat((String) JsonPath.read(awaitFinished(mvc, job, TOKEN_USER_A), "$.data.status"))
                .isEqualTo("succeeded");
        select(tripId, job, JsonPath.read(options(job), "$.data[0].id"));
    }

    Act activity(String itineraryJson, int dayIdx, int actIdx) {
        return Act.of(JsonPath.read(itineraryJson, "$.data.days[" + dayIdx + "].activities[" + actIdx + "]"));
    }

    Act flag(Act a, boolean pinned, boolean edited) {
        jdbc.update("UPDATE itinerary_activity SET is_pinned = ?, is_manually_edited = ? WHERE id = ?", pinned,
                edited, UUID.fromString(a.id()));
        return new Act(a.id(), a.date(), a.start(), a.end(), a.placeId(), pinned, edited);
    }

    static List<Act> activitiesOf(String json, String path) {
        List<Map<String, Object>> raw = JsonPath.read(json, path);
        return raw.stream().map(Act::of).toList();
    }

    /** PATCH chuyến đi kèm {@code version} hiện tại (khoá lạc quan, {@code trip-api.md} §2.4). */
    void patchTrip(String tripId, String json) throws Exception {
        String trip = mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, tripId), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int version = JsonPath.read(trip, "$.data.version");
        mvc.perform(authed(patch(ApiPaths.TRIP_TRIP_BY_ID, tripId), TOKEN_USER_A)
                        .contentType(MERGE_PATCH)
                        .content("{\"version\":" + version + "," + json.substring(1)))
                .andExpect(status().isOk());
    }

    String kindOf(String jobId) throws Exception {
        return JsonPath.read(PlanJobTestSupport.getJob(mvc, jobId, TOKEN_USER_A), "$.data.kind");
    }

    @Test
    void tripWithoutItinerary_initial_withItinerary_regenerate() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        String first = newJob(tripId);
        assertThat(kindOf(first)).isEqualTo("initial");
        awaitFinished(mvc, first, TOKEN_USER_A);
        select(tripId, first, JsonPath.read(options(first), "$.data[0].id"));

        String second = newJob(tripId);

        assertThat(kindOf(second)).isEqualTo("regenerate");
        assertThat((String) JsonPath.read(awaitFinished(mvc, second, TOKEN_USER_A), "$.data.kind"))
                .isEqualTo("regenerate");
    }

    @Test
    void pinnedAndEditedActivities_inEveryOption_itineraryUnchangedUntilSelected_thenFlagsKept() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        planAndSelect(tripId);
        String saved = itinerary(tripId);
        Act pinned = flag(activity(saved, 0, 0), true, false);
        Act edited = flag(activity(saved, 1, 0), false, true);
        Object daysBefore = JsonPath.read(itinerary(tripId), "$.data.days");

        String job = newJob(tripId);
        assertThat((String) JsonPath.read(awaitFinished(mvc, job, TOKEN_USER_A), "$.data.status"))
                .isEqualTo("succeeded");

        String opts = options(job);
        int count = JsonPath.read(opts, "$.data.length()");
        assertThat(count).isPositive();
        for (int i = 0; i < count; i++) {
            List<Act> acts = activitiesOf(opts, "$.data[" + i + "].days[*].activities[*]");
            assertThat(acts).filteredOn(pinned::sameSlot).hasSize(1);
            assertThat(acts).filteredOn(edited::sameSlot).hasSize(1);
            assertThat(acts).filteredOn(a -> a.pinned() || a.edited()).hasSize(2);
        }
        // AC-T023-3: job succeeded chưa đổi lịch trình.
        assertThat((Object) JsonPath.read(itinerary(tripId), "$.data.days")).isEqualTo(daysBefore);

        // AC-T023-4: chọn phương án mới ⇒ thay lịch trình, hoạt động giữ lại còn đúng cờ.
        select(tripId, job, JsonPath.read(opts, "$.data[0].id"));
        List<Act> after = activitiesOf(itinerary(tripId), "$.data.days[*].activities[*]");
        assertThat(after).filteredOn(pinned::sameSlot).hasSize(1);
        assertThat(after).filteredOn(edited::sameSlot).hasSize(1);
        assertThat(after).extracting(Act::id).doesNotContain(pinned.id(), edited.id());
    }

    @Test
    void regenerateFails_itineraryUnchanged() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        planAndSelect(tripId);
        flag(activity(itinerary(tripId), 0, 0), true, false);
        Object daysBefore = JsonPath.read(itinerary(tripId), "$.data.days");
        patchTrip(tripId, "{\"budgetVnd\":" + AI_UNAVAILABLE + "}");

        String done = awaitFinished(mvc, newJob(tripId), TOKEN_USER_A);

        assertThat((String) JsonPath.read(done, "$.data.status")).isEqualTo("failed");
        assertThat((String) JsonPath.read(done, "$.data.failure.code")).isEqualTo("PLANNER_AI_UNAVAILABLE");
        assertThat((Object) JsonPath.read(itinerary(tripId), "$.data.days")).isEqualTo(daysBefore);
    }

    @Test
    void unpinnedNotEdited_notRetained() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        planAndSelect(tripId);
        Act a = activity(itinerary(tripId), 0, 0);
        flag(a, true, false);
        flag(a, false, false); // bỏ ghim, chưa sửa tay

        String job = newJob(tripId);
        awaitFinished(mvc, job, TOKEN_USER_A);

        List<Act> acts = activitiesOf(options(job), "$.data[*].days[*].activities[*]");
        assertThat(acts).isNotEmpty().noneMatch(x -> x.pinned() || x.edited());
    }

    @Test
    void retainedOutsideNewDates_failsNoOption_aiNotCalled_itineraryUnchanged() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A, 9_000_000L);
        planAndSelect(tripId);
        flag(activity(itinerary(tripId), 0, 0), true, false);
        Object daysBefore = JsonPath.read(itinerary(tripId), "$.data.days");
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(20);
        // Ngân sách làm mock AI lỗi: nếu AI bị gọi thì mã sẽ là PLANNER_AI_UNAVAILABLE.
        patchTrip(tripId, "{\"startDate\":\"" + start + "\",\"endDate\":\"" + start.plusDays(1)
                + "\",\"budgetVnd\":" + AI_UNAVAILABLE + "}");

        String done = awaitFinished(mvc, newJob(tripId), TOKEN_USER_A);

        assertThat((String) JsonPath.read(done, "$.data.status")).isEqualTo("failed");
        assertThat((String) JsonPath.read(done, "$.data.failure.code")).isEqualTo("PLANNER_NO_OPTION");
        assertThat((Object) JsonPath.read(itinerary(tripId), "$.data.days")).isEqualTo(daysBefore);
    }

    @Test
    void newDestinationOrder_daysFollowNewOrder_retainedKeepsItsDestination() throws Exception {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        String created = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), TOKEN_USER_A)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"destinationIds\":[\"" + DA_NANG + "\",\"" + HOI_AN + "\"],\"startDate\":\""
                                + start + "\",\"endDate\":\"" + start.plusDays(2)
                                + "\",\"budgetVnd\":9000000,\"travelerCount\":2}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String tripId = JsonPath.read(created, "$.data.id");
        planAndSelect(tripId);
        // Ngày 2 thuộc Đà Nẵng ở thứ tự cũ [Đà Nẵng, Hội An].
        Act pinned = flag(activity(itinerary(tripId), 1, 0), true, false);
        patchTrip(tripId, "{\"destinationIds\":[\"" + HOI_AN + "\",\"" + DA_NANG + "\"]}");

        String job = newJob(tripId);
        assertThat((String) JsonPath.read(awaitFinished(mvc, job, TOKEN_USER_A), "$.data.status"))
                .isEqualTo("succeeded");

        String opts = options(job);
        int count = JsonPath.read(opts, "$.data.length()");
        for (int i = 0; i < count; i++) {
            assertThat((List<String>) JsonPath.read(opts, "$.data[" + i + "].days[*].destinationId"))
                    .containsExactly(HOI_AN, DA_NANG, DA_NANG);
            assertThat(activitiesOf(opts, "$.data[" + i + "].days[1].activities[*]"))
                    .filteredOn(pinned::sameSlot).hasSize(1);
        }
    }
}
