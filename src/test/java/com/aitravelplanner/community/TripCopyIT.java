package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.trip.persistence.TripMockSeeder;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-060 · FR-BE-55 · {@code community-api.md} v0.1.2 §2.9. {@code …c0001}: {@code public} của A, Hà Nội 2 ngày có
 * lịch; {@code …c0002}: {@code link} của B; {@code …c0003}: {@code public} của A, không còn lịch (§5).
 */
@WebLayerTest
class TripCopyIT {

    static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final UUID SHARED_1 = CommunityMockSeeder.SHARED_TRIP_1;
    static final UUID SHARED_2 = CommunityMockSeeder.SHARED_TRIP_2;
    static final UUID SHARED_3 = CommunityMockSeeder.SHARED_TRIP_3;
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    void setUp() {
        reset();
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_trip_copy");
        jdbc.update("DELETE FROM community_post_like");
        jdbc.update("DELETE FROM community_comment_like");
        jdbc.update("DELETE FROM community_comment");
        jdbc.update("DELETE FROM community_hidden_post");
        jdbc.update("DELETE FROM community_report");
        jdbc.update("DELETE FROM community_link_access");
        jdbc.update("DELETE FROM community_shared_trip");
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        TestData.reset(jdbc);
        seeder.seed();
    }

    // TC-01, TC-02
    @Test
    void copy_createsPrivateTripWithSameDaysAndTimes_onlyScheduledPart() throws Exception {
        LocalDate start = tomorrow();
        MockHttpServletResponse r = copy(SHARED_1, TOKEN_USER_B, body(start, 8_000_000L, null));
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        assertThat((Boolean) JsonPath.read(r.getContentAsString(), "$.data.isNew")).isTrue();
        UUID tripId = UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.tripId"));

        assertThat(jdbc.queryForObject("SELECT account_id FROM trip WHERE id = ?", UUID.class, tripId))
                .isEqualTo(USER_B);
        assertThat(jdbc.queryForObject("SELECT budget_vnd FROM trip WHERE id = ?", Long.class, tripId))
                .isEqualTo(8_000_000L);
        assertThat(jdbc.queryForObject("SELECT start_date FROM trip WHERE id = ?", LocalDate.class, tripId))
                .isEqualTo(start);
        assertThat(jdbc.queryForObject("SELECT end_date FROM trip WHERE id = ?", LocalDate.class, tripId))
                .isEqualTo(start.plusDays(1));
        assertThat(jdbc.queryForList("SELECT destination_id FROM trip_destination WHERE trip_id = ? ORDER BY "
                + "position", UUID.class, tripId)).isEqualTo(jdbc.queryForList("SELECT destination_id FROM "
                + "trip_destination WHERE trip_id = ? ORDER BY position", UUID.class, TripMockSeeder.TRIP_1));
        // Chuyến mới riêng tư: không có dòng chia sẻ.
        assertThat(count("SELECT count(*) FROM community_shared_trip WHERE trip_id = ?", tripId)).isZero();

        List<Map<String, Object>> source = activities(TripMockSeeder.TRIP_1);
        List<Map<String, Object>> copied = activities(tripId);
        assertThat(copied).hasSameSizeAs(source).isNotEmpty();
        for (int i = 0; i < source.size(); i++) {
            assertThat(copied.get(i).get("day_index")).isEqualTo(source.get(i).get("day_index"));
            assertThat(copied.get(i).get("place_id")).isEqualTo(source.get(i).get("place_id"));
            assertThat(copied.get(i).get("start_time")).isEqualTo(source.get(i).get("start_time"));
            assertThat(copied.get(i).get("end_time")).isEqualTo(source.get(i).get("end_time"));
        }

        mvc.perform(authed(get(ApiPaths.ITINERARY_TRIP_ITINERARY.replace("{tripId}", tripId.toString())),
                        TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.sourceOptionKind").value("valid"))
                .andExpect(jsonPath("$.data.unscheduledSuggestions").isEmpty())
                .andExpect(jsonPath("$.data.lodgingOptions").isEmpty())
                .andExpect(jsonPath("$.data.days[0].date").value(start.toString()))
                .andExpect(jsonPath("$.data.days[1].date").value(start.plusDays(1).toString()))
                .andExpect(jsonPath("$.data.days[0].diningOptions").isEmpty())
                .andExpect(jsonPath("$.data.days[1].diningOptions").isEmpty())
                .andExpect(jsonPath("$.data.days[0].activities[0].isPinned").value(false))
                .andExpect(jsonPath("$.data.days[0].activities[0].isManuallyEdited").value(false))
                .andExpect(jsonPath("$.data.days[*].legs[*].scope", hasItem("intracity")));
    }

    // Review PR #97: chặng liên tỉnh của chuyến gốc đi theo bản chép (bộ tính lại chỉ dựng chặng nội thành).
    @Test
    void copy_carriesIntercityLegs() throws Exception {
        UUID day2 = jdbc.queryForObject("SELECT d.id FROM itinerary_day d JOIN itinerary i ON i.id = d.itinerary_id "
                + "WHERE i.trip_id = ? AND d.day_index = 2", UUID.class, TripMockSeeder.TRIP_1);
        jdbc.update("UPDATE itinerary_day SET is_intercity_travel_day = true WHERE id = ?", day2);
        jdbc.update("INSERT INTO itinerary_leg (id, day_id, scope, from_destination_id, to_destination_id, "
                + "transport_mode, duration_minutes, distance_meters, cost_vnd, source, is_estimate, route_status) "
                + "VALUES (?, ?, 'intercity', ?::uuid, ?::uuid, 'car', 180, 170000, 450000, 'intercity_table', "
                + "true, 'available')", UUID.randomUUID(), day2, "01900000-0000-7000-8000-000000000002",
                "01900000-0000-7000-8000-000000000001");

        UUID tripId = copied(SHARED_1, TOKEN_USER_B);

        mvc.perform(authed(get(ApiPaths.ITINERARY_TRIP_ITINERARY.replace("{tripId}", tripId.toString())),
                        TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.days[1].isIntercityTravelDay").value(true))
                .andExpect(jsonPath("$.data.days[1].legs[?(@.scope == 'intercity')].cost.amountVnd",
                        hasItem(450000)))
                .andExpect(jsonPath("$.data.days[1].legs[?(@.scope == 'intercity')].transportMode", hasItem("car")))
                .andExpect(jsonPath("$.data.days[0].legs[?(@.scope == 'intercity')]").isEmpty());
    }

    // TC-03
    @Test
    void copyAgain_otherKey_returnsSameTrip() throws Exception {
        UUID first = copied(SHARED_1, TOKEN_USER_B);
        MockHttpServletResponse again = copy(SHARED_1, TOKEN_USER_B, body(tomorrow().plusDays(5), 1L, 9));
        assertThat(again.getStatus()).as(again.getContentAsString()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(again.getContentAsString(), "$.data.isNew")).isFalse();
        assertThat(JsonPath.<String>read(again.getContentAsString(), "$.data.tripId")).isEqualTo(first.toString());
        assertThat(count("SELECT count(*) FROM trip WHERE account_id = ?", USER_B)).isEqualTo(tripsOfB(1));
    }

    // TC-04
    @Test
    void noItinerary_409_unlessAlreadyCopied() throws Exception {
        MockHttpServletResponse r = copy(SHARED_3, TOKEN_USER_B, body(tomorrow(), 8_000_000L, null));
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(409);
        assertThat(JsonPath.<String>read(r.getContentAsString(), "$.error.code"))
                .isEqualTo("COMMUNITY_COPY_NO_ITINERARY");

        UUID first = copied(SHARED_1, TOKEN_USER_B);
        jdbc.update("DELETE FROM itinerary WHERE trip_id = ?", TripMockSeeder.TRIP_1);
        MockHttpServletResponse again = copy(SHARED_1, TOKEN_USER_B, body(tomorrow(), 8_000_000L, null));
        assertThat(again.getStatus()).as(again.getContentAsString()).isEqualTo(200);
        assertThat(JsonPath.<String>read(again.getContentAsString(), "$.data.tripId")).isEqualTo(first.toString());
    }

    // TC-05
    @Test
    void ownTrip_422_linkNotOpened_404() throws Exception {
        MockHttpServletResponse own = copy(SHARED_1, TOKEN_USER_A, body(tomorrow(), 8_000_000L, null));
        assertThat(own.getStatus()).as(own.getContentAsString()).isEqualTo(422);
        assertThat(JsonPath.<String>read(own.getContentAsString(), "$.error.code"))
                .isEqualTo("COMMUNITY_COPY_OWN_TRIP");

        MockHttpServletResponse link = copy(SHARED_2, TOKEN_USER_A, body(tomorrow(), 8_000_000L, null));
        assertThat(link.getStatus()).as(link.getContentAsString()).isEqualTo(404);
        assertThat(JsonPath.<String>read(link.getContentAsString(), "$.error.code"))
                .isEqualTo("COMMUNITY_SHARED_TRIP_NOT_FOUND");
        MockHttpServletResponse malformed = copyRaw("not-a-uuid", TOKEN_USER_B, body(tomorrow(), 8_000_000L, null));
        assertThat(malformed.getStatus()).isEqualTo(404);
        assertThat(count("SELECT count(*) FROM community_trip_copy")).isZero();
    }

    // TC-06
    @Test
    void pastStartDate_orMissingBudget_422_noTrip() throws Exception {
        int before = count("SELECT count(*) FROM trip");
        MockHttpServletResponse past = copy(SHARED_1, TOKEN_USER_B,
                body(LocalDate.now(ZONE).minusDays(1), 8_000_000L, null));
        assertThat(past.getStatus()).as(past.getContentAsString()).isEqualTo(422);
        assertThat(JsonPath.<String>read(past.getContentAsString(), "$.error.code"))
                .isEqualTo("TRIP_VALIDATION_FAILED");
        assertThat(JsonPath.<List<String>>read(past.getContentAsString(),
                "$.error.details.fieldErrors[?(@.field == 'startDate')].code"))
                .containsExactly("TRIP_START_DATE_IN_PAST");
        assertThat(JsonPath.<List<String>>read(past.getContentAsString(), "$.error.details.fieldErrors[*].field"))
                .doesNotContain("endDate");

        MockHttpServletResponse noBudget = copy(SHARED_1, TOKEN_USER_B,
                "{\"startDate\":\"" + tomorrow() + "\"}");
        assertThat(noBudget.getStatus()).as(noBudget.getContentAsString()).isEqualTo(422);
        assertThat(JsonPath.<String>read(noBudget.getContentAsString(), "$.error.code"))
                .isEqualTo("TRIP_VALIDATION_FAILED");
        assertThat(JsonPath.<List<String>>read(noBudget.getContentAsString(),
                "$.error.details.fieldErrors[*].field")).contains("budgetVnd");
        assertThat(count("SELECT count(*) FROM trip")).isEqualTo(before);
        assertThat(count("SELECT count(*) FROM community_trip_copy")).isZero();
    }

    // TC-07
    @Test
    void deletingAccount_removesCopiedTripAndRecord_sourceKept() throws Exception {
        register(mvc, TOKEN_GOOGLE_NEW);
        UUID tripId = copied(SHARED_1, TOKEN_GOOGLE_NEW);
        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM trip WHERE id = ?", tripId)).isZero();
        assertThat(count("SELECT count(*) FROM community_trip_copy")).isZero();
        assertThat(count("SELECT count(*) FROM trip WHERE id = ?", TripMockSeeder.TRIP_1)).isEqualTo(1);
    }

    // TC-08
    @Test
    void travelerCountMissing_takenFromSource_givenUsed() throws Exception {
        UUID tripId = copied(SHARED_1, TOKEN_USER_B);
        assertThat(jdbc.queryForObject("SELECT traveler_count FROM trip WHERE id = ?", Integer.class, tripId))
                .isEqualTo(jdbc.queryForObject("SELECT traveler_count FROM trip WHERE id = ?", Integer.class,
                        TripMockSeeder.TRIP_1));

        register(mvc, TOKEN_GOOGLE_NEW);
        MockHttpServletResponse r = copy(SHARED_1, TOKEN_GOOGLE_NEW, body(tomorrow(), 8_000_000L, 5));
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        UUID other = UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.tripId"));
        assertThat(jdbc.queryForObject("SELECT traveler_count FROM trip WHERE id = ?", Integer.class, other))
                .isEqualTo(5);
    }

    // TC-09
    @Test
    void sharedTrip_copiedTripId() throws Exception {
        sharedTrip(SHARED_1, TOKEN_USER_B).andExpect(jsonPath("$.data.copiedTripId").isEmpty());
        UUID tripId = copied(SHARED_1, TOKEN_USER_B);
        sharedTrip(SHARED_1, TOKEN_USER_B).andExpect(jsonPath("$.data.copiedTripId").value(tripId.toString()));
        sharedTrip(SHARED_1, TOKEN_USER_A).andExpect(jsonPath("$.data.copiedTripId").isEmpty());
    }

    // TC-10
    @Test
    void deleteCopiedThenCopyAgain_new_sourceDeleted_copyKept() throws Exception {
        UUID first = copied(SHARED_1, TOKEN_USER_B);
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID.replace("{tripId}", first.toString())), TOKEN_USER_B))
                .andExpect(status().isOk());
        MockHttpServletResponse r = copy(SHARED_1, TOKEN_USER_B, body(tomorrow(), 8_000_000L, null));
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        assertThat((Boolean) JsonPath.read(r.getContentAsString(), "$.data.isNew")).isTrue();
        UUID second = UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.tripId"));
        assertThat(second).isNotEqualTo(first);

        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID.replace("{tripId}",
                        TripMockSeeder.TRIP_1.toString())), TOKEN_USER_A))
                .andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM trip WHERE id = ?", second)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM community_trip_copy")).isZero();
    }

    // TASK-171 TC-07
    @Test
    void copy_leavesOutOwnPlaces_scheduledAndUnscheduled() throws Exception {
        List<Map<String, Object>> source = activities(TripMockSeeder.TRIP_1);
        UUID scheduled = ownPlace();
        UUID unscheduled = ownPlace();
        jdbc.update("INSERT INTO itinerary_activity (id, day_id, place_id, start_time, end_time, is_pinned, "
                + "is_manually_edited, created_at, updated_at) SELECT ?, d.id, ?, '18:00', '19:30', true, true, now(), "
                + "now() FROM itinerary_day d JOIN itinerary i ON i.id = d.itinerary_id WHERE i.trip_id = ? "
                + "AND d.day_index = 1", UUID.randomUUID(), scheduled, TripMockSeeder.TRIP_1);
        jdbc.update("UPDATE itinerary SET unscheduled_suggestions = ?::jsonb WHERE trip_id = ?", "[{\"place\":{\"id\":\""
                + unscheduled + "\"},\"reason\":\"user_added\",\"date\":\"2027-01-10\"}]", TripMockSeeder.TRIP_1);
        assertThat(activities(TripMockSeeder.TRIP_1)).hasSize(source.size() + 1);

        UUID tripId = copied(SHARED_1, TOKEN_USER_B);

        assertThat(activities(tripId)).extracting(a -> a.get("place_id")).isEqualTo(source.stream()
                .map(a -> a.get("place_id")).toList());
        assertThat(count("SELECT count(*) FROM itinerary_custom_place")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM itinerary_custom_place WHERE trip_id = ?", tripId)).isZero();
        String body = mvc.perform(authed(get(ApiPaths.ITINERARY_TRIP_ITINERARY.replace("{tripId}",
                        tripId.toString())), TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unscheduledSuggestions").isEmpty())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).doesNotContain("Nhà cô Ba", "12 Trần Phú", scheduled.toString(), unscheduled.toString());
    }

    /** Nơi tự thêm của chuyến gốc, ghi thẳng vào bảng. */
    private UUID ownPlace() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary_custom_place (id, trip_id, destination_id, origin, kind, name, address, lat, "
                + "lng, created_at) VALUES (?, ?, '01900000-0000-7000-8000-000000000001', 'user_pinned', 'attraction', "
                + "'Nhà cô Ba', '12 Trần Phú', 21.0271234, 105.8367891, now())", id, TripMockSeeder.TRIP_1);
        return id;
    }

    private UUID copied(UUID sharedTripId, String token) throws Exception {
        MockHttpServletResponse r = copy(sharedTripId, token, body(tomorrow(), 8_000_000L, null));
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        return UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.tripId"));
    }

    private MockHttpServletResponse copy(UUID sharedTripId, String token, String body) throws Exception {
        return copyRaw(sharedTripId.toString(), token, body);
    }

    private MockHttpServletResponse copyRaw(String sharedTripId, String token, String body) throws Exception {
        return mvc.perform(authed(post(ApiPaths.COMMUNITY_SHARED_TRIP_COPIES.replace("{sharedTripId}",
                        sharedTripId)), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
    }

    private ResultActions sharedTrip(UUID id, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_SHARED_TRIP.replace("{sharedTripId}", id.toString())), token));
    }

    private static String body(LocalDate start, Long budget, Integer travelers) {
        return "{\"startDate\":\"" + start + "\",\"budgetVnd\":" + budget
                + (travelers == null ? "" : ",\"travelerCount\":" + travelers) + "}";
    }

    private static LocalDate tomorrow() {
        return LocalDate.now(ZONE).plusDays(1);
    }

    /** Hoạt động theo ngày rồi giờ. */
    private List<Map<String, Object>> activities(UUID tripId) {
        return jdbc.queryForList("SELECT d.day_index, a.place_id, a.start_time, a.end_time FROM itinerary_activity a "
                + "JOIN itinerary_day d ON d.id = a.day_id JOIN itinerary i ON i.id = d.itinerary_id "
                + "WHERE i.trip_id = ? ORDER BY d.day_index, a.start_time, a.end_time", tripId);
    }

    /** Số chuyến của B: chuyến mẫu {@code …d0002} + {@code copies} chuyến chép. */
    private int tripsOfB(int copies) {
        return 1 + copies;
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
