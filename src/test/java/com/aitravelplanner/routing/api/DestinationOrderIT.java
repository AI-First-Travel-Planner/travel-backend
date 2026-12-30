package com.aitravelplanner.routing.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-035 §10 TC-08 → TC-12, TASK-173 §10 TC-04, TC-05 — {@code GET /routing/destination-order}
 * ({@code route-api.md} v0.3 §2.2).
 */
@WebLayerTest
class DestinationOrderIT {

    static final String HN = "01900000-0000-7000-8000-000000000001";
    static final String DN = "01900000-0000-7000-8000-000000000002";
    static final String DL = "01900000-0000-7000-8000-000000000004";
    static final String HCM = "01900000-0000-7000-8000-000000000005";
    static final Instant OLD = Instant.parse("2026-12-01T00:00:00Z");
    static final Instant NEW = Instant.parse("2026-12-09T00:00:00Z");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
        jdbc.update("DELETE FROM intercity_leg");
    }

    void leg(String from, String to, String mode, int minutes, Instant updatedAt) {
        jdbc.update("""
                        INSERT INTO intercity_leg (from_destination_id, to_destination_id, transport_mode,
                                                   duration_minutes, source_name, updated_at)
                        VALUES (?, ?, ?, ?, 'Nguồn thử', ?)""",
                UUID.fromString(from), UUID.fromString(to), mode, minutes, Timestamp.from(updatedAt));
    }

    /** Bảng máy bay TC-01; chiều HCM → HN mới hơn các dòng còn lại. */
    void planeTriangle() {
        leg(HN, DN, "plane", 80, OLD);
        leg(DN, HCM, "plane", 85, OLD);
        leg(HN, HCM, "plane", 130, NEW);
        leg(HCM, DN, "plane", 85, OLD);
        leg(DN, HN, "plane", 80, OLD);
        leg(HCM, HN, "plane", 130, OLD);
    }

    ResultActions order(String ids, String mode) throws Exception {
        var b = get(ApiPaths.ROUTING_DESTINATION_ORDER).header("Authorization", "Bearer " + TOKEN_USER_A);
        if (ids != null) {
            b = b.param("destinationIds", ids);
        }
        if (mode != null) {
            b = b.param("intercityTransport", mode);
        }
        return mvc.perform(b);
    }

    @Test
    void tc08_suggestsShorterOrderWithSource() throws Exception {
        planeTriangle();

        order(HN + "," + HCM + "," + DN, "plane")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("suggested"))
                .andExpect(jsonPath("$.data.intercityTransport").value("plane"))
                .andExpect(jsonPath("$.data.inputOrder", contains(HN, HCM, DN)))
                .andExpect(jsonPath("$.data.suggestedOrder", contains(HN, DN, HCM)))
                .andExpect(jsonPath("$.data.inputTotalTravelMinutes").value(215))
                .andExpect(jsonPath("$.data.suggestedTotalTravelMinutes").value(165))
                .andExpect(jsonPath("$.data.source.name").value("Bảng chặng liên tỉnh"))
                .andExpect(jsonPath("$.data.source.isEstimate").value(true))
                .andExpect(jsonPath("$.data.source.updatedAt").value("2026-12-09T00:00:00Z"));
    }

    @Test
    void tc08b_missingPairForChosenModeIsInsufficientEvenIfOtherModeHasData() throws Exception {
        planeTriangle();
        leg(HN, DL, "coach", 1920, OLD);

        order(HN + "," + DL, "plane")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("insufficient_data"))
                .andExpect(jsonPath("$.data.inputOrder", contains(HN, DL)))
                .andExpect(jsonPath("$.data.suggestedOrder").value(nullValue()))
                .andExpect(jsonPath("$.data.inputTotalTravelMinutes").value(nullValue()))
                .andExpect(jsonPath("$.data.suggestedTotalTravelMinutes").value(nullValue()))
                .andExpect(jsonPath("$.data.source.updatedAt").value(nullValue()));
    }

    @Test
    void task173_tc04_returnsMinutesOfEachLeg() throws Exception {
        planeTriangle();

        order(HN + "," + HCM + "," + DN, "plane")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inputLegs[*].fromDestinationId", contains(HN, HCM)))
                .andExpect(jsonPath("$.data.inputLegs[*].toDestinationId", contains(HCM, DN)))
                .andExpect(jsonPath("$.data.inputLegs[*].travelMinutes", contains(130, 85)))
                .andExpect(jsonPath("$.data.inputTotalTravelMinutes").value(130 + 85))
                .andExpect(jsonPath("$.data.suggestedLegs[*].fromDestinationId", contains(HN, DN)))
                .andExpect(jsonPath("$.data.suggestedLegs[*].toDestinationId", contains(DN, HCM)))
                .andExpect(jsonPath("$.data.suggestedLegs[*].travelMinutes", contains(80, 85)))
                .andExpect(jsonPath("$.data.suggestedTotalTravelMinutes").value(80 + 85));
    }

    @Test
    void task173_tc05_insufficientDataKeepsKnownLegs() throws Exception {
        planeTriangle();
        leg(DL, HCM, "plane", 50, OLD);
        leg(HN, DL, "coach", 1920, OLD);

        order(HN + "," + DL + "," + HCM, "plane")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("insufficient_data"))
                .andExpect(jsonPath("$.data.inputLegs[*].fromDestinationId", contains(HN, DL)))
                .andExpect(jsonPath("$.data.inputLegs[*].toDestinationId", contains(DL, HCM)))
                .andExpect(jsonPath("$.data.inputLegs[*].travelMinutes", contains(null, 50)))
                .andExpect(jsonPath("$.data", hasEntry(is("suggestedLegs"), nullValue())))
                .andExpect(jsonPath("$.data.inputTotalTravelMinutes").value(nullValue()))
                .andExpect(jsonPath("$.data.suggestedTotalTravelMinutes").value(nullValue()));
    }

    @Test
    void tc09_singleDestinationNotApplicable() throws Exception {
        order(HN, "plane")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("ROUTING_ORDER_NOT_APPLICABLE"));
    }

    @Test
    void tc10_invalidQueries() throws Exception {
        String unknown = "01900000-0000-7000-8000-0000000000ff";
        String[][] idCases = {
                {HN + "," + unknown}, {HN + "," + HN}, {HN + "," + DN + "," + DL + "," + HCM + ",01900000-0000-7000-8000-000000000003,"
                + "01900000-0000-7000-8000-000000000006"}, {HN + ",abc"}, {""}};
        for (String[] c : idCases) {
            order(c[0], "plane")
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("ROUTING_QUERY_INVALID"))
                    .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("destinationIds"));
        }
        order(null, "plane")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("destinationIds"));
        for (String mode : new String[]{null, "motorbike", "walking", "taxi_ride_hailing", "boat"}) {
            order(HN + "," + DN, mode)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("ROUTING_QUERY_INVALID"))
                    .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("intercityTransport"));
        }
    }

    @Test
    void tc11_requiresBearer() throws Exception {
        mvc.perform(get(ApiPaths.ROUTING_DESTINATION_ORDER).param("destinationIds", HN + "," + DN)
                        .param("intercityTransport", "plane"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tc12_doesNotChangeTrip() throws Exception {
        planeTriangle();
        String body = "{\"destinationIds\":[\"" + HN + "\",\"" + HCM + "\",\"" + DN + "\"],\"startDate\":\""
                + java.time.LocalDate.now().plusDays(10) + "\",\"endDate\":\""
                + java.time.LocalDate.now().plusDays(13) + "\",\"budgetVnd\":9000000}";
        String created = mvc.perform(post(ApiPaths.TRIP_TRIPS).header("Authorization", "Bearer " + TOKEN_USER_A)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType("application/json").content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String tripId = com.jayway.jsonpath.JsonPath.read(created, "$.data.id");

        order(HN + "," + HCM + "," + DN, "plane").andExpect(jsonPath("$.data.suggestedOrder", contains(HN, DN, HCM)));

        mvc.perform(get(ApiPaths.TRIP_TRIP_BY_ID, tripId).header("Authorization", "Bearer " + TOKEN_USER_A))
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.destinations[*].destinationId", contains(HN, HCM, DN)));
    }
}
