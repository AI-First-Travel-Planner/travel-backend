package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.integrations.places.PlaceSource;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.itinerary.application.ItineraryLegRecalculator;
import com.aitravelplanner.itinerary.application.ItineraryPlaceUsage;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.DA_NANG;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P09_DINING;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activitiesBody;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activity;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.putActivities;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.suggestion;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** TASK-191 §10, TC-01 đến TC-09. */
@WebLayerTest
class ItineraryBackupIT {

    private static final String HOI_AN_PLACE = "01900000-0000-7000-8000-0000000e0301";
    private static final UUID DA_NANG_ID = UUID.fromString(DA_NANG);
    private static final String A = "$.data.days[0].activities[0]";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ItineraryPlaceUsage usage;

    @MockitoSpyBean
    PlaceSource source;

    @MockitoSpyBean
    ItineraryLegRecalculator recalculator;

    @BeforeEach
    @AfterEach
    void reset() {
        org.mockito.Mockito.reset(source, recalculator);
        TestData.reset(jdbc);
    }

    private record Saved(String tripId, Act a, Act b, Act c) {
    }

    // TC-01
    @Test
    void setReadClear() throws Exception {
        Saved s = saved();

        ok(setBackup(s, 1, P02));
        DocumentContext read = ok(getItinerary(s.tripId(), TOKEN_USER_A));
        assertThat(read.read(A + ".backup.place.id", String.class)).isEqualTo(P02);
        assertThat(read.read(A + ".backup.place.name", String.class)).isNotBlank();
        assertThat(read.read(A + ".isManuallyEdited", Boolean.class)).isFalse();

        DocumentContext cleared = ok(patchA(s, "{\"version\":2,\"backupPlaceId\":null}"));
        assertThat(cleared.<Object>read(A + ".backup")).isNull();
    }

    // TC-02
    @Test
    void rejectsPlacesThatCannotBeBackup() throws Exception {
        Saved s = saved();
        String own = customPlace(s.tripId());
        hide(P02);

        for (String place : List.of(P09_DINING, HOI_AN_PLACE, P02, P01, UUID.randomUUID().toString(), own)) {
            MockHttpServletResponse r = send(setBackup(s, 1, place));
            assertThat(r.getStatus()).as(place).isEqualTo(422);
            assertThat((List<String>) JsonPath.read(body(r), "$.error.details.fieldErrors[*].code")).as(place)
                    .containsExactly("ITINERARY_BACKUP_NOT_ALLOWED");
        }
        for (String place : List.of("nope", "1-1-1-1-1")) {
            assertThat((String) JsonPath.read(body(send(setBackup(s, 1, place))), "$.error.code"))
                    .isEqualTo("COMMON_VALIDATION_FAILED");
        }
        assertThat(ok(getItinerary(s.tripId(), TOKEN_USER_A)).read("$.data.version", Integer.class)).isEqualTo(1);
    }

    // TC-03
    @Test
    void swapTwice_backToStart_evenWhenHidden() throws Exception {
        Saved s = saved();
        ok(patchA(s, "{\"version\":1,\"isPinned\":true,\"note\":\"mưa\",\"budgetVnd\":9,\"backupPlaceId\":\"" + P04
                + "\"}"));
        assertThat(ok(getItinerary(s.tripId(), TOKEN_USER_A))
                .read("$.data.unscheduledSuggestions[*].place.id", List.class)).isEqualTo(List.of(P04));

        DocumentContext once = ok(swap(s, 2));

        assertThat(once.read("$.data.version", Integer.class)).isEqualTo(3);
        assertThat(once.read(A + ".id", String.class)).isEqualTo(s.a().id().toString());
        assertThat(once.read(A + ".place.id", String.class)).isEqualTo(P04);
        assertThat(once.read(A + ".backup.place.id", String.class)).isEqualTo(P01);
        assertThat(once.read(A + ".startTime", String.class)).isEqualTo("09:00");
        assertThat(once.read(A + ".isPinned", Boolean.class)).isTrue();
        assertThat(once.read(A + ".isManuallyEdited", Boolean.class)).isTrue();
        assertThat(once.read(A + ".note", String.class)).isEqualTo("mưa");
        assertThat(once.read(A + ".budgetVnd", Long.class)).isEqualTo(9);
        assertThat(once.read("$.data.unscheduledSuggestions", List.class)).isEmpty();
        assertThat(once.read("$.data.days[0].legs[0].fromActivityId", String.class)).isEqualTo(s.a().id().toString());

        hide(P01);
        DocumentContext twice = ok(swap(s, 3));
        assertThat(twice.read(A + ".place.id", String.class)).isEqualTo(P01);
        assertThat(twice.read(A + ".backup.place.id", String.class)).isEqualTo(P04);
    }

    // TC-03: chỉ chặng của ngày được đổi tính lại. TASK-189 TC-01: ghi chú không đụng chặng nào
    @Test
    void swap_recalculatesOnlyItsDay() throws Exception {
        Saved s = saved();
        DocumentContext before = ok(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1,
                List.of(activity(s.a().id(), P01, "09:15", "10:00"), activity(s.b().id(), P02, "13:00", "14:00")),
                List.of(activity(s.c().id(), P02, "09:00", "10:00"), activity(null, P01, "14:00", "15:00")))));
        List<String> day1 = before.read("$.data.days[0].legs[*].id");
        List<String> day2 = before.read("$.data.days[1].legs[*].id");
        assertThat(day1).isNotEmpty();
        assertThat(day2).isNotEmpty();

        DocumentContext noted = ok(patchA(s, "{\"version\":2,\"note\":\"mưa\",\"backupPlaceId\":\"" + P04 + "\"}"));
        assertThat(noted.<List<String>>read("$.data.days[*].legs[*].id"))
                .containsExactlyElementsOf(java.util.stream.Stream.concat(day1.stream(), day2.stream()).toList());

        DocumentContext swapped = ok(swap(s, 3));
        assertThat(swapped.<List<String>>read("$.data.days[1].legs[*].id")).containsExactlyElementsOf(day2);
        assertThat(swapped.<List<String>>read("$.data.days[0].legs[*].id")).isNotEmpty().doesNotContainAnyElementsOf(day1);
    }

    // TC-04
    @Test
    void swapErrors() throws Exception {
        Saved s = saved();

        assertError(send(swap(s, 1)), 422, "ITINERARY_NO_BACKUP");
        ok(setBackup(s, 1, P02));
        assertError(send(swap(s, 1)), 409, "ITINERARY_VERSION_CONFLICT");
        assertError(send(swapBody(s, TOKEN_USER_A, "{}")), 422, "COMMON_VALIDATION_FAILED");
        assertError(send(swapBody(s, TOKEN_USER_B, "{\"version\":2}")), 404, "TRIP_NOT_FOUND");
    }

    // TC-05
    @Test
    void twoSwapsAtOnce_oneWins() throws Exception {
        Saved s = saved();
        ok(setBackup(s, 1, P02));
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = pool.invokeAll(List.of(() -> send(swap(s, 2)).getStatus(),
                    () -> send(swap(s, 2)).getStatus()));

            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(200, 409);
        }
        assertThat(ok(getItinerary(s.tripId(), TOKEN_USER_A)).read(A + ".place.id", String.class)).isEqualTo(P02);
    }

    // TC-06
    @Test
    void ownPlaceStepsBackAndReturns() throws Exception {
        Saved s = saved();
        String own = customPlace(s.tripId());
        jdbc.update("UPDATE itinerary_activity SET place_id = ? WHERE id = ?", UUID.fromString(own), s.a().id());
        ok(setBackup(s, 1, P02));

        assertThat(ok(swap(s, 2)).read(A + ".backup.place.id", String.class)).isEqualTo(own);
        assertThat(ok(swap(s, 3)).read(A + ".place.id", String.class)).isEqualTo(own);
    }

    // TC-07
    @Test
    void put_changeToBackup_clearsIt_undoDelete_restoresHiddenBackup() throws Exception {
        Saved s = saved();
        ok(setBackup(s, 1, P02));
        String b = activity(s.b().id(), P02, "13:00", "14:00");
        List<String> day2 = List.of(activity(s.c().id(), P02, "09:00", "10:00"));

        DocumentContext changed = ok(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(2,
                List.of(activity(s.a().id(), P02, "09:00", "10:00"), b), day2)));
        assertThat(changed.<Object>read(A + ".backup")).isNull();

        ok(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(3, List.of(b), day2)));
        hide(P04);
        String again = activity(null, P01, "09:00", "10:00");
        DocumentContext undone = ok(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(4, List.of(
                again.substring(0, again.length() - 1) + ",\"backupPlaceId\":\"" + P04 + "\"}", b), day2)));
        assertThat(undone.read(A + ".backup.place.id", String.class)).isEqualTo(P04);
    }

    // TC-07: chuyến đã bỏ điểm đến nhưng lịch còn ngày ở đó
    @Test
    void undoDelete_keepsBackupOfItineraryDestination() throws Exception {
        Saved s = saved();
        String own = customPlace(s.tripId());
        jdbc.update("UPDATE trip_destination SET destination_id = ? WHERE trip_id = ?",
                UUID.fromString("01900000-0000-7000-8000-000000000003"), UUID.fromString(s.tripId()));
        String b = activity(s.b().id(), P02, "13:00", "14:00");
        String again = activity(null, own, "09:00", "10:00");

        DocumentContext undone = ok(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1, List.of(
                again.substring(0, again.length() - 1) + ",\"backupPlaceId\":\"" + P04 + "\"}", b),
                List.of(activity(s.c().id(), P02, "09:00", "10:00")))));

        assertThat(undone.read(A + ".backup.place.id", String.class)).isEqualTo(P04);
    }

    // TC-08
    @Test
    void backupCountsAsUsed_goneFromData_isNull() throws Exception {
        Saved s = saved();
        ok(setBackup(s, 1, P04));
        assertThat(usage.inUse(List.of(UUID.fromString(P04)))).containsExactly(UUID.fromString(P04));

        jdbc.update("UPDATE itinerary_activity SET backup_place_id = ? WHERE id = ?", UUID.randomUUID(), s.a().id());

        assertThat(ok(getItinerary(s.tripId(), TOKEN_USER_A)).<Object>read(A + ".backup")).isNull();
        assertError(send(swap(s, 2)), 422, "ITINERARY_NO_BACKUP");
    }

    // TC-12
    @Test
    void backupOutsideTripDestinations_stillShown_swapRefused_canBeCleared() throws Exception {
        Saved s = saved();
        jdbc.update("UPDATE itinerary_activity SET backup_place_id = ? WHERE id = ?", UUID.fromString(HOI_AN_PLACE),
                s.a().id());

        assertThat(ok(getItinerary(s.tripId(), TOKEN_USER_A)).read(A + ".backup.place.id", String.class))
                .isEqualTo(HOI_AN_PLACE);
        assertError(send(swap(s, 1)), 422, "ITINERARY_BACKUP_OUTSIDE_TRIP");
        DocumentContext after = ok(getItinerary(s.tripId(), TOKEN_USER_A));
        assertThat(after.read("$.data.version", Integer.class)).isEqualTo(1);
        assertThat(after.read(A + ".place.id", String.class)).isEqualTo(P01);
        assertThat(ok(setBackup(s, 1, null)).<Object>read(A + ".backup")).isNull();
    }

    // TC-09
    @Test
    void legsFail_swapStillSaved() throws Exception {
        Saved s = saved();
        ok(setBackup(s, 1, P04));
        doThrow(new IllegalStateException("ép lỗi")).when(recalculator).recalculate(any(), anyString(), anyInt(), any());

        DocumentContext r = ok(swap(s, 2));

        assertThat(r.read(A + ".place.id", String.class)).isEqualTo(P04);
        assertThat(r.read("$.data.days[0].legs", List.class)).isEmpty();
    }

    /** Ngày 1: P01, P02; ngày 2: P02. P04 ở "Chưa xếp giờ". */
    private Saved saved() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act a = Act.of(1, P01, "09:00", "10:00");
        Act b = Act.of(1, P02, "13:00", "14:00");
        Act c = Act.of(2, P02, "09:00", "10:00");
        UUID option = insertOption(jdbc, job, 1, "valid", List.of(a, b, c), List.of(suggestion(P04, "no_time_slot", 1)));
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, option)).getStatus())
                .isEqualTo(201);
        return new Saved(tripId, a, b, c);
    }

    private String customPlace(String tripId) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary_custom_place (id, trip_id, destination_id, origin, kind, name, created_at) "
                + "VALUES (?, ?, ?, 'user_manual', 'attraction', 'Nhà bạn', now())", id, UUID.fromString(tripId),
                DA_NANG_ID);
        return id.toString();
    }

    /** Nơi bị ẩn: không còn ở danh sách đang dùng, vẫn đọc được cho lịch đã lưu. */
    private void hide(String placeId) {
        List<Place> all = source.placesIncludingRetiredOf(DA_NANG_ID);
        doReturn(all).when(source).placesIncludingRetiredOf(DA_NANG_ID);
        doReturn(all.stream().filter(p -> !p.id().toString().equals(placeId)).toList()).when(source)
                .placesOf(DA_NANG_ID);
    }

    private static MockHttpServletRequestBuilder setBackup(Saved s, int version, String placeId) {
        String value = placeId == null ? "null" : "\"" + placeId + "\"";
        return patchA(s, "{\"version\":" + version + ",\"backupPlaceId\":" + value + "}");
    }

    private static MockHttpServletRequestBuilder patchA(Saved s, String json) {
        return authed(patch(ApiPaths.ITINERARY_TRIP_ACTIVITY, s.tripId(), s.a().id()), TOKEN_USER_A)
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static MockHttpServletRequestBuilder swap(Saved s, int version) {
        return swapBody(s, TOKEN_USER_A, "{\"version\":" + version + "}");
    }

    private static MockHttpServletRequestBuilder swapBody(Saved s, String token, String json) {
        return authed(post(ApiPaths.ITINERARY_TRIP_BACKUP_SWAP, s.tripId(), s.a().id()), token)
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static void assertError(MockHttpServletResponse r, int status, String code) throws Exception {
        assertThat(r.getStatus()).as(body(r)).isEqualTo(status);
        assertThat((String) JsonPath.read(body(r), "$.error.code")).isEqualTo(code);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private static String body(MockHttpServletResponse r) throws Exception {
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    private DocumentContext ok(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse r = send(request);
        assertThat(r.getStatus()).as(body(r)).isEqualTo(200);
        return JsonPath.parse(body(r));
    }
}
