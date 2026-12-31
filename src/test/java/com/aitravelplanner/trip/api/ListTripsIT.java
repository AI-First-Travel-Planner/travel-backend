package com.aitravelplanner.trip.api;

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

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-006 · FR-BE-17 (AC-BE-17.1, 17.2, 17.5) · R-03 — {@code GET /trip/trips}. */
@WebLayerTest
class ListTripsIT {

    static final String DA_NANG = "01900000-0000-7000-8000-000000000002";
    static final String HOI_AN = "01900000-0000-7000-8000-000000000003";
    static final String HA_NOI = "01900000-0000-7000-8000-000000000001";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    String createTrip(String token, String... destinationIds) throws Exception {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        String ids = String.join("\",\"", destinationIds);
        String json = "{\"destinationIds\":[\"" + ids + "\"],\"startDate\":\"" + today.plusDays(10)
                + "\",\"endDate\":\"" + today.plusDays(12) + "\",\"budgetVnd\":10000000}";
        String response = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    void setUpdatedAt(String tripId, String instant) {
        jdbc.update("UPDATE trip SET updated_at = ? WHERE id = ?::uuid", Timestamp.from(Instant.parse(instant)), tripId);
    }

    List<String> listIds(String token, String query) throws Exception {
        String response = mvc.perform(authed(get(ApiPaths.TRIP_TRIPS + query), token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data[*].id");
    }

    @Test
    void list_returnsOnlyCallersTrips() throws Exception {
        String a1 = createTrip(TOKEN_USER_A, DA_NANG);
        String a2 = createTrip(TOKEN_USER_A, HOI_AN);
        String a3 = createTrip(TOKEN_USER_A, HA_NOI);
        String b1 = createTrip(TOKEN_USER_B, DA_NANG);

        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data", hasSize(3)))
                .andExpect(jsonPath("$.data[*].id", containsInAnyOrder(a1, a2, a3)))
                .andExpect(jsonPath("$.data[*].id", not(hasItem(b1))))
                .andExpect(jsonPath("$.pagination.total").value(3));

        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains(b1)))
                .andExpect(jsonPath("$.pagination.total").value(1));
    }

    @Test
    void list_sameAccountOtherCall_seesTripCreatedEarlier() throws Exception {
        String id = createTrip(TOKEN_USER_A, DA_NANG, HOI_AN);
        assertThat(listIds(TOKEN_USER_A, "")).containsExactly(id);
    }

    @Test
    void list_ordersByUpdatedAtDescending() throws Exception {
        String oldest = createTrip(TOKEN_USER_A, DA_NANG);
        String newest = createTrip(TOKEN_USER_A, HOI_AN);
        String middle = createTrip(TOKEN_USER_A, HA_NOI);
        setUpdatedAt(oldest, "2026-10-01T00:00:00Z");
        setUpdatedAt(newest, "2026-10-03T00:00:00Z");
        setUpdatedAt(middle, "2026-10-02T00:00:00Z");

        assertThat(listIds(TOKEN_USER_A, "")).containsExactly(newest, middle, oldest);
    }

    @Test
    void list_sameUpdatedAt_ordersByIdDescending() throws Exception {
        String first = createTrip(TOKEN_USER_A, DA_NANG);
        String second = createTrip(TOKEN_USER_A, HOI_AN);
        setUpdatedAt(first, "2026-10-01T00:00:00Z");
        setUpdatedAt(second, "2026-10-01T00:00:00Z");

        List<String> expected = new ArrayList<>(List.of(first, second));
        expected.sort((x, y) -> UUID.fromString(y).compareTo(UUID.fromString(x)));
        assertThat(listIds(TOKEN_USER_A, "")).containsExactlyElementsOf(expected);
        // UUIDv7: chuyến tạo sau có id lớn hơn
        assertThat(expected.getFirst()).isEqualTo(second);
    }

    @Test
    void list_paginates_withoutDuplicatesOrGaps() throws Exception {
        String t1 = createTrip(TOKEN_USER_A, DA_NANG);
        String t2 = createTrip(TOKEN_USER_A, HOI_AN);
        String t3 = createTrip(TOKEN_USER_A, HA_NOI);
        setUpdatedAt(t1, "2026-10-01T00:00:00Z");
        setUpdatedAt(t2, "2026-10-02T00:00:00Z");
        setUpdatedAt(t3, "2026-10-03T00:00:00Z");

        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS).param("limit", "2").param("offset", "0"), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains(t3, t2)))
                .andExpect(jsonPath("$.pagination.limit").value(2))
                .andExpect(jsonPath("$.pagination.offset").value(0))
                .andExpect(jsonPath("$.pagination.total").value(3));
        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS).param("limit", "2").param("offset", "2"), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains(t1)))
                .andExpect(jsonPath("$.pagination.offset").value(2))
                .andExpect(jsonPath("$.pagination.total").value(3));
        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS).param("limit", "2").param("offset", "1"), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains(t2, t1)));
    }

    @Test
    void list_offsetBeyondTotal_returnsEmpty() throws Exception {
        createTrip(TOKEN_USER_A, DA_NANG);
        createTrip(TOKEN_USER_A, HOI_AN);
        createTrip(TOKEN_USER_A, HA_NOI);
        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS).param("offset", "10"), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(3));
    }

    @Test
    void list_noTrips_returnsEmptyWithDefaults() throws Exception {
        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.limit").value(20))
                .andExpect(jsonPath("$.pagination.offset").value(0))
                .andExpect(jsonPath("$.pagination.total").value(0));
    }

    @Test
    void list_limitOffsetOutOfRange_returns422() throws Exception {
        for (String[] q : new String[][]{{"limit", "0"}, {"limit", "51"}, {"offset", "-1"}}) {
            mvc.perform(authed(get(ApiPaths.TRIP_TRIPS).param(q[0], q[1]), TOKEN_USER_A))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        }
    }

    @Test
    void list_itemHasExactlyTripSummaryFields() throws Exception {
        String id = createTrip(TOKEN_USER_A, DA_NANG, HOI_AN);
        String response = mvc.perform(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(id))
                .andExpect(jsonPath("$.data[0].destinations[*].destinationId", contains(DA_NANG, HOI_AN)))
                .andExpect(jsonPath("$.data[0].destinations[*].name", contains("Đà Nẵng", "Hội An")))
                .andExpect(jsonPath("$.data[0].destinations[*].order", contains(1, 2)))
                .andExpect(jsonPath("$.data[0].calendarDays").value(3))
                .andExpect(jsonPath("$.data[0].budgetVnd").value(10000000))
                .andExpect(jsonPath("$.data[0].hasItinerary").value(false))
                .andExpect(jsonPath("$.data[0].itineraryMismatch").value(false))
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> item = JsonPath.read(response, "$.data[0]");
        assertThat(item.keySet()).containsExactlyInAnyOrder("id", "destinations", "startDate", "endDate",
                "calendarDays", "budgetVnd", "hasItinerary", "itineraryMismatch", "planning", "myRole", "memberCount", "updatedAt");
        assertThat(item).containsEntry("planning", null);
    }

    @Test
    void list_noToken_returns401() throws Exception {
        mvc.perform(get(ApiPaths.TRIP_TRIPS))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
    }

    @Test
    void list_unregisteredAccount_returns403() throws Exception {
        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_GOOGLE_NEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }
}
