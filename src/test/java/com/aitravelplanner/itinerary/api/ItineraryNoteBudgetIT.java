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
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activitiesBody;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activity;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.putActivities;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

/** TASK-189 §10, TC-01 đến TC-07. */
@WebLayerTest
@ExtendWith(OutputCaptureExtension.class)
class ItineraryNoteBudgetIT {

    private static final String A = "$.data.days[0].activities[0]";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    private record Saved(String tripId, Act a, Act b) {
    }

    // TC-01
    @Test
    void patch_savesAndKeepsTheOtherValue() throws Exception {
        Saved s = saved();

        DocumentContext both = ok(patchA(s, "{\"version\":1,\"note\":\" Mang áo khoác \",\"budgetVnd\":450000}"));
        DocumentContext noteOnly = ok(patchA(s, "{\"version\":2,\"note\":\"Vé đã mua\"}"));

        assertThat(both.read("$.data.version", Integer.class)).isEqualTo(2);
        assertExtras(both, "Mang áo khoác", 450000);
        assertThat(noteOnly.read("$.data.version", Integer.class)).isEqualTo(3);
        DocumentContext read = ok(getItinerary(s.tripId(), TOKEN_USER_A));
        assertExtras(read, "Vé đã mua", 450000);
        assertThat(read.read(A + ".isManuallyEdited", Boolean.class)).isFalse();
        assertThat(read.read(A + ".isPinned", Boolean.class)).isFalse();
        assertThat(read.<Object>read("$.data.days[0].activities[1].note")).isNull();
    }

    // TC-02
    @Test
    void patch_nullOrBlank_clearsOnlyThatValue() throws Exception {
        Saved s = saved();
        ok(patchA(s, "{\"version\":1,\"note\":\"a\",\"budgetVnd\":5}"));

        assertExtras(ok(patchA(s, "{\"version\":2,\"note\":null}")), null, 5);
        ok(patchA(s, "{\"version\":3,\"note\":\"b\"}"));
        assertExtras(ok(patchA(s, "{\"version\":4,\"note\":\"   \"}")), null, 5);
        ok(patchA(s, "{\"version\":5,\"note\":\"c\"}"));
        assertExtras(ok(patchA(s, "{\"version\":6,\"budgetVnd\":null}")), "c", null);
    }

    // TC-03
    @Test
    void patch_limits_nothingSavedWhenAnyValueIsInvalid() throws Exception {
        Saved s = saved();
        String longest = "ế".repeat(499) + "🎒";

        MockHttpServletResponse r = send(patchA(s, "{\"version\":1,\"isPinned\":true,\"note\":\"" + longest
                + "x\",\"budgetVnd\":0}"));

        assertThat(r.getStatus()).isEqualTo(422);
        assertThat((String) JsonPath.read(body(r), "$.error.code")).isEqualTo("ITINERARY_VALIDATION_FAILED");
        assertThat((List<String>) JsonPath.read(body(r), "$.error.details.fieldErrors[*].code"))
                .containsExactly("ITINERARY_NOTE_TOO_LONG", "ITINERARY_BUDGET_OUT_OF_RANGE");
        for (String budget : List.of("-1", "10000000001", "99999999999999999999")) {
            assertThat(send(patchA(s, "{\"version\":1,\"budgetVnd\":" + budget + "}")).getStatus()).isEqualTo(422);
        }
        DocumentContext after = ok(getItinerary(s.tripId(), TOKEN_USER_A));
        assertThat(after.read("$.data.version", Integer.class)).isEqualTo(1);
        assertThat(after.read(A + ".isPinned", Boolean.class)).isFalse();

        assertExtras(ok(patchA(s, "{\"version\":1,\"note\":\"" + longest + "\",\"budgetVnd\":10000000000}")), longest,
                10_000_000_000L);
        assertExtras(ok(patchA(s, "{\"version\":2,\"budgetVnd\":1}")), longest, 1);
    }

    // TC-04
    @ParameterizedTest
    @ValueSource(strings = {"{\"version\":1}", "{\"note\":\"a\"}", "{\"version\":1,\"note\":5}",
            "{\"version\":1,\"budgetVnd\":\"1\"}", "{\"version\":1,\"budgetVnd\":1.5}",
            "{\"version\":1,\"budgetVnd\":1.0}", "{\"version\":1,\"note\":\"a\",\"isPinned\":null}"})
    void patch_malformedBody(String json) throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = send(patchA(s, json));

        assertThat(r.getStatus()).isEqualTo(422);
        assertThat((String) JsonPath.read(body(r), "$.error.code")).isEqualTo("COMMON_VALIDATION_FAILED");
        assertThat(ok(getItinerary(s.tripId(), TOKEN_USER_A)).read("$.data.version", Integer.class)).isEqualTo(1);
    }

    // TC-05
    @Test
    void patch_twoAtOnce_oneWins() throws Exception {
        Saved s = saved();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = pool.invokeAll(List.of(
                    () -> send(patchA(s, "{\"version\":1,\"note\":\"một\"}")).getStatus(),
                    () -> send(patchA(s, "{\"version\":1,\"note\":\"hai\"}")).getStatus()));

            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(200, 409);
        }
        assertThat(send(patchA(s, "{\"version\":1,\"note\":\"cũ\"}")).getStatus()).isEqualTo(409);
    }

    // TC-06
    @Test
    void put_existingActivity_keepsSavedValues() throws Exception {
        Saved s = saved();
        ok(patchA(s, "{\"version\":1,\"note\":\"giữ\",\"budgetVnd\":7}"));

        DocumentContext moved = ok(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(2,
                List.of(activity(s.b().id(), P02, "13:00", "14:00")),
                List.of(activity(s.a().id(), P04, "15:00", "16:00")))));
        assertThat(moved.read("$.data.days[1].activities[0].note", String.class)).isEqualTo("giữ");
        assertThat(moved.read("$.data.days[1].activities[0].budgetVnd", Long.class)).isEqualTo(7);

        DocumentContext ignored = ok(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(3,
                List.of(with(activity(s.a().id(), P01, "09:00", "10:00"), "\"note\":5,\"budgetVnd\":-3"),
                        activity(s.b().id(), P02, "13:00", "14:00")), List.of())));
        assertExtras(ignored, "giữ", 7);
    }

    // TC-07
    @Test
    void put_undoDelete_restoresValues() throws Exception {
        Saved s = saved();
        ok(patchA(s, "{\"version\":1,\"note\":\"trở lại\",\"budgetVnd\":7}"));
        String b = activity(s.b().id(), P02, "13:00", "14:00");
        ok(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(2, List.of(b), List.of())));

        MockHttpServletResponse tooLong = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(3, List.of(
                with(activity(null, P01, "09:00", "10:00"), "\"note\":\"" + "x".repeat(501) + "\""), b), List.of())));
        assertThat(tooLong.getStatus()).isEqualTo(422);
        assertThat((List<String>) JsonPath.read(body(tooLong), "$.error.details.fieldErrors[*].field"))
                .containsExactly("days[0].activities[0].note");
        MockHttpServletResponse wrongType = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(3, List.of(
                with(activity(null, P01, "09:00", "10:00"), "\"budgetVnd\":\"7\""), b), List.of())));
        assertThat((String) JsonPath.read(body(wrongType), "$.error.code")).isEqualTo("COMMON_VALIDATION_FAILED");

        assertExtras(ok(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(3, List.of(
                with(activity(null, P01, "09:00", "10:00"), "\"note\":\"trở lại\",\"budgetVnd\":7"), b), List.of()))),
                "trở lại", 7);
    }

    // TC-08, phần nhật ký
    @Test
    void note_isNotLogged(CapturedOutput output) throws Exception {
        Saved s = saved();

        ok(patchA(s, "{\"version\":1,\"note\":\"GHICHURIENG\"}"));
        send(patchA(s, "{\"version\":2,\"note\":\"" + "GHICHURIENG".repeat(60) + "\"}"));
        send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(2, List.of(
                with(activity(null, P01, "25:00", "10:00"), "\"note\":\"GHICHURIENG\"")), List.of())));

        assertThat(output.getAll()).doesNotContain("GHICHURIENG");
    }

    private Saved saved() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act a = Act.of(1, P01, "09:00", "10:00");
        Act b = Act.of(1, P02, "13:00", "14:00");
        UUID option = insertOption(jdbc, job, 1, "valid", List.of(a, b));
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, option)).getStatus())
                .isEqualTo(201);
        return new Saved(tripId, a, b);
    }

    private static void assertExtras(DocumentContext json, String note, Number budget) {
        assertThat(json.read(A, java.util.Map.class)).containsKeys("note", "budgetVnd");
        assertThat(json.read(A + ".note", String.class)).isEqualTo(note);
        assertThat(json.read(A + ".budgetVnd", Long.class)).isEqualTo(budget == null ? null : budget.longValue());
    }

    private static String with(String activityJson, String fields) {
        return activityJson.substring(0, activityJson.length() - 1) + "," + fields + "}";
    }

    private static MockHttpServletRequestBuilder patchA(Saved s, String json) {
        return authed(patch(ApiPaths.ITINERARY_TRIP_ACTIVITY, s.tripId(), s.a().id()), TOKEN_USER_A)
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private static String body(MockHttpServletResponse r) throws Exception {
        return r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private DocumentContext ok(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse r = send(request);
        assertThat(r.getStatus()).as(body(r)).isEqualTo(200);
        return JsonPath.parse(body(r));
    }
}
