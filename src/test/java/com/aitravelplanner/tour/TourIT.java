package com.aitravelplanner.tour;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-218 · FR-BE-70 — {@code tour-api.md} v0.1 qua HTTP, trên bộ tour mẫu của V59. */
@WebLayerTest
class TourIT {

    static final String DA_LAT = "01900000-0000-7000-8000-000000000004";
    static final String DATANLA = "01900000-0000-7000-8000-0000000d0401";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
        jdbc.update("UPDATE tour SET is_hidden = false");
    }

    static MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    @Test
    void list_sampleToursOfDestination() throws Exception {
        mvc.perform(as(TOKEN_USER_A, get(ApiPaths.TOUR_TOURS).param("destinationId", DA_LAT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(4)))
                .andExpect(jsonPath("$.data[0]", aMapWithSize(10)))
                .andExpect(jsonPath("$.data[0].id").value(DATANLA))
                .andExpect(jsonPath("$.data[0].price.amountVnd").value(390000))
                .andExpect(jsonPath("$.data[0].price.unit").value("per_person"))
                .andExpect(jsonPath("$.data[0].duration.minutes").value(240))
                .andExpect(jsonPath("$.data[0].rating").value(nullValue()))
                .andExpect(jsonPath("$.data[0].isSample").value(true))
                .andExpect(jsonPath("$.pagination.total").value(4));
    }

    @Test
    void list_searchWithoutMarks() throws Exception {
        mvc.perform(as(TOKEN_USER_A, get(ApiPaths.TOUR_TOURS).param("destinationId", DA_LAT).param("q", "duong ham")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].name", contains("Đường hầm điêu khắc và Thung lũng Tình yêu")));
    }

    @Test
    void list_missingDestination() throws Exception {
        mvc.perform(as(TOKEN_USER_A, get(ApiPaths.TOUR_TOURS)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("TOUR_QUERY_INVALID"));
    }

    @Test
    void detail_withAndWithoutTrip() throws Exception {
        mvc.perform(as(TOKEN_USER_A, get(ApiPaths.TOUR_TOUR, DATANLA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", aMapWithSize(14)))
                .andExpect(jsonPath("$.data.providerUrl").value(nullValue()))
                .andExpect(jsonPath("$.data.includes", contains("Xe đưa đón", "Hướng dẫn viên", "Vé vào cổng")))
                .andExpect(jsonPath("$.data.isInItinerary").value(nullValue()));

        String tripId = createTrip(mvc, TOKEN_USER_A);
        mvc.perform(as(TOKEN_USER_A, get(ApiPaths.TOUR_TOUR, DATANLA).param("tripId", tripId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isInItinerary").value(false));
        mvc.perform(as(TOKEN_USER_B, get(ApiPaths.TOUR_TOUR, DATANLA).param("tripId", tripId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
    }

    @Test
    void hiddenTour_isGone() throws Exception {
        jdbc.update("UPDATE tour SET is_hidden = true WHERE id = ?::uuid", DATANLA);

        mvc.perform(as(TOKEN_USER_A, get(ApiPaths.TOUR_TOUR, DATANLA)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TOUR_NOT_FOUND"));
        mvc.perform(as(TOKEN_USER_A, get(ApiPaths.TOUR_TOURS).param("destinationId", DA_LAT)))
                .andExpect(jsonPath("$.data", hasSize(3)));
    }
}
