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

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-006 · FR-BE-19 (AC-BE-19.1 phần chuyến đi, 19.3, 19.4) · AC-F27.3 · R-03 — {@code DELETE /trip/trips/{tripId}}. */
@WebLayerTest
class DeleteTripIT {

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

    String createTrip(String token) throws Exception {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        String json = "{\"destinationIds\":[\"01900000-0000-7000-8000-000000000002\","
                + "\"01900000-0000-7000-8000-000000000003\"],\"startDate\":\"" + today.plusDays(10)
                + "\",\"endDate\":\"" + today.plusDays(12) + "\",\"budgetVnd\":10000000}";
        String response = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    @Test
    void delete_ownTrip_returns200AndRemovesTrip() throws Exception {
        String id = createTrip(TOKEN_USER_A);
        Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        String response = mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(id))
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> data = JsonPath.read(response, "$.data");
        assertThat(data.keySet()).containsExactlyInAnyOrder("id", "deletedAt");
        String deletedAt = (String) data.get("deletedAt");
        assertThat(deletedAt).endsWith("Z");
        assertThat(Instant.parse(deletedAt)).isAfterOrEqualTo(before);

        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(0));
        assertThat(count("SELECT count(*) FROM trip WHERE id = ?::uuid", id)).isZero();
        assertThat(count("SELECT count(*) FROM trip_destination WHERE trip_id = ?::uuid", id)).isZero();
    }

    @Test
    void delete_again_returns404() throws Exception {
        String id = createTrip(TOKEN_USER_A);
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                .andExpect(status().isOk());
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
    }

    @Test
    void delete_otherUsersTrip_returns404AndKeepsTrip() throws Exception {
        String id = createTrip(TOKEN_USER_A);
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM trip WHERE id = ?::uuid", id)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM trip_destination WHERE trip_id = ?::uuid", id)).isEqualTo(2);
        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                .andExpect(status().isOk());
    }

    @Test
    void delete_unknownOrMalformedId_returns404() throws Exception {
        for (String id : new String[]{UUID.randomUUID().toString(), "abc"}) {
            mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        }
    }

    @Test
    void delete_oneTrip_keepsOtherTripsAndCatalog() throws Exception {
        String keep = createTrip(TOKEN_USER_A);
        String gone = createTrip(TOKEN_USER_A);
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, gone), TOKEN_USER_A))
                .andExpect(status().isOk());

        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, keep), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.destinations", hasSize(2)));
        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_USER_A))
                .andExpect(jsonPath("$.data[*].id", contains(keep)));
        assertThat(count("SELECT count(*) FROM destination")).isEqualTo(6);
    }

    /** TASK-019 AC-T019-7 · ⏳ CQ-TR-05 (tạm xoá): báo cáo phương án của chuyến đi mất cùng chuyến đi. */
    @Test
    void delete_trip_removesItsOptionReports_keepsOthers() throws Exception {
        String gone = createTrip(TOKEN_USER_A);
        String keep = createTrip(TOKEN_USER_A);
        UUID account = jdbc.queryForObject("SELECT account_id FROM trip WHERE id = ?::uuid", UUID.class, gone);
        for (String trip : new String[] {gone, keep}) {
            UUID job = UUID.randomUUID();
            jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at) "
                    + "VALUES (?, ?::uuid, 'initial', 'succeeded', now())", job, trip);
            jdbc.update("INSERT INTO plan_option_report (id, account_id, trip_id, job_id, option_id, option_snapshot, "
                    + "reason, created_at) VALUES (?, ?, ?::uuid, ?, ?, '{}'::jsonb, null, now())",
                    UUID.randomUUID(), account, trip, job, UUID.randomUUID());
        }

        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, gone), TOKEN_USER_A))
                .andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM plan_option_report WHERE trip_id = ?::uuid", gone)).isZero();
        assertThat(count("SELECT count(*) FROM plan_option_report WHERE trip_id = ?::uuid", keep)).isEqualTo(1);
    }

    @Test
    void delete_noToken_returns401() throws Exception {
        mvc.perform(delete(ApiPaths.TRIP_TRIP_BY_ID, UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
    }

    @Test
    void delete_unregisteredAccount_returns403() throws Exception {
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, UUID.randomUUID().toString()), TOKEN_GOOGLE_NEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }
}
