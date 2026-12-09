package com.aitravelplanner.trip.api;

import com.aitravelplanner.common.api.ApiPaths;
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
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-035 §10 TC-13, TC-14 — {@code intercityTransport} của chuyến đi ({@code trip-api.md} v0.2 §3.2, §2.5). */
@WebLayerTest
class TripIntercityTransportIT {

    static final String HN = "01900000-0000-7000-8000-000000000001";
    static final String DN = "01900000-0000-7000-8000-000000000002";
    static final MediaType MERGE_PATCH = MediaType.parseMediaType("application/merge-patch+json");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    ResultActions create(String intercity) throws Exception {
        LocalDate start = LocalDate.now().plusDays(10);
        String body = "{\"destinationIds\":[\"" + HN + "\",\"" + DN + "\"],\"startDate\":\"" + start
                + "\",\"endDate\":\"" + start.plusDays(3) + "\",\"budgetVnd\":9000000"
                + (intercity == null ? "" : ",\"intercityTransport\":" + intercity) + "}";
        return mvc.perform(post(ApiPaths.TRIP_TRIPS).header("Authorization", "Bearer " + TOKEN_USER_A)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json").content(body));
    }

    @Test
    void tc13_storesReturnsAndPatchesWithoutMismatch() throws Exception {
        String created = create("\"train\"")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.intercityTransport").value("train"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");

        mvc.perform(get(ApiPaths.TRIP_TRIP_BY_ID, id).header("Authorization", "Bearer " + TOKEN_USER_A))
                .andExpect(jsonPath("$.data.intercityTransport").value("train"));

        mvc.perform(patch(ApiPaths.TRIP_TRIP_BY_ID, id).header("Authorization", "Bearer " + TOKEN_USER_A)
                        .contentType(MERGE_PATCH).content("{\"version\":1,\"intercityTransport\":\"plane\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.intercityTransport").value("plane"))
                .andExpect(jsonPath("$.data.itineraryMismatch").value(false))
                .andExpect(jsonPath("$.data.itineraryMismatchReasons", empty()));

        mvc.perform(patch(ApiPaths.TRIP_TRIP_BY_ID, id).header("Authorization", "Bearer " + TOKEN_USER_A)
                        .contentType(MERGE_PATCH).content("{\"version\":2,\"intercityTransport\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.intercityTransport").value(nullValue()));

        mvc.perform(patch(ApiPaths.TRIP_TRIP_BY_ID, id).header("Authorization", "Bearer " + TOKEN_USER_A)
                        .contentType(MERGE_PATCH).content("{\"version\":3,\"travelerCount\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.intercityTransport").value(nullValue()));
    }

    @Test
    void tc13b_absentIsNull() throws Exception {
        create(null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.intercityTransport").value(nullValue()));
    }

    @Test
    void tc14_rejectsIntracityOrUnknownMode() throws Exception {
        for (String mode : new String[]{"\"walking\"", "\"motorbike\"", "\"boat\""}) {
            create(mode)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("intercityTransport"))
                    .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("TRIP_ENUM_INVALID"));
        }
    }
}
