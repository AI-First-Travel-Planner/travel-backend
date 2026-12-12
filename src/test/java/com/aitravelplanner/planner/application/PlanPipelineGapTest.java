package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.application.PlanPipeline.RejectReason;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.routing.application.RoutingFakes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-042 §10 TC-9 → TC-12 — địa điểm dự phòng AI đề xuất đi qua pipeline (FR-T042-1 → FR-T042-6). Chuyến 1 ngày Đà
 * Nẵng: …01 08:00–08:45, …04 12:00–13:30 ⇒ trống 180 phút.
 */
class PlanPipelineGapTest {

    static final PlanningInput ONE_DAY = input(9_000_000L, 1, DA_NANG);

    static List<UUID> of(String... ddss) {
        return Arrays.stream(ddss).map(PipelineFixtures::place).toList();
    }

    static OptionChoice option(List<UUID> morning, List<UUID> afternoon, List<UUID> extra) {
        return new OptionChoice(List.of(new DayChoice(1, morning, afternoon, List.of(), extra)));
    }

    static PipelineResult run(PlanningInput in, OptionChoice... options) {
        return new PlanPipeline(placeService(), req -> new PlannerResponse(List.of(options)), 15)
                .run(in, s -> { }, ids());
    }

    /** Địa điểm theo giờ của ngày 1, phương án có địa điểm đầu ngày là {@code first}. */
    static List<String> day(PipelineResult r, String first) {
        return r.options().stream().map(PlanPipelineGapTest::day).filter(d -> d.get(0).startsWith(first + " "))
                .findFirst().orElseThrow();
    }

    static List<String> day(GeneratedOption o) {
        return o.plan().days().get(0).activities().stream()
                .map(a -> a.place().id().toString().substring(32) + " " + a.startTime() + "-" + a.endTime()).toList();
    }

    @Test
    void tc9_foreignDiningAndMainIdsInExtra_rejectedOrSkipped_validOneInserted() {
        PipelineResult r = run(ONE_DAY, option(of("0201"), of("0204"), of("0299", "0201", "0202")));

        assertThat(day(r, "0201")).containsExactly("0201 08:00-08:45", "0202 09:00-10:00", "0204 12:00-13:30");
        assertThat(r.rejected()).singleElement().satisfies(x -> {
            assertThat(x.placeId()).isEqualTo(place("0299"));
            assertThat(x.dayIndex()).isEqualTo(1);
            assertThat(x.reason()).isEqualTo(RejectReason.UNKNOWN_PLACE);
        });
        assertThat(r.options()).allSatisfy(o ->
                assertThat(new PlanValidator().validate(ONE_DAY.toFrame(), o.plan()).violations()).isEmpty());
    }

    @Test
    void diningInExtra_rejected() {
        PipelineResult r = run(ONE_DAY, option(of("0201"), of("0204"), of("0209")));

        assertThat(day(r, "0201")).hasSize(2);
        assertThat(r.rejected()).extracting(PlanPipeline.RejectedPlace::reason)
                .containsExactly(RejectReason.NOT_ATTRACTION);
    }

    @Test
    void moreThanThreeExtras_onlyFirstThreeUsed() {
        PipelineResult r = run(ONE_DAY, option(of("0201"), of("0204"), of("0203", "0203", "0203", "0202")));

        assertThat(day(r, "0201")).hasSize(2);
    }

    @Test
    void unusedExtra_notInUnscheduledSuggestions() {
        PipelineResult r = run(ONE_DAY, option(of("0201"), of("0204"), of("0203", "0202")));

        assertThat(r.options()).allSatisfy(o -> {
            assertThat(o.plan().unscheduledSuggestions()).isEmpty();
            assertThat(o.plan().dropped()).isEmpty();
        });
    }

    @Test
    void retainedPlaceInExtra_rejected_retainedUntouched() {
        var pinned = retained(1, "0202", "15:00", "16:00", true, false);
        PipelineResult r = run(ONE_DAY.withRetained(List.of(pinned)),
                option(of("0201"), of("0204"), of("0202")));

        assertThat(r.rejected()).extracting(PlanPipeline.RejectedPlace::reason)
                .containsExactly(RejectReason.DUPLICATE_RETAINED);
        assertThat(day(r, "0201")).containsExactly("0201 08:00-08:45", "0204 12:00-13:30", "0202 15:00-16:00");
    }

    @Test
    void tc10_insertWouldLeaveTwoDifferences_notInserted() {
        // {01, 04} và {02, 04, 05} khác nhau 3 địa điểm; chèn 02 ⇒ còn 2.
        PipelineResult r = run(ONE_DAY, option(of("0201"), of("0204"), of("0202")),
                option(of("0202"), of("0204", "0205"), List.of()));

        assertThat(day(r, "0201")).containsExactly("0201 08:00-08:45", "0204 12:00-13:30");
    }

    @Test
    void stillThreeDifferencesAfterInsert_inserted() {
        // {01, 04} và {02, 05} khác nhau 4 ⇒ chèn 02 còn 3.
        PipelineResult r = run(ONE_DAY, option(of("0201"), of("0204"), of("0202")),
                option(of("0202"), of("0205"), List.of()));

        assertThat(day(r, "0201")).contains("0202 09:00-10:00");
    }

    @Test
    void sameMainPlaces_onlyExtraDiffers_oneOption() {
        PipelineResult r = run(ONE_DAY, option(of("0201"), of("0204"), of("0202")),
                option(of("0201"), of("0204"), List.of()));

        assertThat(r.options()).hasSize(1);
        assertThat(day(r, "0201")).hasSize(3);
    }

    @Test
    void tc11_noExtra_sameAsNullExtra_nothingInserted() {
        PipelineResult without = run(ONE_DAY, new OptionChoice(List.of(
                new DayChoice(1, of("0201"), of("0204"), List.of()))));

        assertThat(day(without, "0201")).containsExactly("0201 08:00-08:45", "0204 12:00-13:30");
        assertThat(without).isEqualTo(run(ONE_DAY, option(of("0201"), of("0204"), null)));
    }

    @Test
    void tc12_realRouteLongerThanEstimate_nextExtraInserted_legsFollowNewOrder() {
        RoutingFakes.CountingProvider provider = new RoutingFakes.CountingProvider(
                p -> RouteResult.available(1_600, 2_000, "poly")); // × 1,5 giờ nội thành = 40 phút
        PlannerModel ai = req -> new PlannerResponse(List.of(option(of("0201"), of("0202"), of("0206", "0204"))));

        PipelineResult r = new PlanPipeline(placeService(), ai, RoutingFakes.service(provider), 15)
                .run(ONE_DAY, s -> { }, ids());

        // 06 (120 phút): 09:25–11:25 + 40 phút > 12:00; 04 (90 phút): 09:25–10:55 + 40 phút vừa.
        GeneratedOption o = r.options().get(0);
        assertThat(day(o)).containsExactly("0201 08:00-08:45", "0204 09:25-10:55", "0202 12:00-13:00");
        assertThat(o.intracityLegs().get(0)).hasSize(2).allSatisfy(l -> assertThat(l.durationMinutes()).isEqualTo(40));
    }

    @Test
    void extraNotSentAsPreviousOption() {
        List<PlannerRequest> requests = new ArrayList<>();
        PlannerModel ai = req -> {
            requests.add(req);
            return new PlannerResponse(List.of(option(of("0201"), of("0204"), of("0202")),
                    option(of("0204"), of("0201"), of("0206"))));
        };

        new PlanPipeline(placeService(), ai, 15).run(ONE_DAY, s -> { }, ids());

        assertThat(requests).hasSize(2);
        assertThat(requests.get(1).previousOptions()).containsExactly(of("0201", "0204"), of("0204", "0201"));
    }

    @Test
    void sameOutputTwice_sameResult() {
        OptionChoice o = option(of("0201"), of("0204"), of("0202"));

        assertThat(run(ONE_DAY, o)).isEqualTo(run(ONE_DAY, o));
    }
}
