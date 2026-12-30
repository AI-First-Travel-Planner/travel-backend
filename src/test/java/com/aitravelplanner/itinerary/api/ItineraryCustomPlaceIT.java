package com.aitravelplanner.itinerary.api;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.integrations.routes.RouteProvider;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.integrations.routes.RouteUnavailableException;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.itinerary.application.ItineraryService;
import com.aitravelplanner.itinerary.application.ItineraryView;
import com.aitravelplanner.itinerary.application.SharedItineraryReader;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.DA_NANG;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activitiesBody;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activity;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.count;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.putActivities;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.start;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.suggestion;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * TASK-170 §10 TC-01 → TC-06 — nơi người dùng tự thêm trong lịch đã lưu ({@code place-api.md} §3.8). Chưa có API thêm (TASK-172)
 * nên dữ liệu ghi thẳng vào bảng.
 */
@WebLayerTest
class ItineraryCustomPlaceIT {

    static final String HOI_AN = "01900000-0000-7000-8000-000000000003";
    /** Tên giữ dấu cách hai đầu như người dùng gõ. */
    static final String PINNED_NAME = " Nhà cô Ba ";
    static final String PINNED_ADDRESS = "K123/45 Đường Thử Nghiệm";
    static final String LAT = "16.0471234";
    static final String LNG = "108.2067891";
    static final String MANUAL_NAME = "Quán bạn Tư";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TripService trips;

    @Autowired
    SharedItineraryReader shared;

    @Autowired
    ItineraryService itineraries;

    @Autowired
    EntityManagerFactory entityManagers;

    @Autowired
    IdentityProvider identityProvider;

    @MockitoSpyBean
    RouteProvider routes;

    @BeforeEach
    @AfterEach
    void clean() {
        reset(routes);
        TestData.reset(jdbc);
        ((MockIdentityProvider) identityProvider).resetDeletions();
        jdbc.update("DELETE FROM route_cache");
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    /** Chuyến 2 ngày Đà Nẵng rồi Hội An. */
    String trip(String token) throws Exception {
        String json = "{\"destinationIds\":[\"" + DA_NANG + "\",\"" + HOI_AN + "\"],\"startDate\":\"" + start()
                + "\",\"endDate\":\"" + start().plusDays(1) + "\",\"budgetVnd\":9000000,\"travelerCount\":2}";
        MockHttpServletResponse r = send(authed(post(ApiPaths.TRIP_TRIPS), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json));
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        return JsonPath.read(r.getContentAsString(), "$.data.id");
    }

    /** Chọn một phương án: ngày 1 ở Đà Nẵng, ngày 2 ở Hội An. */
    void choose(String tripId, String token, List<Act> acts, String... suggestions) throws Exception {
        UUID job = insertJob(jdbc, tripId, "succeeded");
        UUID option = insertOption(jdbc, job, 1, "valid", acts, List.of(suggestions));
        jdbc.update("UPDATE plan_option SET snapshot = jsonb_set(snapshot, '{days,1,destinationId}', to_jsonb(?::text)) "
                + "WHERE id = ?", HOI_AN, option);
        MockHttpServletResponse r = send(select(tripId, token, UUID.randomUUID().toString(), job, option));
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
    }

    UUID pinned(String tripId, String destinationId) {
        return custom(tripId, destinationId, "user_pinned", "attraction", PINNED_NAME, PINNED_ADDRESS, LAT, LNG);
    }

    UUID manual(String tripId, String destinationId) {
        return custom(tripId, destinationId, "user_manual", "lodging", MANUAL_NAME, null, null, null);
    }

    UUID custom(String tripId, String destinationId, String origin, String kind, String name, String address,
                String lat, String lng) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary_custom_place (id, trip_id, destination_id, origin, kind, name, address, lat, "
                        + "lng, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?::float8, ?::float8, now())", id,
                UUID.fromString(tripId), UUID.fromString(destinationId), origin, kind, name, address, lat, lng);
        return id;
    }

    String read(String tripId) throws Exception {
        MockHttpServletResponse r = send(getItinerary(tripId, TOKEN_USER_A));
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        return r.getContentAsString();
    }

    static Map<String, Object> placeOf(String json, int day, UUID placeId) {
        List<Map<String, Object>> found = JsonPath.read(json, "$.data.days[" + (day - 1)
                + "].activities[?(@.place.id == '" + placeId + "')].place");
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    static Map<String, Object> suggestionOf(String json, UUID placeId) {
        List<Map<String, Object>> found = JsonPath.read(json,
                "$.data.unscheduledSuggestions[?(@.place.id == '" + placeId + "')]");
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    String storedDestination(UUID placeId) {
        return jdbc.queryForObject("SELECT destination_id::text FROM itinerary_custom_place WHERE id = ?", String.class,
                placeId);
    }

    /** Dòng "Chưa xếp giờ" của nơi tự thêm: chỉ lưu {@code place.id}. */
    void unscheduled(String tripId, UUID placeId, LocalDate date) {
        jdbc.update("UPDATE itinerary SET unscheduled_suggestions = unscheduled_suggestions || ?::jsonb WHERE trip_id = ?",
                "[{\"place\":{\"id\":\"" + placeId + "\"},\"reason\":\"user_added\",\"date\":\"" + date + "\"}]",
                UUID.fromString(tripId));
    }

    static void assertUnknownData(Map<String, Object> place, String unit) {
        assertThat((Map<String, Object>) place.get("openingHours")).containsEntry("status", "unknown")
                .containsEntry("weekly", null);
        assertThat((Map<String, Object>) place.get("visitDuration")).containsEntry("status", "unknown")
                .containsEntry("minutes", null);
        assertThat((Map<String, Object>) place.get("price")).containsEntry("status", "unknown")
                .containsEntry("amountVnd", null).containsEntry("unit", unit);
        assertThat(place).containsEntry("source", "Người dùng thêm").containsEntry("rating", null)
                .containsEntry("ratingCount", null).containsEntry("providerUrl", null).containsEntry("category", null)
                .containsEntry("diningCategory", null).containsEntry("coverPhoto", null).containsEntry("updatedAt", null);
        assertThat((List<Object>) place.get("interestTags")).isEmpty();
    }

    // TC-01 · AC-T170-1, 3, 7
    @Test
    void tc01_pinnedAndManual_readAsPlace_noHoursWarning_costIncomplete() throws Exception {
        String tripId = trip(TOKEN_USER_A);
        UUID pinned = pinned(tripId, DA_NANG);
        UUID manual = manual(tripId, HOI_AN);
        choose(tripId, TOKEN_USER_A, List.of(Act.of(1, P01, "09:00", "10:00"),
                Act.of(1, pinned.toString(), "11:00", "12:00"), Act.of(2, manual.toString(), "09:00", "10:00")));

        String json = read(tripId);

        Map<String, Object> p = placeOf(json, 1, pinned);
        assertThat(p).containsEntry("name", PINNED_NAME).containsEntry("address", PINNED_ADDRESS)
                .containsEntry("type", "attraction").containsEntry("origin", "user_pinned")
                .containsEntry("destinationId", DA_NANG);
        Map<String, Object> at = (Map<String, Object>) p.get("coordinates");
        assertThat(new BigDecimal(at.get("lat").toString())).isEqualByComparingTo(LAT);
        assertThat(new BigDecimal(at.get("lng").toString())).isEqualByComparingTo(LNG);
        assertUnknownData(p, "per_person");
        Map<String, Object> m = placeOf(json, 2, manual);
        assertThat(m).containsEntry("name", MANUAL_NAME).containsEntry("address", null)
                .containsEntry("type", "lodging").containsEntry("origin", "user_manual")
                .containsEntry("destinationId", HOI_AN).containsEntry("coordinates", null);
        assertUnknownData(m, "per_room_night");
        assertThat(placeOf(json, 1, UUID.fromString(P01))).containsEntry("origin", "catalog");
        assertThat((List<Object>) JsonPath.read(json, "$.data.days[*].activities[?(@.place.origin != 'catalog')]"
                + ".warnings[*]")).isEmpty();
        assertThat((Boolean) JsonPath.read(json, "$.data.costEstimate.isIncomplete")).isTrue();
        assertThat((List<Object>) JsonPath.read(json, "$.data.lodgingOptions")).isEmpty();
    }

    // §6.1, §5b — dòng "Chưa xếp giờ" dựng lại từ bảng; dòng cũ của nơi có sẵn cũng có origin
    @Test
    void tc01_unscheduledRow_builtFromTable_destinationByDate() throws Exception {
        String tripId = trip(TOKEN_USER_A);
        choose(tripId, TOKEN_USER_A, List.of(Act.of(1, P01, "09:00", "10:00")),
                suggestion(P04, "visit_duration_unknown", 0));
        UUID pinned = pinned(tripId, DA_NANG);
        UUID manual = manual(tripId, HOI_AN);
        unscheduled(tripId, pinned, start().plusDays(1));
        unscheduled(tripId, manual, start().minusDays(5));

        String json = read(tripId);

        Map<String, Object> row = suggestionOf(json, pinned);
        assertThat(row).containsEntry("id", pinned.toString()).containsEntry("reason", "user_added")
                .containsEntry("date", start().plusDays(1).toString());
        assertThat((Map<String, Object>) row.get("place")).containsEntry("name", PINNED_NAME)
                .containsEntry("destinationId", HOI_AN).containsEntry("origin", "user_pinned");
        assertThat((Map<String, Object>) suggestionOf(json, manual).get("place")).containsEntry("name", MANUAL_NAME)
                .containsEntry("destinationId", HOI_AN);
        assertThat((Map<String, Object>) suggestionOf(json, UUID.fromString(P04)).get("place"))
                .containsEntry("origin", "catalog");
        assertThat(jdbc.queryForObject("SELECT unscheduled_suggestions::text FROM itinerary WHERE trip_id = ?",
                String.class, UUID.fromString(tripId))).doesNotContain("Nhà cô Ba", "Quán bạn Tư");
    }

    // TC-02 · AC-T170-2
    @Test
    void tc02_movedToAnotherDestinationByPut_destinationChanges_idKept() throws Exception {
        String tripId = trip(TOKEN_USER_A);
        UUID pinned = pinned(tripId, DA_NANG);
        Act a = Act.of(1, P01, "09:00", "10:00");
        Act b = Act.of(1, pinned.toString(), "11:00", "12:00");
        choose(tripId, TOKEN_USER_A, List.of(a, b));

        MockHttpServletResponse r = send(putActivities(tripId, TOKEN_USER_A, activitiesBody(1,
                List.of(activity(a.id(), P01, "09:00", "10:00")),
                List.of(activity(b.id(), pinned.toString(), "11:00", "12:00")))));

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        assertThat(placeOf(r.getContentAsString(), 2, pinned)).containsEntry("destinationId", HOI_AN)
                .containsEntry("id", pinned.toString());
        assertThat(placeOf(read(tripId), 2, pinned)).containsEntry("destinationId", HOI_AN);
        assertThat(storedDestination(pinned)).isEqualTo(HOI_AN);
    }

    // §6.1 — cùng một nơi ở hai ngày: mỗi hoạt động theo ngày của nó, bảng lưu ngày muộn hơn
    @Test
    void tc02_samePlaceOnTwoDays_tableKeepsLaterDay() throws Exception {
        String tripId = trip(TOKEN_USER_A);
        UUID pinned = pinned(tripId, HOI_AN);
        Act a = Act.of(1, P01, "09:00", "10:00");
        Act b = Act.of(1, pinned.toString(), "11:00", "12:00");
        Act c = Act.of(2, pinned.toString(), "11:00", "12:00");
        choose(tripId, TOKEN_USER_A, List.of(a, b, c));
        String moved = activitiesBody(1, List.of(activity(b.id(), pinned.toString(), "13:00", "14:00")),
                List.of(activity(a.id(), P01, "09:00", "10:00"), activity(c.id(), pinned.toString(), "11:00", "12:00")));

        MockHttpServletResponse r = send(putActivities(tripId, TOKEN_USER_A, moved));

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        assertThat(placeOf(r.getContentAsString(), 1, pinned)).containsEntry("destinationId", DA_NANG);
        assertThat(placeOf(r.getContentAsString(), 2, pinned)).containsEntry("destinationId", HOI_AN);
        assertThat(storedDestination(pinned)).isEqualTo(HOI_AN);
    }

    // TC-03 · AC-T170-6
    @Test
    void tc03_newOption_unscheduledKept_dateIsFirstDayOfNearestDestination() throws Exception {
        String tripId = trip(TOKEN_USER_A);
        choose(tripId, TOKEN_USER_A, List.of(Act.of(1, P01, "09:00", "10:00")));
        UUID pinned = pinned(tripId, HOI_AN);
        unscheduled(tripId, pinned, start().minusDays(5));

        choose(tripId, TOKEN_USER_A, List.of(Act.of(1, P02, "09:00", "10:00")));

        Map<String, Object> row = suggestionOf(read(tripId), pinned);
        assertThat(row).containsEntry("reason", "user_added").containsEntry("date", start().plusDays(1).toString());
        assertThat((Map<String, Object>) row.get("place")).containsEntry("name", PINNED_NAME)
                .containsEntry("destinationId", HOI_AN);
        assertThat(storedDestination(pinned)).isEqualTo(HOI_AN);
    }

    // §6.1 — phương án mới không có ngày nào ở điểm đến gần nhất ⇒ ngày đầu của lịch, bảng đổi theo
    @Test
    void tc03_noDayInNearestDestination_firstDay_tableFollows() throws Exception {
        String tripId = trip(TOKEN_USER_A);
        choose(tripId, TOKEN_USER_A, List.of(Act.of(1, P01, "09:00", "10:00")));
        UUID pinned = pinned(tripId, HOI_AN);
        unscheduled(tripId, pinned, start().plusDays(1));
        UUID job = insertJob(jdbc, tripId, "succeeded");
        UUID option = insertOption(jdbc, job, 1, "valid", List.of(Act.of(1, P02, "09:00", "10:00")));

        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, option)).getStatus())
                .isEqualTo(201);

        assertThat(suggestionOf(read(tripId), pinned)).containsEntry("date", start().toString());
        assertThat(storedDestination(pinned)).isEqualTo(DA_NANG);
    }

    // TC-04 · §6.2
    @Test
    void tc04_placeOfAnotherTrip_notReturned() throws Exception {
        UUID other = pinned(trip(TOKEN_USER_B), DA_NANG);
        String tripId = trip(TOKEN_USER_A);
        choose(tripId, TOKEN_USER_A, List.of(Act.of(1, P01, "09:00", "10:00")));
        unscheduled(tripId, other, start());

        assertThat(read(tripId)).doesNotContain(PINNED_NAME.trim(), PINNED_ADDRESS, LAT);

        jdbc.update("UPDATE itinerary_activity SET place_id = ? WHERE place_id = ?", other, UUID.fromString(P01));
        MockHttpServletResponse r = send(getItinerary(tripId, TOKEN_USER_A));
        assertThat(r.getStatus()).isEqualTo(500);
        assertThat(r.getContentAsString()).doesNotContain(PINNED_NAME.trim(), PINNED_ADDRESS, LAT);
    }

    // TC-05 · AC-T170-4, 5, 8
    @Test
    void tc05_logsHaveNoNameAddressCoordinates_routeNotCached() throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        Logger app = (Logger) LoggerFactory.getLogger("com.aitravelplanner");
        Level before = app.getLevel();
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        root.addAppender(logs);
        app.setLevel(Level.DEBUG);
        try {
            String tripId = trip(TOKEN_USER_A);
            UUID pinned = pinned(tripId, DA_NANG);
            UUID manual = manual(tripId, DA_NANG);
            Act a = Act.of(1, P01, "09:00", "10:00");
            Act b = Act.of(1, pinned.toString(), "11:00", "12:00");
            Act c = Act.of(1, manual.toString(), "13:00", "14:00");
            Act d = Act.of(2, P02, "09:00", "10:00");
            choose(tripId, TOKEN_USER_A, List.of(a, b, c, d));
            doReturn(RouteResult.available(600, 3_000, "_p~iF~ps|U")).when(routes)
                    .route(any(), any(), any(), any(), any());

            MockHttpServletResponse r = send(putActivities(tripId, TOKEN_USER_A, activitiesBody(1, List.of(
                    activity(a.id(), P01, "09:00", "10:00"), activity(b.id(), pinned.toString(), "11:00", "12:30"),
                    activity(c.id(), manual.toString(), "13:00", "14:00")),
                    List.of(activity(d.id(), P02, "09:00", "10:00")))));

            assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
            List<Map<String, Object>> legs = JsonPath.read(r.getContentAsString(), "$.data.days[0].legs");
            assertThat(legs).hasSize(2);
            assertThat((Map<String, Object>) legs.get(0).get("duration")).containsEntry("status", "known");
            assertThat((Map<String, Object>) legs.get(1).get("duration")).containsEntry("status", "unknown")
                    .containsEntry("minutes", null);
            assertThat(count(jdbc, "SELECT count(*) FROM route_cache")).isZero();

            doThrow(new RouteUnavailableException("down")).when(routes).route(any(), any(), any(), any(), any());
            r = send(putActivities(tripId, TOKEN_USER_A, activitiesBody(2, List.of(
                    activity(a.id(), P01, "09:00", "10:00")), List.of(activity(d.id(), P02, "09:00", "10:00"),
                    activity(b.id(), pinned.toString(), "11:00", "12:30"),
                    activity(c.id(), manual.toString(), "13:00", "14:00")))));
            assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
            jdbc.update("DELETE FROM itinerary_custom_place WHERE id = ?", manual);
            assertThat(send(getItinerary(tripId, TOKEN_USER_A)).getStatus()).isEqualTo(500);
        } finally {
            app.setLevel(before);
            root.detachAppender(logs);
        }
        List<String> lines = new ArrayList<>();
        for (ILoggingEvent e : List.copyOf(logs.list)) {
            lines.add(e.getFormattedMessage() + (e.getThrowableProxy() == null ? ""
                    : ThrowableProxyUtil.asString(e.getThrowableProxy())));
        }
        assertThat(lines).anyMatch(l -> l.contains("itinerary edited"))
                .anyMatch(l -> l.contains("route provider unavailable"))
                .noneMatch(l -> l.contains(PINNED_NAME.trim()) || l.contains(MANUAL_NAME) || l.contains(PINNED_ADDRESS)
                        || l.contains(LAT) || l.contains(LNG));
    }

    // TC-06 · A1
    @Test
    void tc06_accountDeleted_tableEmpty() throws Exception {
        MockHttpServletResponse created = send(authed(post(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}"));
        assertThat(created.getStatus()).as(created.getContentAsString()).isEqualTo(201);
        String tripId = trip(TOKEN_GOOGLE_NEW);
        pinned(tripId, DA_NANG);
        manual(tripId, DA_NANG);
        assertThat(count(jdbc, "SELECT count(*) FROM itinerary_custom_place")).isEqualTo(2);

        assertThat(send(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).getStatus()).isEqualTo(200);

        assertThat(count(jdbc, "SELECT count(*) FROM itinerary_custom_place")).isZero();
    }

    // §6.2 — nhiều lịch một lần: một truy vấn cho bảng mới
    @Test
    void manyItineraries_oneQueryForCustomPlaces() throws Exception {
        List<Trip> all = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String tripId = trip(TOKEN_USER_A);
            choose(tripId, TOKEN_USER_A, List.of(Act.of(1, pinned(tripId, DA_NANG).toString(), "09:00", "10:00")));
            all.add(trips.get(new AccountRef(MockAccountSeeder.USER_A_ID), tripId));
        }
        Statistics stats = entityManagers.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            SharedItineraryReader.Result r = shared.readAll(all);

            assertThat(r.views()).hasSize(3);
            assertThat(r.unreadable()).isEmpty();
            assertThat(Arrays.stream(stats.getQueries()).filter(q -> q.contains("ItineraryCustomPlace") || q.contains("itinerary_custom_place"))
                    .mapToLong(q -> stats.getQueryStatistics(q).getExecutionCount()).sum()).isEqualTo(1);
        } finally {
            stats.setStatisticsEnabled(false);
            stats.clear();
        }
    }

    // §6.2 — xem trước chi phí không lỗi, vẫn báo thiếu giá
    @Test
    void previewCost_withCustomPlace_incomplete() throws Exception {
        String tripId = trip(TOKEN_USER_A);
        UUID manual = manual(tripId, DA_NANG);
        choose(tripId, TOKEN_USER_A, List.of(Act.of(1, manual.toString(), "09:00", "10:00")));
        AccountRef account = new AccountRef(MockAccountSeeder.USER_A_ID);
        ItineraryView view = itineraries.get(account, tripId);

        CostEstimate preview = itineraries.previewCost(trips.get(account, tripId), view, new ItineraryService.Variant(
                Map.of(start(), List.of(manual), start().plusDays(1), List.of()), Map.of(), Map.of()));

        assertThat(preview).usingRecursiveComparison().ignoringFields("calculatedAt").isEqualTo(view.costEstimate());
        assertThat(preview.isIncomplete()).isTrue();
    }
}
