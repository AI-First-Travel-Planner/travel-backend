package com.aitravelplanner.itinerary.api;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.DA_NANG;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.start;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * TASK-179 §10 TC-08 — tạo lại lịch có nơi người dùng tự thêm rồi chọn phương án. Chưa có API thêm (TASK-172) nên dữ liệu ghi
 * thẳng vào bảng.
 */
@WebLayerTest
class RegenerateCustomPlaceIT {

    static final String HOI_AN = "01900000-0000-7000-8000-000000000003";
    static final String PINNED_NAME = "Nhà cô Ba";
    static final String PINNED_ADDRESS = "K123/45 Đường Thử Nghiệm";
    static final String LAT = "16.0471234";
    static final String LNG = "108.2067891";
    static final String TYPED_NAME = "Quán bạn Tư";
    static final String WAITING_NAME = "Tiệm bánh nhà Sáu";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void clean() {
        TestData.reset(jdbc);
        jdbc.update("DELETE FROM route_cache");
    }

    String send(MockHttpServletRequestBuilder b, int status) throws Exception {
        MockHttpServletResponse r = mvc.perform(b).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(status);
        return r.getContentAsString();
    }

    String trip() throws Exception {
        String json = "{\"destinationIds\":[\"" + DA_NANG + "\",\"" + HOI_AN + "\"],\"startDate\":\"" + start()
                + "\",\"endDate\":\"" + start().plusDays(1) + "\",\"budgetVnd\":9000000,\"travelerCount\":2}";
        return JsonPath.read(send(authed(post(ApiPaths.TRIP_TRIPS), TOKEN_USER_A)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json), 201), "$.data.id");
    }

    UUID custom(String tripId, String origin, String kind, String name, String address, String lat, String lng) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary_custom_place (id, trip_id, destination_id, origin, kind, name, address, lat, "
                        + "lng, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?::float8, ?::float8, now())", id,
                UUID.fromString(tripId), UUID.fromString(DA_NANG), origin, kind, name, address, lat, lng);
        return id;
    }

    /** Tạo lại lịch qua API, chờ xong (tối đa 20 giây); trả id lượt tạo. */
    String regenerate(String tripId) throws Exception {
        String job = JsonPath.read(send(authed(post(ApiPaths.PLANNER_TRIP_PLAN_JOBS, tripId), TOKEN_USER_A)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{}"), 202), "$.data.id");
        long deadline = System.currentTimeMillis() + 20_000;
        while (true) {
            String body = send(authed(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, job), TOKEN_USER_A), 200);
            String status = JsonPath.read(body, "$.data.status");
            if (!status.equals("queued") && !status.equals("running")) {
                assertThat(status).as(body).isEqualTo("succeeded");
                assertThat((String) JsonPath.read(body, "$.data.kind")).isEqualTo("regenerate");
                return job;
            }
            assertThat(System.currentTimeMillis()).as(body).isLessThan(deadline);
            Thread.sleep(100);
        }
    }

    /** Đúng một hoạt động ở nơi {@code place} trong ngày {@code day}, nguyên giờ và cờ. */
    static Map<String, Object> placeKept(Object days, int day, UUID place, String start, String end, boolean pinned) {
        List<Map<String, Object>> found = JsonPath.read(days, "$[*].activities[?(@.place.id == '" + place + "')]");
        assertThat(found).hasSize(1);
        assertThat(found.get(0)).containsEntry("date", start().plusDays(day - 1L).toString())
                .containsEntry("startTime", start).containsEntry("endTime", end).containsEntry("isPinned", pinned)
                .containsEntry("isManuallyEdited", !pinned);
        assertThat((List<?>) found.get(0).get("warnings")).isEmpty();
        return (Map<String, Object>) found.get(0).get("place");
    }

    // TC-08 · AC-T179-1, 4, 6
    @Test
    void tc08_regenerateThenSelect_placesKept_sameIds_nothingPrivateLogged() throws Exception {
        String tripId = trip();
        UUID pinned = custom(tripId, "user_pinned", "attraction", PINNED_NAME, PINNED_ADDRESS, LAT, LNG);
        UUID typed = custom(tripId, "user_manual", "dining", TYPED_NAME, null, null, null);
        UUID waiting = custom(tripId, "user_manual", "attraction", WAITING_NAME, null, null, null);
        UUID firstJob = insertJob(jdbc, tripId, "succeeded");
        UUID first = insertOption(jdbc, firstJob, 1, "valid", List.of(Act.of(1, P01, "09:00", "10:00"),
                Act.of(1, pinned.toString(), "18:00", "19:30"), Act.of(2, typed.toString(), "11:30", "12:30")));
        jdbc.update("UPDATE plan_option SET snapshot = jsonb_set(snapshot, '{days,1,destinationId}', to_jsonb(?::text)) "
                + "WHERE id = ?", HOI_AN, first);
        send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), firstJob, first), 201);
        jdbc.update("UPDATE itinerary_activity SET is_pinned = true WHERE place_id = ?", pinned);
        jdbc.update("UPDATE itinerary_activity SET is_manually_edited = true WHERE place_id = ?", typed);
        jdbc.update("UPDATE itinerary SET unscheduled_suggestions = ?::jsonb WHERE trip_id = ?", "[{\"place\":{\"id\":\""
                + waiting + "\"},\"reason\":\"user_added\",\"date\":\"" + start() + "\"}]", UUID.fromString(tripId));

        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        Logger app = (Logger) LoggerFactory.getLogger("com.aitravelplanner");
        Level before = app.getLevel();
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        root.addAppender(logs);
        app.setLevel(Level.DEBUG);
        String options;
        String itinerary;
        try {
            String job = regenerate(tripId);
            options = send(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS, job), TOKEN_USER_A), 200);
            send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job,
                    JsonPath.read(options, "$.data[0].id")), 201);
            itinerary = send(getItinerary(tripId, TOKEN_USER_A), 200);
        } finally {
            app.setLevel(before);
            root.detachAppender(logs);
        }

        List<Object> all = JsonPath.read(options, "$.data[*].days");
        assertThat(all).isNotEmpty().allSatisfy(days -> {
            assertThat(placeKept(days, 1, pinned, "18:00", "19:30", true)).containsEntry("name", PINNED_NAME)
                    .containsEntry("origin", "user_pinned").containsEntry("destinationId", DA_NANG);
            assertThat(placeKept(days, 2, typed, "11:30", "12:30", false)).containsEntry("name", TYPED_NAME)
                    .containsEntry("origin", "user_manual").containsEntry("destinationId", HOI_AN);
        });
        assertThat(options).doesNotContain(waiting.toString(), WAITING_NAME);
        assertThat((List<String>) JsonPath.read(options, "$.data[*].days[*].diningOptions[*].place.id"))
                .isNotEmpty().doesNotContain(typed.toString());
        Object days = JsonPath.read(itinerary, "$.data.days");
        assertThat(placeKept(days, 1, pinned, "18:00", "19:30", true)).containsEntry("name", PINNED_NAME);
        assertThat(placeKept(days, 2, typed, "11:30", "12:30", false)).containsEntry("name", TYPED_NAME);

        String runs = jdbc.queryForObject("SELECT string_agg(g::text, ' ') FROM generation_run g", String.class);
        assertThat(runs).isNotBlank().doesNotContain(PINNED_NAME, PINNED_ADDRESS, LAT, LNG, TYPED_NAME, WAITING_NAME,
                pinned.toString(), typed.toString());
        List<String> lines = List.copyOf(logs.list).stream().map(e -> e.getFormattedMessage()
                + (e.getThrowableProxy() == null ? "" : ThrowableProxyUtil.asString(e.getThrowableProxy()))).toList();
        assertThat(lines).anyMatch(l -> l.contains("plan pipeline tripId="))
                .noneMatch(l -> l.contains(PINNED_NAME) || l.contains(PINNED_ADDRESS) || l.contains(LAT)
                        || l.contains(LNG) || l.contains(TYPED_NAME) || l.contains(WAITING_NAME));
    }
}
