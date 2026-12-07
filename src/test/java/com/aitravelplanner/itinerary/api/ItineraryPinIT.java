package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-027 §10, TC-1 đến TC-8. */
@WebLayerTest
class ItineraryPinIT {

    private static final String ACTIVITY_A = "$.data.days[0].activities[0]";
    private static final String ACTIVITY_B = "$.data.days[0].activities[1]";
    private static final String VERSION = "$.data.version";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    // TC-1
    @Test
    void pinsActivityAndPersistsItForGet() throws Exception {
        Saved saved = saved();
        DocumentContext before = itinerary(saved);
        assertThat(before.read(ACTIVITY_A + ".isPinned", Boolean.class)).isFalse();
        assertThat(before.read(ACTIVITY_A + ".isManuallyEdited", Boolean.class)).isFalse();

        DocumentContext response = pin(saved, 1, true);

        assertThat(response.read(VERSION, Integer.class)).isEqualTo(2);
        assertThat(response.read(ACTIVITY_A + ".isPinned", Boolean.class)).isTrue();
        assertThat(response.read(ACTIVITY_A + ".isManuallyEdited", Boolean.class)).isFalse();
        assertThat(dataWithoutCalculatedAt(itinerary(saved))).isEqualTo(dataWithoutCalculatedAt(response));
    }

    // TC-2
    @Test
    void unpinsPreviouslyPinnedActivity() throws Exception {
        Saved saved = saved();
        pin(saved, 1, true);

        DocumentContext response = pin(saved, 2, false);

        assertThat(response.read(VERSION, Integer.class)).isEqualTo(3);
        assertThat(response.read(ACTIVITY_A + ".isPinned", Boolean.class)).isFalse();
        assertThat(itinerary(saved).read(ACTIVITY_A + ".isPinned", Boolean.class)).isFalse();
    }

    // TC-3
    @Test
    void incrementsVersionAndRefreshesUpdatedAtWhenFlagIsAlreadySet() throws Exception {
        Saved saved = saved();
        pin(saved, 1, true);
        Instant beforeRequest = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        DocumentContext response = pin(saved, 2, true);

        assertThat(response.read(VERSION, Integer.class)).isEqualTo(3);
        assertThat(response.read(ACTIVITY_A + ".isPinned", Boolean.class)).isTrue();
        assertThat(Instant.parse(response.read("$.data.updatedAt", String.class)))
                .isBetween(beforeRequest, Instant.now());
    }

    // TC-4
    @Test
    void staleAndRetriedVersionsConflictWithoutOverwriting() throws Exception {
        Saved saved = saved();

        expectError(request(saved.tripId(), saved.a().id(), TOKEN_USER_A, body(0, true)),
                409, "ITINERARY_VERSION_CONFLICT").andExpect(jsonPath("$.error.details.currentVersion").value(1));
        DocumentContext afterStale = itinerary(saved);
        assertThat(afterStale.read(VERSION, Integer.class)).isEqualTo(1);
        assertThat(afterStale.read(ACTIVITY_A + ".isPinned", Boolean.class)).isFalse();

        pin(saved, 1, true);
        expectError(request(saved.tripId(), saved.a().id(), TOKEN_USER_A, body(1, false)),
                409, "ITINERARY_VERSION_CONFLICT").andExpect(jsonPath("$.error.details.currentVersion").value(2));
        DocumentContext afterRetry = itinerary(saved);
        assertThat(afterRetry.read(VERSION, Integer.class)).isEqualTo(2);
        assertThat(afterRetry.read(ACTIVITY_A + ".isPinned", Boolean.class)).isTrue();
    }

    // TC-5 và FR-T027-1: giá trị JSON sai kiểu không được tự ép kiểu.
    @ParameterizedTest
    @ValueSource(strings = {
            "{\"version\":1}",
            "{\"isPinned\":true}",
            "{\"version\":null,\"isPinned\":true}",
            "{\"version\":1,\"isPinned\":null}",
            "{\"version\":\"1\",\"isPinned\":true}",
            "{\"version\":1.0,\"isPinned\":true}",
            "{\"version\":2147483648,\"isPinned\":true}",
            "{\"version\":1,\"isPinned\":\"true\"}",
            "{\"version\":1,\"isPinned\":1}"
    })
    void rejectsMissingOrInvalidFields(String body) throws Exception {
        Saved saved = saved();

        expectError(request(saved.tripId(), saved.a().id(), TOKEN_USER_A, body),
                422, "COMMON_VALIDATION_FAILED");
        DocumentContext after = itinerary(saved);
        assertThat(after.read(VERSION, Integer.class)).isEqualTo(1);
        assertThat(after.read(ACTIVITY_A + ".isPinned", Boolean.class)).isFalse();
    }

    // TC-6: mã hoạt động phải được kiểm trước version.
    @Test
    void rejectsUnknownForeignAndMalformedActivityIdsBeforeVersionCheck() throws Exception {
        Saved saved = saved();
        Saved other = saved();

        for (Object activityId : List.of(UUID.randomUUID(), other.a().id(), "not-a-uuid")) {
            expectError(request(saved.tripId(), activityId, TOKEN_USER_A, body(0, true)),
                    404, "ITINERARY_ACTIVITY_NOT_FOUND");
        }
        assertThat(itinerary(saved).read(VERSION, Integer.class)).isEqualTo(1);
        assertThat(itinerary(other).read(ACTIVITY_A + ".isPinned", Boolean.class)).isFalse();
    }

    // TC-7
    @Test
    void checksTripOwnershipAndItineraryBeforeLookingUpActivity() throws Exception {
        Saved saved = saved();
        String withoutItinerary = createTrip(mvc, TOKEN_USER_A);

        expectError(request(withoutItinerary, "not-a-uuid", TOKEN_USER_A, body(0, true)),
                404, "ITINERARY_NOT_FOUND");
        expectError(request(saved.tripId(), "not-a-uuid", TOKEN_USER_B, body(0, true)),
                404, "TRIP_NOT_FOUND");
        expectError(request(UUID.randomUUID().toString(), saved.a().id(), TOKEN_USER_A, body(1, true)),
                404, "TRIP_NOT_FOUND");
    }

    // TC-8
    @Test
    void preservesActivityDetailsManualEditFlagAndOtherActivity() throws Exception {
        Saved saved = saved();
        jdbc.update("UPDATE itinerary_activity SET is_manually_edited = true WHERE id = ?", saved.a().id());
        DocumentContext before = itinerary(saved);

        DocumentContext response = pin(saved, 1, true);

        Map<?, ?> aBefore = before.read(ACTIVITY_A, Map.class);
        Map<?, ?> aAfter = response.read(ACTIVITY_A, Map.class);
        for (String field : List.of("id", "date", "startTime", "endTime", "place")) {
            assertThat(aAfter.get(field)).as(field).isEqualTo(aBefore.get(field));
        }
        assertThat(aAfter.get("isManuallyEdited")).isEqualTo(true);
        assertThat(response.read(ACTIVITY_B, Map.class)).isEqualTo(before.read(ACTIVITY_B, Map.class));
        assertThat(dataWithoutCalculatedAt(itinerary(saved))).isEqualTo(dataWithoutCalculatedAt(response));
    }

    private Saved saved() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act a = Act.of(1, P01, "09:00", "10:00");
        Act b = Act.of(1, P02, "13:00", "14:00");
        UUID option = insertOption(jdbc, job, 1, "valid", List.of(a, b));
        mvc.perform(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, option))
                .andExpect(status().isCreated());
        return new Saved(tripId, a);
    }

    /** Chi phí tính lại ở mỗi lần đọc nên {@code costEstimate.calculatedAt} khác nhau giữa PATCH và GET; so phần còn lại. */
    private static Map<?, ?> dataWithoutCalculatedAt(DocumentContext document) {
        return JsonPath.parse(document.jsonString())
                .delete("$.data.costEstimate.calculatedAt")
                .read("$.data", Map.class);
    }

    private DocumentContext itinerary(Saved saved) throws Exception {
        return JsonPath.parse(mvc.perform(getItinerary(saved.tripId(), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private DocumentContext pin(Saved saved, int version, boolean pinned) throws Exception {
        return JsonPath.parse(mvc.perform(request(saved.tripId(), saved.a().id(), TOKEN_USER_A, body(version, pinned)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn().getResponse().getContentAsString());
    }

    private ResultActions expectError(
            MockHttpServletRequestBuilder request, int httpStatus, String code) throws Exception {
        return mvc.perform(request)
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.error.code").value(code));
    }

    private static MockHttpServletRequestBuilder request(String tripId, Object activityId, String token, String body) {
        return authed(patch(ApiPaths.ITINERARY_TRIP_ACTIVITY, tripId, activityId), token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private static String body(int version, boolean pinned) {
        return "{\"version\":%d,\"isPinned\":%s}".formatted(version, pinned);
    }

    private record Saved(String tripId, Act a) {
    }
}
