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

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-005 · FR-BE-14 (AC-BE-14.1 → 14.4) · FR-BE-17 (AC-BE-17.3, 17.4 nhánh null) · R-03. */
@WebLayerTest
class TripQueryIT {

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

    String createTripForUserA() throws Exception {
        String start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10).toString();
        String end = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(12).toString();
        String json = "{\"destinationIds\":[\"01900000-0000-7000-8000-000000000002\","
                + "\"01900000-0000-7000-8000-000000000003\"],\"startDate\":\"" + start + "\",\"endDate\":\"" + end
                + "\",\"budgetVnd\":10000000}";
        String response = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), TOKEN_USER_A)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    @Test
    void destinations_returnsSixFixedRecordsInOrder() throws Exception {
        mvc.perform(authed(get(ApiPaths.TRIP_DESTINATIONS), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data", hasSize(6)))
                .andExpect(jsonPath("$.data[*].code",
                        contains("ha_noi", "da_nang", "hoi_an", "da_lat", "tp_hcm", "vung_tau")))
                .andExpect(jsonPath("$.data[*].id", contains(
                        "01900000-0000-7000-8000-000000000001",
                        "01900000-0000-7000-8000-000000000002",
                        "01900000-0000-7000-8000-000000000003",
                        "01900000-0000-7000-8000-000000000004",
                        "01900000-0000-7000-8000-000000000005",
                        "01900000-0000-7000-8000-000000000006")))
                .andExpect(jsonPath("$.data[*].name",
                        contains("Hà Nội", "Đà Nẵng", "Hội An", "Đà Lạt", "TP.HCM", "Vũng Tàu")))
                .andExpect(jsonPath("$.data[*].timezone", contains("Asia/Ho_Chi_Minh", "Asia/Ho_Chi_Minh",
                        "Asia/Ho_Chi_Minh", "Asia/Ho_Chi_Minh", "Asia/Ho_Chi_Minh", "Asia/Ho_Chi_Minh")))
                .andExpect(jsonPath("$.pagination.limit").value(20))
                .andExpect(jsonPath("$.pagination.offset").value(0))
                .andExpect(jsonPath("$.pagination.total").value(6));
    }

    @Test
    void destinations_paginates() throws Exception {
        mvc.perform(authed(get(ApiPaths.TRIP_DESTINATIONS).param("limit", "2").param("offset", "4"), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", contains("tp_hcm", "vung_tau")))
                .andExpect(jsonPath("$.pagination.limit").value(2))
                .andExpect(jsonPath("$.pagination.offset").value(4))
                .andExpect(jsonPath("$.pagination.total").value(6));
        mvc.perform(authed(get(ApiPaths.TRIP_DESTINATIONS).param("offset", "10"), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(6));
    }

    @Test
    void destinations_paginationOutOfRange_returns422() throws Exception {
        for (String[] p : new String[][]{{"limit", "0"}, {"limit", "51"}, {"offset", "-1"}}) {
            mvc.perform(authed(get(ApiPaths.TRIP_DESTINATIONS).param(p[0], p[1]), TOKEN_USER_A))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        }
    }

    @Test
    void destinations_requireRegisteredAccount() throws Exception {
        mvc.perform(get(ApiPaths.TRIP_DESTINATIONS))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
        mvc.perform(authed(get(ApiPaths.TRIP_DESTINATIONS), TOKEN_GOOGLE_NEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }

    @Test
    void tripDetail_ownTrip_returns200WithPlanningNull() throws Exception {
        String id = createTripForUserA();
        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.destinations[*].order", contains(1, 2)))
                .andExpect(jsonPath("$.data.calendarDays").value(3))
                .andExpect(jsonPath("$.data.hasItinerary").value(false))
                .andExpect(jsonPath("$.data.planning").isEmpty());
    }

    @Test
    void tripDetail_otherUsersTrip_returns404() throws Exception {
        String id = createTripForUserA();
        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
    }

    @Test
    void tripDetail_unknownOrMalformedId_returns404() throws Exception {
        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, UUID.randomUUID().toString()), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, "abc"), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
    }

    @Test
    void tripDetail_unregisteredAccount_returns403() throws Exception {
        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, UUID.randomUUID().toString()), TOKEN_GOOGLE_NEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }

    @Test
    void tripDetail_noToken_returns401() throws Exception {
        mvc.perform(get(ApiPaths.TRIP_TRIP_BY_ID, UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
    }

    // TASK-169 TC-13 · AC-T169-9, AC-BE-14.5 — bảng §5b của phiếu
    @Test
    void task169_tc13_destinations_haveCenterCoordinates() throws Exception {
        mvc.perform(authed(get(ApiPaths.TRIP_DESTINATIONS), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].coordinates.lat",
                        contains(21.028333, 16.068501, 15.879586, 11.940242, 10.775556, 10.348189)))
                .andExpect(jsonPath("$.data[*].coordinates.lng",
                        contains(105.854041, 108.224024, 108.331941, 108.437576, 106.701944, 107.075335)));
    }
}
