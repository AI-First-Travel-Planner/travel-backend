package com.aitravelplanner.trip.api;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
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
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-005 · FR-BE-15 (AC-BE-15.1 → 15.7) · FR-BE-16 (AC-BE-16.1 → 16.4) · R-03, R-04. */
@WebLayerTest
class CreateTripIT {

    static final String DA_NANG = "01900000-0000-7000-8000-000000000002";
    static final String HOI_AN = "01900000-0000-7000-8000-000000000003";
    static final String DA_LAT = "01900000-0000-7000-8000-000000000004";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    /** Tính "hôm nay" mỗi lần gọi (không cache lúc nạp class) để chạy qua nửa đêm giờ Việt Nam không đỏ ngẫu nhiên. */
    static String day(int plus) {
        return LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(plus).toString();
    }

    static String body(String destinations, String start, String end, String budget, String optional) {
        return "{\"destinationIds\":" + destinations
                + ",\"startDate\":" + (start == null ? "null" : "\"" + start + "\"")
                + ",\"endDate\":" + (end == null ? "null" : "\"" + end + "\"")
                + ",\"budgetVnd\":" + budget
                + (optional == null ? "" : "," + optional) + "}";
    }

    static String twoDestinations3Days() {
        return body("[\"" + DA_NANG + "\",\"" + HOI_AN + "\"]", day(20), day(22), "10000000", null);
    }

    static MockHttpServletRequestBuilder postTrip(String token, String key, String json) {
        MockHttpServletRequestBuilder b = post(ApiPaths.TRIP_TRIPS)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json);
        return key == null ? b : b.header(IdempotencyInterceptor.HEADER, key);
    }

    static MockHttpServletRequestBuilder postTrip(String token, String json) {
        return postTrip(token, UUID.randomUUID().toString(), json);
    }

    int countTrips() {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM trip", Integer.class);
        return n == null ? 0 : n;
    }

    @Test
    void validTrip_returns201WithFullTrip() throws Exception {
        mvc.perform(postTrip(TOKEN_USER_A, twoDestinations3Days()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").isNotEmpty())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.destinations", hasSize(2)))
                .andExpect(jsonPath("$.data.destinations[0].destinationId").value(DA_NANG))
                .andExpect(jsonPath("$.data.destinations[0].name").value("Đà Nẵng"))
                .andExpect(jsonPath("$.data.destinations[0].order").value(1))
                .andExpect(jsonPath("$.data.destinations[1].destinationId").value(HOI_AN))
                .andExpect(jsonPath("$.data.destinations[1].name").value("Hội An"))
                .andExpect(jsonPath("$.data.destinations[1].order").value(2))
                .andExpect(jsonPath("$.data.startDate").value(day(20)))
                .andExpect(jsonPath("$.data.endDate").value(day(22)))
                .andExpect(jsonPath("$.data.calendarDays").value(3))
                .andExpect(jsonPath("$.data.timezone").value("Asia/Ho_Chi_Minh"))
                .andExpect(jsonPath("$.data.budgetVnd").value(10000000))
                .andExpect(jsonPath("$.data.departureTime").isEmpty())
                .andExpect(jsonPath("$.data.returnTime").isEmpty())
                .andExpect(jsonPath("$.data.travelerCount").isEmpty())
                .andExpect(jsonPath("$.data.interests").isEmpty())
                .andExpect(jsonPath("$.data.preferredTransport").isEmpty())
                .andExpect(jsonPath("$.data.hasItinerary").value(false))
                .andExpect(jsonPath("$.data.itineraryMismatch").value(false))
                .andExpect(jsonPath("$.data.itineraryMismatchReasons", hasSize(0)))
                .andExpect(jsonPath("$.data.planning").isEmpty())
                .andExpect(jsonPath("$.data.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.destinationIds").doesNotExist())
                // 22 field của Trip (trip-api.md v0.6 §3.4, thêm myRole, memberCount), field null vẫn có mặt.
                .andExpect(jsonPath("$.data", aMapWithSize(22)));
        assertThat(countTrips()).isEqualTo(1);
    }

    @Test
    void startYesterdayAndEndMissing_returns422WithBothErrors_andCreatesNothing() throws Exception {
        mvc.perform(postTrip(TOKEN_USER_A, body("[\"" + DA_NANG + "\"]", day(-1), null, "1000000", null)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("TRIP_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors", hasSize(2)))
                .andExpect(jsonPath("$.error.details.fieldErrors[*].code",
                        containsInAnyOrder("TRIP_START_DATE_IN_PAST", "TRIP_FIELD_REQUIRED")))
                .andExpect(jsonPath("$.error.details.fieldErrors[?(@.code=='TRIP_FIELD_REQUIRED')].field")
                        .value("endDate"));
        assertThat(countTrips()).isZero();
    }

    @Test
    void threeDestinationsTwoDays_exceedsDays() throws Exception {
        String json = body("[\"" + DA_NANG + "\",\"" + HOI_AN + "\",\"" + DA_LAT + "\"]", day(5), day(6),
                "1000000", null);
        mvc.perform(postTrip(TOKEN_USER_A, json))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("destinationIds"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("TRIP_DESTINATIONS_EXCEED_DAYS"));
    }

    @Test
    void fifteenDays_isTooMany() throws Exception {
        mvc.perform(postTrip(TOKEN_USER_A, body("[\"" + DA_NANG + "\"]", day(1), day(15), "1000000", null)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("endDate"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("TRIP_TOO_MANY_DAYS"));
    }

    @Test
    void destinationOutsideCatalog_isNotSupported() throws Exception {
        String unknown = "01900000-0000-7000-8000-000000000099";
        mvc.perform(postTrip(TOKEN_USER_A, body("[\"" + DA_NANG + "\",\"" + unknown + "\"]", day(1), day(3),
                        "1000000", null)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("destinationIds[1]"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("TRIP_DESTINATION_NOT_SUPPORTED"));
    }

    @Test
    void optionalValues_areReturnedAndKeptOnGet() throws Exception {
        String json = body("[\"" + DA_NANG + "\"]", day(0), day(1), "5000000",
                "\"departureTime\":\"07:30\",\"returnTime\":\"18:00\",\"travelerCount\":3,"
                        + "\"interests\":[\"food\",\"culture_history\"],\"preferredTransport\":\"motorbike\"");
        String response = mvc.perform(postTrip(TOKEN_USER_A, json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.departureTime").value("07:30"))
                .andExpect(jsonPath("$.data.returnTime").value("18:00"))
                .andExpect(jsonPath("$.data.travelerCount").value(3))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(response, "$.data.id");

        mvc.perform(get(ApiPaths.TRIP_TRIP_BY_ID, id).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.startDate").value(day(0)))
                .andExpect(jsonPath("$.data.calendarDays").value(2))
                .andExpect(jsonPath("$.data.departureTime").value("07:30"))
                .andExpect(jsonPath("$.data.returnTime").value("18:00"))
                .andExpect(jsonPath("$.data.travelerCount").value(3))
                .andExpect(jsonPath("$.data.interests[0]").value("food"))
                .andExpect(jsonPath("$.data.interests[1]").value("culture_history"))
                .andExpect(jsonPath("$.data.preferredTransport").value("motorbike"));
    }

    @Test
    void allOptionalNull_withEmptyProfile_stillCreates() throws Exception {
        Integer profiles = jdbc.queryForObject("SELECT count(*) FROM travel_profile WHERE account_id = ?",
                Integer.class, MockAccountSeeder.USER_A_ID);
        assertThat(profiles).isZero();
        String json = body("[\"" + DA_NANG + "\"]", day(1), day(1), "1",
                "\"departureTime\":null,\"returnTime\":null,\"travelerCount\":null,\"interests\":null,"
                        + "\"preferredTransport\":null");
        mvc.perform(postTrip(TOKEN_USER_A, json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.calendarDays").value(1))
                .andExpect(jsonPath("$.data.interests").isEmpty());
    }

    @Test
    void sameIdempotencyKey_returnsSameTrip_andCreatesOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        String first = mvc.perform(postTrip(TOKEN_USER_A, key, twoDestinations3Days()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String second = mvc.perform(postTrip(TOKEN_USER_A, key, twoDestinations3Days()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(second, "$.data.id")).isEqualTo(JsonPath.read(first, "$.data.id"));
        assertThat(countTrips()).isEqualTo(1);
    }

    @Test
    void missingIdempotencyKey_returns400_andCreatesNothing() throws Exception {
        mvc.perform(postTrip(TOKEN_USER_A, null, twoDestinations3Days()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_IDEMPOTENCY_KEY_REQUIRED"));
        assertThat(countTrips()).isZero();
    }

    @Test
    void wrongJsonTypes_return400() throws Exception {
        mvc.perform(postTrip(TOKEN_USER_A, body("[\"" + DA_NANG + "\"]", day(1), day(2), "\"abc\"", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
        mvc.perform(postTrip(TOKEN_USER_A, body("\"" + DA_NANG + "\"", day(1), day(2), "1000", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
        mvc.perform(postTrip(TOKEN_USER_A, body("[\"" + DA_NANG + "\"]", day(1), day(2), "10.5", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
        // Số JSON ở trường chuỗi là sai kiểu ⇒ 400, không ép thành chuỗi (TASK-005 §6).
        mvc.perform(postTrip(TOKEN_USER_A, "{\"destinationIds\":[\"" + DA_NANG + "\"],\"startDate\":20261201,"
                        + "\"endDate\":\"" + day(2) + "\",\"budgetVnd\":1000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
        mvc.perform(postTrip(TOKEN_USER_A, body("[\"" + DA_NANG + "\"]", day(1), day(2), "1000",
                        "\"interests\":[1]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
        mvc.perform(postTrip(TOKEN_USER_A, body("[123]", day(1), day(2), "1000", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
        assertThat(countTrips()).isZero();
    }

    @Test
    void noToken_returns401() throws Exception {
        mvc.perform(post(ApiPaths.TRIP_TRIPS).contentType(MediaType.APPLICATION_JSON)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .content(twoDestinations3Days()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
    }

    @Test
    void unregisteredAccount_returns403() throws Exception {
        mvc.perform(postTrip(TOKEN_GOOGLE_NEW, twoDestinations3Days()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }

    @Test
    void deletingAccount_cascadesToTrips() throws Exception {
        // Tạo một tài khoản tạm qua mock google-new để không xoá tài khoản seed.
        mvc.perform(post(ApiPaths.ACCOUNT_ME)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_GOOGLE_NEW)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}"))
                .andExpect(status().isCreated());
        mvc.perform(postTrip(TOKEN_GOOGLE_NEW, twoDestinations3Days())).andExpect(status().isCreated());
        assertThat(countTrips()).isEqualTo(1);

        jdbc.update("DELETE FROM account WHERE firebase_uid = ?", TestData.GOOGLE_NEW_SUB);

        assertThat(countTrips()).isZero();
        Integer stops = jdbc.queryForObject("SELECT count(*) FROM trip_destination", Integer.class);
        assertThat(stops).isZero();
    }
}
