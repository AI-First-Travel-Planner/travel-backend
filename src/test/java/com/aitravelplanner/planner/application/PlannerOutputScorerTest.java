package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.ai.PlannerModel.Candidate;
import com.aitravelplanner.integrations.ai.PlannerModel.Day;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.Destination;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.ai.PlannerModel.Retained;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.application.PlannerOutputScorer.Metric;
import com.aitravelplanner.planner.application.PlannerOutputScorer.Score;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-116 §10. Chuyến 2 ngày: ngày 1 ở điểm đến A, ngày 2 ở điểm đến B. */
class PlannerOutputScorerTest {

    static final UUID A = new UUID(1, 1);
    static final UUID B = new UUID(1, 2);
    static final UUID DINING = new UUID(3, 1);
    static final LocalDate START = LocalDate.of(2027, 3, 2);

    static UUID a(int n) {
        return new UUID(2, n);
    }

    static UUID b(int n) {
        return new UUID(2, 100 + n);
    }

    static PlannerRequest request(int placesPerDestination, LocalTime start2, LocalTime end2, Retained... retained) {
        List<Candidate> candidates = new ArrayList<>();
        IntStream.rangeClosed(1, placesPerDestination).forEach(i -> {
            candidates.add(candidate(a(i), A, PlaceType.ATTRACTION));
            candidates.add(candidate(b(i), B, PlaceType.ATTRACTION));
        });
        candidates.add(candidate(DINING, A, PlaceType.DINING));
        return new PlannerRequest(List.of(new Destination(A, "A", 1), new Destination(B, "B", 2)), START,
                START.plusDays(1), 2,
                List.of(new Day(1, START, A, LocalTime.of(8, 0), LocalTime.of(21, 0)),
                        new Day(2, START.plusDays(1), B, start2, end2)),
                5_000_000L, 2, List.of(Interest.NATURE), false, TransportMode.MOTORBIKE, candidates,
                List.of(retained));
    }

    static PlannerRequest request(Retained... retained) {
        return request(12, LocalTime.of(8, 0), LocalTime.of(21, 0), retained);
    }

    static Candidate candidate(UUID id, UUID destination, PlaceType type) {
        return new Candidate(id, destination, "Nơi " + id.getLeastSignificantBits(), type, List.of(), null, 60, null);
    }

    static Retained retained(UUID place, String start, String end) {
        return new Retained(2, START.plusDays(1), place, LocalTime.parse(start), LocalTime.parse(end));
    }

    static DayChoice day(int index, List<UUID> morning, List<UUID> extra) {
        return new DayChoice(index, morning, List.of(), List.of(), extra);
    }

    static List<UUID> ids(UUID... ids) {
        return Arrays.asList(ids);
    }

    static OptionChoice option(DayChoice... days) {
        return new OptionChoice(List.of(days));
    }

    /** Phương án đúng, dùng địa điểm {@code 2n-1}, {@code 2n} mỗi ngày. */
    static OptionChoice good(int n) {
        return option(day(1, ids(a(2 * n - 1), a(2 * n)), ids(a(10), a(11), a(12))),
                day(2, ids(b(2 * n - 1), b(2 * n)), ids(b(10), b(11), b(12))));
    }

    static Score score(PlannerRequest request, OptionChoice... options) {
        return PlannerOutputScorer.score(request, new PlannerResponse(List.of(options)), null);
    }

    /** Thay phương án 1, hai phương án còn lại đúng. */
    static Score scoreFirst(OptionChoice first) {
        return score(request(), first, good(2), good(3));
    }

    static void assertOnlyFails(Score score, Metric... failing) {
        assertThat(score.passed().entrySet().stream().filter(e -> !e.getValue()).map(Map.Entry::getKey))
                .as(score.problems().toString()).containsExactlyInAnyOrder(failing);
    }

    @Test
    void tc01_correctOutput_everyMetricPasses() {
        Score s = score(request(retained(b(9), "09:00", "10:00")), good(1), good(2), good(3));

        assertThat(s.passed()).containsOnlyKeys(Metric.values()).doesNotContainValue(false);
        assertThat(s.problems()).isEmpty();
    }

    @Test
    void tc02_unknownId_idsValidFails_positionReported() {
        UUID unknown = new UUID(9, 9);

        Score morning = scoreFirst(option(day(1, ids(a(1), unknown), ids(a(10), a(11), a(12))),
                good(1).days().get(1)));
        assertOnlyFails(morning, Metric.IDS_VALID);
        assertThat(morning.problems()).containsExactly("ids_valid: PA1 ngày 1 sáng vị trí 2: " + unknown);

        Score extra = scoreFirst(option(day(1, ids(a(1), a(2)), ids(null, a(11), a(12))), good(1).days().get(1)));
        assertOnlyFails(extra, Metric.IDS_VALID, Metric.EXTRA_OK);
        assertThat(extra.problems()).containsExactly("ids_valid: PA1 ngày 1 extra vị trí 1: không đọc được",
                "extra_ok: PA1 ngày 1: 1 địa điểm không có trong ứng viên");
    }

    @Test
    void tc03_wrongShape_wellFormedFails() {
        assertOnlyFails(score(request(), good(1), good(2)), Metric.WELL_FORMED);
        assertOnlyFails(scoreFirst(option(good(1).days().get(0))), Metric.WELL_FORMED);
        assertThat(scoreFirst(option(good(1).days().get(0), good(1).days().get(0))).passed())
                .containsEntry(Metric.WELL_FORMED, false);
    }

    @Test
    void tc04_otherDestinationOrDining_rightPlaceFails() {
        assertOnlyFails(scoreFirst(option(day(1, ids(a(1), b(7)), ids(a(10), a(11), a(12))),
                good(1).days().get(1))), Metric.RIGHT_PLACE);
        assertOnlyFails(scoreFirst(option(day(1, ids(a(1), DINING), ids(a(10), a(11), a(12))),
                good(1).days().get(1))), Metric.RIGHT_PLACE);
    }

    @Test
    void tc05_samePlaceTwice_noRepeatFails() {
        assertThat(scoreFirst(option(good(1).days().get(0),
                day(2, ids(b(1), b(2), b(1)), ids(b(10), b(11), b(12))))).passed())
                .containsEntry(Metric.NO_REPEAT, false);
        // Lặp ở hai ngày khác nhau
        assertThat(scoreFirst(option(good(1).days().get(0),
                day(2, ids(b(1), a(1)), ids(b(10), b(11), b(12))))).passed())
                .containsEntry(Metric.NO_REPEAT, false);
    }

    @Test
    void tc06_emptyDay_failsOnlyWhenDayHasRoom() {
        OptionChoice empty2 = option(good(1).days().get(0), day(2, ids(), ids(b(10), b(11), b(12))));
        LocalTime eight = LocalTime.of(8, 0);

        assertThat(score(request(), empty2, good(2), good(3)).passed()).containsEntry(Metric.NO_EMPTY_DAY, false);
        assertThat(score(request(12, null, null), empty2, good(2), good(3)).passed())
                .containsEntry(Metric.NO_EMPTY_DAY, true);
        assertThat(score(request(12, eight, LocalTime.of(9, 30)), empty2, good(2), good(3)).passed())
                .containsEntry(Metric.NO_EMPTY_DAY, true);
        Retained[] full = {retained(b(7), "08:00", "11:30"), retained(b(8), "13:00", "16:30"),
                retained(b(9), "17:30", "20:30")};
        assertThat(score(request(full), empty2, good(2), good(3)).passed())
                .containsEntry(Metric.NO_EMPTY_DAY, true);
        // Trống đúng 2 giờ giữa hai hoạt động giữ lại
        assertThat(score(request(retained(b(7), "08:00", "11:00"), retained(b(8), "13:00", "20:00")), empty2,
                good(2), good(3)).passed()).containsEntry(Metric.NO_EMPTY_DAY, false);
    }

    @Test
    void tc07_extras_countDuplicateOrAlreadyUsed() {
        OptionChoice two = option(day(1, ids(a(1), a(2)), ids(a(10), a(11))), good(1).days().get(1));
        OptionChoice used = option(day(1, ids(a(1), a(2)), ids(a(10), a(11), a(2))), good(1).days().get(1));
        OptionChoice twice = option(day(1, ids(a(1), a(2)), ids(a(10), a(11), a(11))), good(1).days().get(1));

        assertOnlyFails(scoreFirst(two), Metric.EXTRA_OK);
        assertOnlyFails(scoreFirst(used), Metric.EXTRA_OK);
        assertOnlyFails(scoreFirst(twice), Metric.EXTRA_OK);
    }

    @Test
    void tc07b_extraUsedOnLaterDay_fails() {
        OptionChoice later = option(day(1, ids(a(1)), ids(a(10), a(11), a(12))),
                day(2, ids(b(1), b(2), a(10)), ids(b(10), b(11), b(12))));

        assertThat(scoreFirst(later).passed()).containsEntry(Metric.EXTRA_OK, false);
    }

    @Test
    void tc08_retainedPlaceChosenAgain_noRetainedFails() {
        assertOnlyFails(score(request(retained(b(1), "09:00", "10:00")), good(1), good(2), good(3)),
                Metric.NO_RETAINED);
        assertThat(scoreFirst(good(1)).passed()).doesNotContainKey(Metric.NO_RETAINED);
    }

    @Test
    void tc09_similarOptions_countedOnlyWithEnoughPlaces() {
        // Phương án 1 và 2 chỉ khác nhau 2 địa điểm
        OptionChoice near = option(day(1, ids(a(1), a(3)), ids(a(10), a(11), a(12))), good(1).days().get(1));

        assertOnlyFails(score(request(), good(1), near, good(3)), Metric.OPTIONS_DIFFER);
        PlannerRequest few = request(3, LocalTime.of(8, 0), LocalTime.of(21, 0));
        assertThat(score(few, good(1), near, good(1)).passed()).doesNotContainKey(Metric.OPTIONS_DIFFER);
    }

    @Test
    void tc10_callFailed_blockingMetricsFail_reasonKept() {
        Score s = PlannerOutputScorer.score(request(), null, "http 429 RESOURCE_EXHAUSTED");

        assertThat(s.passed()).containsOnly(Map.entry(Metric.WELL_FORMED, false), Map.entry(Metric.IDS_VALID, false));
        assertThat(s.problems()).contains("well_formed: http 429 RESOURCE_EXHAUSTED");
    }

    @Test
    void tc11_casesFile_thirtyUniqueCases_retainedPlacesExist() throws Exception {
        ObjectMapper json = new ObjectMapper();
        JsonNode cases = json.readTree(Path.of("evals", "eval-06", "cases.json").toFile()).get("cases");
        Map<String, Set<String>> refs = new HashMap<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode c : cases) {
            assertThat(ids.add(c.get("id").asText())).as(c.get("id").asText()).isTrue();
            LocalDate start = LocalDate.parse(c.get("startDate").asText());
            LocalDate end = LocalDate.parse(c.get("endDate").asText());
            assertThat(end).isAfterOrEqualTo(start);
            Set<String> known = new HashSet<>();
            for (JsonNode d : c.get("destinations")) {
                Path file = Path.of("data", "places", d.asText() + ".json");
                assertThat(Files.exists(file)).as(file.toString()).isTrue();
                if (!refs.containsKey(d.asText())) {
                    Set<String> all = new HashSet<>();
                    json.readTree(file.toFile()).get("places").forEach(p -> all.add(p.get("sourceRef").asText()));
                    refs.put(d.asText(), all);
                }
                known.addAll(refs.get(d.asText()));
            }
            for (JsonNode r : c.path("retained")) {
                assertThat(known).contains(r.get("sourceRef").asText());
                assertThat(LocalDate.parse(r.get("date").asText())).isBetween(start, end);
            }
            if (c.hasNonNull("placeNameOverride")) {
                assertThat(known).contains(c.get("placeNameOverride").get("sourceRef").asText());
            }
        }
        assertThat(ids).hasSize(30);
    }
}
