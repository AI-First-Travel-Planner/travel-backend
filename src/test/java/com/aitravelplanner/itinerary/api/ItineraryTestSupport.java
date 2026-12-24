package com.aitravelplanner.itinerary.api;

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
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dựng chuyến đi, job {@code succeeded} và phương án chờ chọn cho IT của TASK-016. */
public final class ItineraryTestSupport {

    public static final String DA_NANG = "01900000-0000-7000-8000-000000000002";
    /** Địa điểm mock Đà Nẵng (TASK-008 §5.3): 01 mở 08–17 giá 120.000; 02 giờ chưa biết giá 50.000; 04 thiếu giá. */
    public static final String P01 = "01900000-0000-7000-8000-0000000e0201";
    public static final String P02 = "01900000-0000-7000-8000-0000000e0202";
    public static final String P04 = "01900000-0000-7000-8000-0000000e0204";
    public static final String P07_LODGING = "01900000-0000-7000-8000-0000000e0207";
    public static final String P09_DINING = "01900000-0000-7000-8000-0000000e0209";
    public static final MediaType MERGE_PATCH = MediaType.parseMediaType("application/merge-patch+json");

    private ItineraryTestSupport() {
    }

    public static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    public static LocalDate start() {
        return LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
    }

    /** Chuyến đi 2 ngày Đà Nẵng, 2 người, bắt đầu sau 10 ngày. */
    public static String createTrip(MockMvc mvc, String token) throws Exception {
        String json = "{\"destinationIds\":[\"" + DA_NANG + "\"],\"startDate\":\"" + start() + "\",\"endDate\":\""
                + start().plusDays(1) + "\",\"budgetVnd\":9000000,\"travelerCount\":2}";
        String response = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    public static UUID insertJob(JdbcTemplate jdbc, String tripId, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at) VALUES (?, ?, 'initial', ?, now())",
                id, UUID.fromString(tripId), status);
        return id;
    }

    /** Một hoạt động của bản chụp: {@code day} 1 hoặc 2, giờ {@code HH:mm}. */
    public record Act(UUID id, int day, String placeId, String start, String end) {
        public static Act of(int day, String placeId, String start, String end) {
            return new Act(UUID.randomUUID(), day, placeId, start, end);
        }
    }

    /** Chèn phương án {@code rank} vào job; trả id phương án. Bản chụp đúng shape {@code PlanOptionSnapshotFactory}. */
    public static UUID insertOption(JdbcTemplate jdbc, UUID jobId, int rank, String kind, List<Act> acts) {
        return insertOption(jdbc, jobId, rank, kind, acts, List.of());
    }

    /** Như trên, kèm {@code unscheduledSuggestions} (mỗi phần tử là JSON từ {@link #suggestion}) — TASK-026. */
    public static UUID insertOption(JdbcTemplate jdbc, UUID jobId, int rank, String kind, List<Act> acts,
                             List<String> suggestions) {
        return insertOption(jdbc, jobId, rank, kind, acts, suggestions, null, null);
    }

    /**
     * Như trên, kèm một lựa chọn lưu trú hạng 1 cho Đà Nẵng và một lựa chọn ăn uống hạng 1 cho mỗi ngày (TASK-028);
     * {@code null} ⇒ mảng rỗng.
     */
    public static UUID insertOption(JdbcTemplate jdbc, UUID jobId, int rank, String kind, List<Act> acts,
                             List<String> suggestions, String lodgingPlaceId, String diningPlaceId) {
        String dining = diningPlaceId == null ? "" : "{\"rank\":1,\"place\":{\"id\":\"" + diningPlaceId
                + "\",\"type\":\"dining\"},\"isUsedForCost\":true}";
        return insertOptionWithDining(jdbc, jobId, rank, kind, acts, suggestions, lodgingPlaceId, dining);
    }

    /** Như trên, {@code diningJson} là các phần tử {@code DiningOption} (không có ngoặc mảng) cho mỗi ngày — TASK-043. */
    public static UUID insertOptionWithDining(JdbcTemplate jdbc, UUID jobId, int rank, String kind, List<Act> acts,
                                       List<String> suggestions, String lodgingPlaceId, String dining) {
        String lodging = lodgingPlaceId == null ? "" : "{\"destinationId\":\"" + DA_NANG
                + "\",\"choices\":[{\"rank\":1,\"place\":{\"id\":\"" + lodgingPlaceId
                + "\",\"type\":\"lodging\"},\"distance\":{\"meters\":null,\"status\":\"unknown\"},"
                + "\"isUsedForCost\":true}]}";
        UUID id = UUID.randomUUID();
        StringBuilder days = new StringBuilder();
        for (int d = 1; d <= 2; d++) {
            LocalDate date = start().plusDays(d - 1L);
            StringBuilder as = new StringBuilder();
            for (Act a : acts) {
                if (a.day() != d) {
                    continue;
                }
                if (!as.isEmpty()) {
                    as.append(',');
                }
                as.append("{\"id\":\"").append(a.id()).append("\",\"date\":\"").append(date)
                        .append("\",\"startTime\":\"").append(a.start()).append("\",\"endTime\":\"").append(a.end())
                        .append("\",\"place\":{\"id\":\"").append(a.placeId())
                        .append("\",\"type\":\"attraction\"},\"isPinned\":false,\"isManuallyEdited\":false,\"warnings\":[]}");
            }
            if (d > 1) {
                days.append(',');
            }
            days.append("{\"date\":\"").append(date).append("\",\"dayIndex\":").append(d)
                    .append(",\"destinationId\":\"").append(DA_NANG)
                    .append("\",\"isIntercityTravelDay\":false,\"activities\":[").append(as)
                    .append("],\"legs\":[],\"diningOptions\":[").append(dining).append("]}");
        }
        String snapshot = "{\"violations\":[],\"calendarDays\":2,\"timezone\":\"Asia/Ho_Chi_Minh\",\"days\":[" + days
                + "],\"unscheduledSuggestions\":[" + String.join(",", suggestions)
                + "],\"lodgingOptions\":[" + lodging + "],\"costEstimate\":{}}";
        jdbc.update("INSERT INTO plan_option (id, job_id, rank, kind, snapshot, created_at) "
                + "VALUES (?, ?, ?, ?, ?::jsonb, now())", id, jobId, rank, kind, snapshot);
        return id;
    }

    /** Một "gợi ý chưa xếp giờ" của bản chụp; {@code day} 1 hoặc 2 khi {@code no_time_slot}, {@code 0} ⇒ {@code date = null}. */
    public static String suggestion(String placeId, String reason, int day) {
        String date = day == 0 ? "null" : "\"" + start().plusDays(day - 1L) + "\"";
        return "{\"place\":{\"id\":\"" + placeId + "\",\"type\":\"attraction\"},\"reason\":\"" + reason
                + "\",\"date\":" + date + "}";
    }

    public static MockHttpServletRequestBuilder select(String tripId, String token, String key, Object jobId,
                                                Object optionId) {
        String body = "{" + (jobId == null ? "" : "\"jobId\":\"" + jobId + "\"")
                + (jobId != null && optionId != null ? "," : "")
                + (optionId == null ? "" : "\"optionId\":\"" + optionId + "\"") + "}";
        return authed(post(ApiPaths.ITINERARY_TRIP_SELECTION, tripId), token)
                .header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    /** {@code PUT …/itinerary/activities} (TASK-025) với body JSON nguyên văn. */
    public static MockHttpServletRequestBuilder putActivities(String tripId, String token, String json) {
        return authed(put(ApiPaths.ITINERARY_TRIP_ACTIVITIES, tripId), token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json);
    }

    /** Một hoạt động của body {@code PUT …/activities}; {@code id = null} ⇒ hoạt động mới. */
    public static String activity(Object id, String placeId, String start, String end) {
        return "{\"id\":" + (id == null ? "null" : "\"" + id + "\"") + ",\"placeId\":\"" + placeId
                + "\",\"startTime\":\"" + start + "\",\"endTime\":\"" + end + "\"}";
    }

    /** Như {@link #activity(Object, String, String, String)}, kèm {@code isPinned}. */
    public static String activity(Object id, String placeId, String start, String end, boolean pinned) {
        String json = activity(id, placeId, start, end);
        return json.substring(0, json.length() - 1) + ",\"isPinned\":" + pinned + "}";
    }

    /** Như {@link #activity(Object, String, String, String)}, kèm {@code isManuallyEdited} nguyên văn JSON. */
    public static String activityEdited(Object id, String placeId, String start, String end, String manuallyEdited) {
        String json = activity(id, placeId, start, end);
        return json.substring(0, json.length() - 1) + ",\"isManuallyEdited\":" + manuallyEdited + "}";
    }

    /** Body {@code PUT …/activities} cho chuyến đi 2 ngày: mỗi tham số là danh sách hoạt động JSON của một ngày. */
    public static String activitiesBody(int version, List<String> day1, List<String> day2) {
        return "{\"version\":" + version + ",\"days\":["
                + "{\"date\":\"" + start() + "\",\"activities\":[" + String.join(",", day1) + "]},"
                + "{\"date\":\"" + start().plusDays(1) + "\",\"activities\":[" + String.join(",", day2) + "]}]}";
    }

    public static MockHttpServletRequestBuilder getItinerary(String tripId, String token) {
        return authed(get(ApiPaths.ITINERARY_TRIP_ITINERARY, tripId), token);
    }

    public static MockHttpServletRequestBuilder getTrip(String tripId, String token) {
        return authed(get(ApiPaths.TRIP_TRIP_BY_ID, tripId), token);
    }

    public static MockHttpServletRequestBuilder patchTrip(String tripId, String token, String json) {
        return authed(patch(ApiPaths.TRIP_TRIP_BY_ID, tripId), token)
                .contentType(MERGE_PATCH)
                .content(json);
    }

    public static int count(JdbcTemplate jdbc, String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
