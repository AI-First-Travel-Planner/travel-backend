package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.integrations.ai.PlannerModel.Candidate;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.application.PlanOutcomeScorer.Option;
import com.aitravelplanner.planner.application.PlanOutcomeScorer.Outcome;
import com.aitravelplanner.planner.application.PlanOutcomeScorer.Stop;
import com.aitravelplanner.planner.application.PlanOutcomeScorer.Tally;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.planner.domain.SchedulablePlace;
import com.aitravelplanner.planner.domain.ScheduledPlan;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.aitravelplanner.planner.application.PlannerOutputScorerTest.a;
import static com.aitravelplanner.planner.application.PlannerOutputScorerTest.b;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-139 §10 TC-14. Chuyến 2 ngày, mỗi ngày trần 4, 3, 2 địa điểm. */
class PlanOutcomeScorerTest {

    static final List<Integer> TARGETS = List.of(4, 3, 2);

    static PlannerRequest request(int placesPerDestination) {
        return PlannerOutputScorerTest.request(placesPerDestination, LocalTime.of(8, 0), LocalTime.of(21, 0), TARGETS,
                TARGETS);
    }

    static Option option(OptionPace pace, List<Stop> day1, List<Stop> day2) {
        return new Option(pace, Map.of(1, day1, 2, day2));
    }

    static List<Stop> stops(UUID... ids) {
        return Arrays.stream(ids).map(id -> new Stop(id, false)).toList();
    }

    static final Option PACKED = option(OptionPace.PACKED, stops(a(1), a(2), a(3), a(4)), stops(b(1), b(2), b(3), b(4)));
    static final Option BALANCED = option(OptionPace.BALANCED, stops(a(5), a(6), a(7)), stops(b(5), b(6), b(7)));

    /** @param shared số địa điểm của ngày 1 và 2 trùng với phương án dày, tối đa 4 */
    static Option relaxed(int shared) {
        UUID[] ids = {a(8), a(9), b(8), b(9)};
        UUID[] packed = {a(1), a(2), b(1), b(2)};
        System.arraycopy(packed, 0, ids, 0, shared);
        return option(OptionPace.RELAXED, stops(ids[0], ids[1]), stops(ids[2], ids[3]));
    }

    @Test
    void tc14_threePacesNoReuse() {
        assertThat(PlanOutcomeScorer.score(request(12), List.of(PACKED, BALANCED, relaxed(0))))
                .isEqualTo(new Outcome(3, true, 3, 0, 3, 0, 6, 0));
    }

    @Test
    void tc14_missingPace() {
        assertThat(PlanOutcomeScorer.score(request(12), List.of(PACKED, BALANCED)))
                .isEqualTo(new Outcome(2, false, 1, 0, 2, 0, 4, 0));
        assertThat(PlanOutcomeScorer.score(request(12), List.of()))
                .isEqualTo(new Outcome(0, false, 0, 0, 0, 0, 0, 0));
    }

    /** Hai phương án cùng nhịp không thay được nhịp còn thiếu. */
    @Test
    void tc14_samePaceTwice_isNotThreePaces() {
        Option again = option(OptionPace.PACKED, stops(a(8), a(9)), stops(b(8), b(9)));
        assertThat(PlanOutcomeScorer.score(request(12), List.of(PACKED, BALANCED, again)).allPaces()).isFalse();
    }

    @Test
    void tc14_halfShared_isNotReuse_moreThanHalfIs() {
        assertThat(PlanOutcomeScorer.score(request(12), List.of(PACKED, BALANCED, relaxed(2))).reusingPairs()).isZero();
        assertThat(PlanOutcomeScorer.score(request(12), List.of(PACKED, BALANCED, relaxed(3))).reusingPairs())
                .isEqualTo(1);
    }

    /** 3 địa điểm mỗi điểm đến: không đủ cho ba nhịp (cần 7 mỗi loại), cũng không đủ để làm khác. */
    @Test
    void tc14_notEnoughPlaces_pairsAndPacesNotCounted() {
        Outcome outcome = PlanOutcomeScorer.score(request(3), List.of(relaxed(4), relaxed(4)));
        assertThat(outcome.allPaces()).isNull();
        assertThat(outcome.pairs()).isZero();
        assertThat(outcome.reusingPairs()).isZero();
        assertThat(outcome.options()).isEqualTo(2);
    }

    @Test
    void tc14_samePlaceOnTwoDays_optionRepeats() {
        Option repeats = option(OptionPace.RELAXED, stops(a(8), a(9)), stops(a(8), b(9)));
        assertThat(PlanOutcomeScorer.score(request(12), List.of(PACKED, repeats)).repeatingOptions()).isEqualTo(1);
    }

    @Test
    void tc14_dayOverTarget() {
        Option over = option(OptionPace.RELAXED, stops(a(8), a(9), a(10)), stops(b(8), b(9)));
        assertThat(PlanOutcomeScorer.score(request(12), List.of(PACKED, over)).daysOverTarget()).isEqualTo(1);
    }

    /** Nơi giữ lại nằm ở cả ba phương án theo ý người dùng: không tính là dùng lại, không tính vào trần. */
    @Test
    void tc14_retainedNotCountedInPairsAndTarget() {
        Stop kept = new Stop(a(11), true);
        Option packed = option(OptionPace.PACKED, stops(a(1), a(2), a(3), a(4)), stops(b(1)));
        Option one = option(OptionPace.RELAXED, List.of(kept, new Stop(a(8), false), new Stop(a(9), false)), List.of());
        Option two = option(OptionPace.BALANCED, List.of(kept, new Stop(a(5), false)), List.of());
        Outcome outcome = PlanOutcomeScorer.score(request(12), List.of(packed, two, one));
        assertThat(outcome.reusingPairs()).isZero();
        assertThat(outcome.daysOverTarget()).isZero();
        assertThat(outcome.repeatingOptions()).isZero();
    }

    @Test
    void tc14_tally_sumsRuns_skipsNotApplicable() {
        Tally tally = PlanOutcomeScorer.tally(List.of(new Outcome(3, true, 3, 1, 3, 0, 6, 0),
                new Outcome(2, false, 1, 1, 2, 1, 4, 1), new Outcome(1, null, 0, 0, 1, 0, 2, 0)));
        assertThat(tally.runs()).isEqualTo(3);
        assertThat(tally.optionCounts()).isEqualTo(Map.of(3, 1, 2, 1, 1, 1));
        assertThat(tally.metrics()).isEqualTo(Map.of(
                "all_paces", Map.of("count", 1, "total", 2),
                "reusing_pairs", Map.of("count", 2, "total", 4),
                "repeating_options", Map.of("count", 1, "total", 6),
                "days_over_target", Map.of("count", 1, "total", 12)));
    }

    /** Đúng bằng ngưỡng là đạt: 90%, 25%, 5%, 0 (TASK-139 §10, bù danh mục tắt). */
    @Test
    void gate_atThresholdPasses_beyondFails() {
        assertThat(PlanOutcomeScorer.gateFailures(metrics(54, 60, 45, 180, 9, 180, 0))).isEmpty();
        assertThat(PlanOutcomeScorer.gateFailures(metrics(53, 60, 45, 180, 9, 180, 0)))
                .singleElement().asString().startsWith("all_paces");
        assertThat(PlanOutcomeScorer.gateFailures(metrics(54, 60, 46, 180, 9, 180, 0)))
                .singleElement().asString().startsWith("reusing_pairs");
        assertThat(PlanOutcomeScorer.gateFailures(metrics(54, 60, 45, 180, 10, 180, 0)))
                .singleElement().asString().startsWith("repeating_options");
        assertThat(PlanOutcomeScorer.gateFailures(metrics(54, 60, 45, 180, 9, 180, 1)))
                .singleElement().asString().startsWith("days_over_target");
    }

    static Tally metrics(int paced, int runs, int reusing, int pairs, int repeating, int options, int over) {
        return new Tally(runs, Map.of(), Map.of("all_paces", Map.of("count", paced, "total", runs),
                "reusing_pairs", Map.of("count", reusing, "total", pairs),
                "repeating_options", Map.of("count", repeating, "total", options),
                "days_over_target", Map.of("count", over, "total", 600)));
    }

    /** Yêu cầu bị từ chối (4xx) và đầu ra hỏng là lỗi phải tính, không phải lỗi mạng. */
    @Test
    void networkError_onlyWhenNoReply() {
        assertThat(List.of("io ConnectException", "io HttpTimeoutException", "http 503 UNAVAILABLE",
                "http 429 RESOURCE_EXHAUSTED", "http 408 none")).allMatch(PlanOutcomeScorer::isNetworkError);
        assertThat(List.of("http 400 INVALID_ARGUMENT", "http 403 PERMISSION_DENIED", "empty reply",
                "output does not match schema", "finish reason MAX_TOKENS", "prompt blocked SAFETY"))
                .noneMatch(PlanOutcomeScorer::isNetworkError);
        assertThat(PlanOutcomeScorer.isNetworkError(null)).isFalse();
    }

    /** TASK-144 TC-13. Nơi giữ lại không tính vào khớp sở thích; ngày rỗng không tính vào giờ hết lịch. */
    @Test
    void task144_tc13_tracked_interestAndDayEnd() {
        PlannerRequest base = request(12);
        List<Interest> nature =
                List.of(Interest.NATURE);
        List<Candidate> candidates = base.candidates().stream()
                .map(c -> new Candidate(c.id(), c.destinationId(),
                        c.name(), c.type(), c.id().equals(a(2)) ? List.of() : nature, c.openingHours(),
                        c.visitDurationMinutes(), c.priceVnd())).toList();
        ScheduledPlan plan = new ScheduledPlan(
                List.of(day(1, activity(a(1), "08:00", "09:00", false), activity(a(2), "14:00", "15:00", false)),
                        day(2, activity(a(3), "14:00", "15:01", true)), day(3)), List.of(), List.of());

        assertThat(PlanOutcomeScorer.tracked(nature, candidates, List.of(plan)))
                .isEqualTo(new PlanOutcomeScorer.Tracked(1, 2, 1, 2));
        assertThat(PlanOutcomeScorer.tracked(List.of(), candidates, List.of(plan)))
                .isEqualTo(new PlanOutcomeScorer.Tracked(0, 0, 1, 2));

        PlanOutcomeScorer.Tracked one = new PlanOutcomeScorer.Tracked(1, 2, 1, 3);
        assertThat(PlanOutcomeScorer.withTracked(PlanOutcomeScorer.tally(List.of()), List.of(one, one)).metrics())
                .containsEntry("interest_match", Map.of("count", 2, "total", 4))
                .containsEntry("days_end_by_15", Map.of("count", 2, "total", 6)).containsKey("all_paces");
    }

    private static ScheduledPlan.Day day(int index,
                                         ScheduledPlan.Activity... activities) {
        return new ScheduledPlan.Day(DATE.plusDays(index - 1), index,
                new UUID(9, 9), List.of(activities), null);
    }

    private static final LocalDate DATE = LocalDate.of(2027, 3, 1);

    private static ScheduledPlan.Activity activity(UUID place, String start, String end, boolean pinned) {
        return new ScheduledPlan.Activity(UUID.randomUUID(), DATE,
                LocalTime.parse(start), LocalTime.parse(end),
                new SchedulablePlace(place, PlaceType.ATTRACTION, 60, null, Set.of()), pinned, false);
    }
}
