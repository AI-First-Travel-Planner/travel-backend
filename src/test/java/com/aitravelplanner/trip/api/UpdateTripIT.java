package com.aitravelplanner.trip.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.trip.domain.ItineraryMismatch;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.persistence.TripEntity;
import com.aitravelplanner.trip.persistence.TripRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.trip.api.CreateTripIT.DA_LAT;
import static com.aitravelplanner.trip.api.CreateTripIT.DA_NANG;
import static com.aitravelplanner.trip.api.CreateTripIT.HOI_AN;
import static com.aitravelplanner.trip.api.CreateTripIT.day;
import static com.aitravelplanner.trip.api.CreateTripIT.postTrip;
import static com.aitravelplanner.trip.api.CreateTripIT.twoDestinations3Days;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-007 · FR-BE-18 (AC-BE-18.1, 18.2, 18.3 phần tính lý do, 18.7 vế CQ-TR-03) · AC-F27.2, F33.2 · NFR-GD1-06 · R-03
 * — {@code PATCH /trip/trips/{tripId}} ({@code trip-api.md} §2.5).
 */
@WebLayerTest
class UpdateTripIT {

    static final MediaType MERGE_PATCH = MediaType.parseMediaType("application/merge-patch+json");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TripRepository repository;

    @Autowired
    TransactionTemplate tx;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    /** Chuyến Đà Nẵng → Hội An, {@code day(20)} → {@code day(22)}, 10.000.000 đ, mọi tuỳ chọn trống. */
    String createTrip() throws Exception {
        String json = mvc.perform(postTrip(TOKEN_USER_A, twoDestinations3Days()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.data.id");
    }

    String createTripWithOptional() throws Exception {
        String json = mvc.perform(postTrip(TOKEN_USER_A, CreateTripIT.body(
                        "[\"" + DA_NANG + "\",\"" + HOI_AN + "\"]", day(20), day(22), "10000000",
                        "\"departureTime\":\"07:30\",\"returnTime\":\"18:00\",\"travelerCount\":2,"
                                + "\"interests\":[\"food\"],\"preferredTransport\":\"plane\"")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.data.id");
    }

    static MockHttpServletRequestBuilder patchTrip(String token, String tripId, String json) {
        return patch(ApiPaths.TRIP_TRIP_BY_ID, tripId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MERGE_PATCH)
                .content(json);
    }

    ResultActions send(String tripId, String json) throws Exception {
        return mvc.perform(patchTrip(TOKEN_USER_A, tripId, json));
    }

    int dbVersion(String tripId) {
        Integer v = jdbc.queryForObject("SELECT version FROM trip WHERE id = ?::uuid", Integer.class, tripId);
        return v == null ? 0 : v;
    }

    List<String> dbDestinations(String tripId) {
        return jdbc.queryForList("SELECT destination_id::text FROM trip_destination WHERE trip_id = ?::uuid "
                + "ORDER BY position", String.class, tripId);
    }

    void assertFieldError(ResultActions r, String field, String code) throws Exception {
        r.andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("TRIP_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[?(@.field == '" + field + "')].code")
                        .value(contains(code)));
    }

    @Test
    void travelerCount_updatesAndBumpsVersion_keepsEverythingElse() throws Exception {
        String id = createTrip();
        String created = mvc.perform(get(ApiPaths.TRIP_TRIP_BY_ID, id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andReturn().getResponse().getContentAsString();

        String json = send(id, "{\"version\":1,\"travelerCount\":3}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.travelerCount").value(3))
                .andExpect(jsonPath("$.data.startDate").value(day(20)))
                .andExpect(jsonPath("$.data.endDate").value(day(22)))
                .andExpect(jsonPath("$.data.calendarDays").value(3))
                .andExpect(jsonPath("$.data.budgetVnd").value(10000000))
                .andExpect(jsonPath("$.data.destinations[*].destinationId").value(contains(DA_NANG, HOI_AN)))
                .andExpect(jsonPath("$.data.timezone").value("Asia/Ho_Chi_Minh"))
                .andExpect(jsonPath("$.data.hasItinerary").value(false))
                .andExpect(jsonPath("$.data.planning").value(nullValue()))
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> data = JsonPath.read(json, "$.data");
        assertThat(data.keySet()).containsExactlyInAnyOrder("id", "version", "destinations", "startDate", "endDate",
                "calendarDays", "timezone", "budgetVnd", "departureTime", "returnTime", "travelerCount", "interests",
                "preferredTransport", "intercityTransport", "hasItinerary", "itineraryMismatch", "itineraryMismatchReasons", "planning",
                "myRole", "memberCount", "spendingBudgetVnd", "createdAt", "updatedAt");
        String createdAt = JsonPath.read(created, "$.data.createdAt");
        assertThat((String) JsonPath.read(json, "$.data.createdAt")).isEqualTo(createdAt);
        assertThat(Instant.parse(JsonPath.read(json, "$.data.updatedAt")))
                .isAfter(Instant.parse(JsonPath.read(created, "$.data.updatedAt")));
        assertThat(dbVersion(id)).isEqualTo(2);

        mvc.perform(get(ApiPaths.TRIP_TRIP_BY_ID, id).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.travelerCount").value(3));
    }

    @Test
    void nullClearsOptional_absentKeeps() throws Exception {
        String id = createTripWithOptional();

        send(id, "{\"version\":1,\"returnTime\":null,\"interests\":null}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.returnTime").value(nullValue()))
                .andExpect(jsonPath("$.data.interests").value(nullValue()))
                .andExpect(jsonPath("$.data.departureTime").value("07:30"))
                .andExpect(jsonPath("$.data.travelerCount").value(2))
                .andExpect(jsonPath("$.data.preferredTransport").value("plane"));

        send(id, "{\"version\":2,\"departureTime\":\"08:15\",\"interests\":[\"nature\",\"food\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(3))
                .andExpect(jsonPath("$.data.departureTime").value("08:15"))
                .andExpect(jsonPath("$.data.interests").value(contains("nature", "food")))
                .andExpect(jsonPath("$.data.returnTime").value(nullValue()));
    }

    @Test
    void destinationIds_replaceWholeArrayInNewOrder() throws Exception {
        String id = createTrip();

        send(id, "{\"version\":1,\"destinationIds\":[\"" + HOI_AN + "\",\"" + DA_NANG + "\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.destinations[*].destinationId").value(contains(HOI_AN, DA_NANG)))
                .andExpect(jsonPath("$.data.destinations[*].order").value(contains(1, 2)))
                .andExpect(jsonPath("$.data.destinations[*].name").value(contains("Hội An", "Đà Nẵng")));
        assertThat(dbDestinations(id)).containsExactly(HOI_AN, DA_NANG);

        send(id, "{\"version\":2,\"destinationIds\":[\"" + DA_LAT + "\",\"" + HOI_AN + "\",\"" + DA_NANG + "\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.destinations", hasSize(3)));
        assertThat(dbDestinations(id)).containsExactly(DA_LAT, HOI_AN, DA_NANG);
    }

    @Test
    void invalidAfterMerge_returns422AndWritesNothing() throws Exception {
        String id = createTrip();

        assertFieldError(send(id, "{\"version\":1,\"endDate\":\"" + day(40) + "\"}"), "endDate", "TRIP_TOO_MANY_DAYS");
        assertFieldError(send(id, "{\"version\":1,\"endDate\":\"" + day(21) + "\",\"destinationIds\":[\""
                + DA_NANG + "\",\"" + HOI_AN + "\",\"" + DA_LAT + "\"]}"), "destinationIds",
                "TRIP_DESTINATIONS_EXCEED_DAYS");
        assertFieldError(send(id, "{\"version\":1,\"budgetVnd\":0}"), "budgetVnd", "TRIP_BUDGET_NOT_POSITIVE");
        assertFieldError(send(id, "{\"version\":1,\"startDate\":null}"), "startDate", "TRIP_FIELD_REQUIRED");
        assertFieldError(send(id, "{\"version\":1,\"interests\":[]}"), "interests", "TRIP_INTERESTS_EMPTY");

        assertThat(dbVersion(id)).isEqualTo(1);
        assertThat(dbDestinations(id)).containsExactly(DA_NANG, HOI_AN);
    }

    @Test
    void startDateInPast_checkedOnlyWhenRequestHasStartDate() throws Exception {
        String id = createTrip();
        String yesterday = day(-1);
        jdbc.update("UPDATE trip SET start_date = ?::date, end_date = ?::date WHERE id = ?::uuid", yesterday, day(1),
                id);

        send(id, "{\"version\":1,\"budgetVnd\":12000000,\"travelerCount\":4}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.startDate").value(yesterday))
                .andExpect(jsonPath("$.data.budgetVnd").value(12000000));

        assertFieldError(send(id, "{\"version\":2,\"startDate\":\"" + yesterday + "\"}"), "startDate",
                "TRIP_START_DATE_IN_PAST");
        assertThat(dbVersion(id)).isEqualTo(2);
    }

    @Test
    void staleVersion_returns409WithCurrentVersion_andWritesNothing() throws Exception {
        String id = createTrip();
        String body = "{\"version\":1,\"travelerCount\":3}";
        send(id, body).andExpect(status().isOk());

        send(id, body)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("TRIP_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.error.details.currentVersion").value(2));

        send(id, "{\"version\":7,\"budgetVnd\":1}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.details.currentVersion").value(2));
        assertThat(dbVersion(id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT budget_vnd FROM trip WHERE id = ?::uuid", Long.class, id))
                .isEqualTo(10_000_000L);
    }

    @Test
    void staleVersionAndInvalidData_returns409First() throws Exception {
        String id = createTrip();
        send(id, "{\"version\":5,\"budgetVnd\":0}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("TRIP_VERSION_CONFLICT"));
    }

    @Test
    void missingVersion_returns422CommonValidation() throws Exception {
        String id = createTrip();
        for (String body : List.of("{\"travelerCount\":3}", "{\"version\":null,\"travelerCount\":3}")) {
            send(id, body)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("version"));
        }
        assertThat(dbVersion(id)).isEqualTo(1);
    }

    @Test
    void wrongJsonTypeOrBodyOrContentType_returns400() throws Exception {
        String id = createTrip();
        for (String body : List.of("{\"version\":\"1\"}", "{\"version\":1,\"budgetVnd\":10.5}", "[]",
                "{\"version\":1,\"startDate\":20261201}", "{\"version\":1")) {
            send(id, body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
        }
        mvc.perform(patch(ApiPaths.TRIP_TRIP_BY_ID, id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1,\"travelerCount\":3}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
        assertThat(dbVersion(id)).isEqualTo(1);
    }

    @Test
    void otherUsersTripOrUnknownId_returns404() throws Exception {
        String id = createTrip();

        mvc.perform(patchTrip(TOKEN_USER_B, id, "{\"version\":1,\"travelerCount\":3}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        assertThat(dbVersion(id)).isEqualTo(1);

        for (String unknown : List.of(UUID.randomUUID().toString(), "abc")) {
            send(unknown, "{\"version\":1,\"travelerCount\":3}")
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        }
    }

    @Test
    void datesAndDestinationsChange_withoutItinerary_keepsMismatchFalse() throws Exception {
        String id = createTrip();

        send(id, "{\"version\":1,\"startDate\":\"" + day(21) + "\",\"endDate\":\"" + day(23)
                + "\",\"destinationIds\":[\"" + DA_LAT + "\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itineraryMismatch").value(false))
                .andExpect(jsonPath("$.data.itineraryMismatchReasons", hasSize(0)));
        assertThat(jdbc.queryForObject("SELECT itinerary_mismatch FROM trip WHERE id = ?::uuid", Boolean.class, id))
                .isFalse();
    }

    @Test
    void updatedTrip_movesToTopOfList() throws Exception {
        String first = createTrip();
        String second = createTrip();

        send(first, "{\"version\":1,\"travelerCount\":2}").andExpect(status().isOk());

        mvc.perform(get(ApiPaths.TRIP_TRIPS).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(first, second)));
    }

    @Test
    void noTokenOrUnregistered_rejected() throws Exception {
        String id = createTrip();
        mvc.perform(patch(ApiPaths.TRIP_TRIP_BY_ID, id).contentType(MERGE_PATCH).content("{\"version\":1}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
        mvc.perform(patchTrip(TOKEN_GOOGLE_NEW, id, "{\"version\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }

    @Test
    void newTrip_startsAtVersion1() throws Exception {
        String id = createTrip();
        assertThat(dbVersion(id)).isEqualTo(1);
    }

    /** Khoá lạc quan ở tầng lưu: bản ghi bị sửa ở giao dịch khác sau khi nạp ⇒ flush thất bại, không ghi đè. */
    @Test
    void concurrentWriteOnSameVersion_isRejectedByOptimisticLock() throws Exception {
        String id = createTrip();
        UUID uuid = UUID.fromString(id);

        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            TripEntity entity = repository.findById(uuid).orElseThrow();
            CompletableFuture.runAsync(() -> jdbc.update(
                    "UPDATE trip SET version = version + 1, budget_vnd = 20000000 WHERE id = ?::uuid", id)).join();
            Trip.Draft draft = new Trip.Draft(List.of(UUID.fromString(DA_NANG)), LocalDate.parse(day(20)),
                    LocalDate.parse(day(22)), 5_000_000L, null, null, null, null, null);
            entity.apply(draft, new ItineraryMismatch.State(false, List.of()),
                    Instant.now().truncatedTo(ChronoUnit.MILLIS));
            repository.flush();
        })).isInstanceOf(ObjectOptimisticLockingFailureException.class);

        assertThat(dbVersion(id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT budget_vnd FROM trip WHERE id = ?::uuid", Long.class, id))
                .isEqualTo(20_000_000L);
        assertThat(dbDestinations(id)).containsExactly(DA_NANG, HOI_AN);
    }

    /** TASK-219 TC-04 — ngân sách chi tiêu đặt riêng, xoá được, không đụng ngân sách tạo lịch. */
    @Test
    void spendingBudget_setClearAndReject() throws Exception {
        String id = createTrip();

        send(id, "{\"version\":1,\"spendingBudgetVnd\":5000000}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spendingBudgetVnd").value(5000000))
                .andExpect(jsonPath("$.data.budgetVnd").value(10000000));
        send(id, "{\"version\":2,\"travelerCount\":3}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spendingBudgetVnd").value(5000000));
        send(id, "{\"version\":3,\"spendingBudgetVnd\":0}").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("spendingBudgetVnd"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("TRIP_BUDGET_NOT_POSITIVE"));
        send(id, "{\"version\":3,\"spendingBudgetVnd\":null}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spendingBudgetVnd").value(nullValue()));
    }
}
