package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.itinerary.application.UnscheduledSuggestions.PlanDay;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-169 §10 TC-10 — gộp mục "Chưa xếp giờ" khi chọn phương án mới (§6.4). */
class UnscheduledSuggestionsTest {

    static final UUID DA_NANG = UUID.randomUUID();
    static final UUID HOI_AN = UUID.randomUUID();
    static final UUID CHO_HAN = UUID.randomUUID();
    static final UUID CAU_RONG = UUID.randomUUID();
    static final UUID CHUA_CAU = UUID.randomUUID();
    static final UUID BA_NA = UUID.randomUUID();
    static final LocalDate DAY_1 = LocalDate.of(2027, 1, 10);
    static final Map<UUID, UUID> DESTINATION_OF = Map.of(CHO_HAN, DA_NANG, CAU_RONG, DA_NANG, BA_NA, DA_NANG,
            CHUA_CAU, HOI_AN);
    static final ObjectMapper JSON = new ObjectMapper();

    /** Phương án 3 ngày, cả ba ở Đà Nẵng. */
    static final List<PlanDay> THREE_DAYS = List.of(new PlanDay(DAY_1, DA_NANG), new PlanDay(DAY_1.plusDays(1), DA_NANG),
            new PlanDay(DAY_1.plusDays(2), DA_NANG));

    static String row(UUID place, String reason, LocalDate date) {
        return "{\"place\":{\"id\":\"" + place + "\"},\"reason\":\"" + reason + "\",\"date\":"
                + (date == null ? "null" : "\"" + date + "\"") + "}";
    }

    static JsonNode rows(String... rows) {
        try {
            return JSON.readTree("[" + String.join(",", rows) + "]");
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    static JsonNode userAdded(UUID place, int day) {
        return rows(row(place, "user_added", DAY_1.plusDays(day - 1L)));
    }

    static List<String> show(JsonNode rows) {
        List<String> out = new ArrayList<>();
        rows.forEach(r -> out.add(r.path("place").path("id").asText() + " " + r.path("reason").asText() + " "
                + r.path("date").asText()));
        return out;
    }

    static List<String> merge(JsonNode current, JsonNode option, Set<UUID> scheduled, Set<UUID> tripDestinations,
                              List<PlanDay> days) {
        return show(UnscheduledSuggestions.merge(current, option, scheduled, DESTINATION_OF, tripDestinations, days));
    }

    @Test
    void placeScheduledByOption_dropped() {
        assertThat(merge(userAdded(CHO_HAN, 2), rows(), Set.of(CHO_HAN), Set.of(DA_NANG), THREE_DAYS)).isEmpty();
    }

    @Test
    void placeAlsoUnscheduledInOption_userRowKept() {
        JsonNode option = rows(row(BA_NA, "no_time_slot", DAY_1), row(CHO_HAN, "visit_duration_unknown", null));

        assertThat(merge(userAdded(CHO_HAN, 2), option, Set.of(), Set.of(DA_NANG), THREE_DAYS))
                .containsExactly(BA_NA + " no_time_slot " + DAY_1, CHO_HAN + " user_added " + DAY_1.plusDays(1));
    }

    @Test
    void destinationNoLongerInTrip_dropped() {
        assertThat(merge(userAdded(CHUA_CAU, 2), rows(), Set.of(), Set.of(DA_NANG), THREE_DAYS)).isEmpty();
    }

    @Test
    void placeNoLongerKnown_dropped() {
        assertThat(merge(userAdded(UUID.randomUUID(), 2), rows(), Set.of(), Set.of(DA_NANG), THREE_DAYS)).isEmpty();
    }

    @Test
    void dateNoLongerInItinerary_movesToFirstDayOfDestination() {
        List<PlanDay> days = List.of(new PlanDay(DAY_1, HOI_AN), new PlanDay(DAY_1.plusDays(1), DA_NANG),
                new PlanDay(DAY_1.plusDays(2), DA_NANG));

        assertThat(merge(userAdded(CAU_RONG, 5), rows(), Set.of(), Set.of(DA_NANG, HOI_AN), days))
                .containsExactly(CAU_RONG + " user_added " + DAY_1.plusDays(1));
    }

    @Test
    void dateNowBelongsToOtherDestination_movesToFirstDayOfDestination() {
        List<PlanDay> days = List.of(new PlanDay(DAY_1, DA_NANG), new PlanDay(DAY_1.plusDays(1), HOI_AN));

        assertThat(merge(userAdded(CHO_HAN, 2), rows(), Set.of(), Set.of(DA_NANG, HOI_AN), days))
                .containsExactly(CHO_HAN + " user_added " + DAY_1);
    }

    @Test
    void destinationInTripWithoutAnyDay_movesToFirstDay() {
        assertThat(merge(userAdded(CHUA_CAU, 2), rows(), Set.of(), Set.of(DA_NANG, HOI_AN), THREE_DAYS))
                .containsExactly(CHUA_CAU + " user_added " + DAY_1);
    }

    @Test
    void otherReasonsOfOldItinerary_dropped_dateStillValid_kept() {
        JsonNode current = rows(row(BA_NA, "no_time_slot", DAY_1), row(CAU_RONG, "visit_duration_unknown", null),
                row(CHO_HAN, "user_added", DAY_1.plusDays(1)));

        assertThat(merge(current, rows(), Set.of(), Set.of(DA_NANG), THREE_DAYS))
                .containsExactly(CHO_HAN + " user_added " + DAY_1.plusDays(1));
    }
}
