package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeServicePlus;
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static com.aitravelplanner.planner.application.PlanPipelineGapTest.ONE_DAY;
import static com.aitravelplanner.planner.application.PlanPipelineGapTest.day;
import static com.aitravelplanner.planner.application.PlanPipelineGapTest.of;
import static com.aitravelplanner.planner.application.PlanPipelineGapTest.option;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-105 §10 — hết địa điểm dự phòng AI đề xuất thì bù bằng địa điểm chưa dùng trong danh mục. Đà Nẵng mẫu: 01 45
 * phút (văn hoá), 02 60 phút (thiên nhiên), 03 thiếu thời lượng, 04 90 phút (văn hoá), 05 60 phút (giải trí, thiếu toạ
 * độ), 06 120 phút (thiên nhiên). Chỉ số càng gần nhau thì địa điểm càng gần nhau.
 */
class PlanPipelineCatalogTest {

    static PipelineResult run(PlanningInput in, OptionChoice... options) {
        return run(placeService(), in, options);
    }

    static PipelineResult run(PlaceService places, PlanningInput in, OptionChoice... options) {
        PlanPipeline pipeline = new PlanPipeline(places, req -> new PlannerResponse(List.of(options)), 15);
        pipeline.setCatalogFill(true);
        return pipeline.run(in, s -> { }, ids());
    }

    static PlanningInput withInterests(PlanningInput in, Interest... interests) {
        return new PlanningInput(in.tripId(), in.destinations(), in.startDate(), in.endDate(), in.timezone(),
                in.budgetVnd(), in.departureTime(), in.returnTime(), in.createdAt(), in.createdAtLocal(),
                in.travelerCountUsed(), in.isTravelerCountAssumed(), List.of(interests), in.usePopularPlaces(),
                in.transportMode());
    }

    static OptionChoice twoDays(DayChoice first, DayChoice second) {
        return new OptionChoice(List.of(first, second));
    }

    @Test
    void noExtra_nearestUnusedPlacesFillGapThenDayEnd() {
        PipelineResult r = run(ONE_DAY, option(of("0201"), of("0204"), of()));

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(day(o)).containsExactly("0201 08:00-08:45", "0202 09:00-10:00", "0204 12:00-13:30",
                    "0206 13:45-15:45");
            assertThat(new PlanValidator().validate(ONE_DAY.toFrame(), o.plan()).violations()).isEmpty();
        });
    }

    @Test
    void placeMatchingInterestComesBeforeNearerPlace() {
        PipelineResult r = run(withInterests(ONE_DAY, Interest.ENTERTAINMENT), option(of("0201"), of("0204"), of()));

        assertThat(day(r.options().get(0))).containsExactly("0201 08:00-08:45", "0205 09:00-10:00",
                "0204 12:00-13:30", "0202 13:45-14:45");
    }

    @Test
    void aiExtraUsedBeforeCatalog() {
        // Danh mục xếp 04 (văn hoá) đầu tiên, nhưng 06 do AI đề xuất được dùng trước.
        PipelineResult r = run(withInterests(ONE_DAY, Interest.CULTURE_HISTORY),
                option(of("0201"), of("0205"), of("0206")));

        assertThat(day(r.options().get(0))).startsWith("0201 08:00-08:45", "0206 09:00-11:00", "0205 12:00-13:00");
    }

    @Test
    void atMostTwoInsertedPerDay_countingAiExtras() {
        PipelineResult r = run(ONE_DAY, option(of("0201"), of("0204"), of("0202")));

        assertThat(day(r.options().get(0))).containsExactly("0201 08:00-08:45", "0202 09:00-10:00",
                "0204 12:00-13:30", "0206 13:45-15:45");
    }

    @Test
    void repeatWithoutExtra_replacedFromCatalog() {
        PlanningInput in = input(9_000_000L, 2, DA_NANG);
        PipelineResult r = run(in, twoDays(
                new DayChoice(1, of("0201", "0202"), of("0204"), of(), of()),
                new DayChoice(2, of("0201"), of(), of(), of())));

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(o.plan().days()).flatExtracting(d -> d.activities()).extracting(a -> a.place().id())
                    .doesNotHaveDuplicates();
            assertThat(o.plan().days().get(1).activities().get(0).place().id()).isEqualTo(place("0206"));
            assertThat(new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty();
        });
    }

    /** TASK-139 AC-T139-6. */
    @Test
    void placeReusingMoreThanHalf_skippedForNextOne_unlessNotEnoughPlaces() {
        // {01, 04, 05, 12, 13} và {02, 04, 05, 11}: thêm 02 (gần nhất) thì chung 3 trong 4 địa điểm.
        OptionChoice[] options = {
                twoDays(new DayChoice(1, of("0201"), of("0204"), of(), of()),
                        new DayChoice(2, of("0205", "0212"), of("0213"), of(), of())),
                twoDays(new DayChoice(1, of("0202"), of("0204", "0205"), of(), of()),
                        new DayChoice(2, of("0211"), of(), of(), of()))};

        // 11 địa điểm: đủ để làm khác cho 2 ngày; 10 thì không.
        assertThat(firstDayFrom0201(run(placeServicePlus(6), input(9_000_000L, 2, DA_NANG), options)))
                .startsWith("0201 08:00-08:45", "0214 09:00-10:00", "0204 12:00-13:30");
        assertThat(firstDayFrom0201(run(placeServicePlus(5), input(9_000_000L, 2, DA_NANG), options)))
                .startsWith("0201 08:00-08:45", "0202 09:00-10:00", "0204 12:00-13:30");
    }

    private static List<String> firstDayFrom0201(PipelineResult r) {
        return r.options().stream().map(PlanPipelineGapTest::day).filter(d -> d.get(0).startsWith("0201 "))
                .findFirst().orElseThrow();
    }

    @Test
    void retainedPlaceNotAddedAgain_otherDestinationAndUnknownDurationNeverUsed() {
        PipelineResult r = run(ONE_DAY.withRetained(List.of(retained(1, "0202", "15:00", "16:00", true, false))),
                option(of("0201"), of("0204"), of()));

        GeneratedOption o = r.options().get(0);
        assertThat(day(o)).filteredOn(a -> a.startsWith("0202 ")).containsExactly("0202 15:00-16:00");
        assertThat(day(o)).allMatch(a -> a.startsWith("02")).noneMatch(a -> a.startsWith("0203 "));
    }

    @Test
    void sameInput_sameResult() {
        assertThat(run(ONE_DAY, option(of("0201"), of("0204"), of())))
                .isEqualTo(run(ONE_DAY, option(of("0201"), of("0204"), of())));
    }

    @Test
    void switchedOff_onlyAiPlaces() {
        PipelineResult r = PlanPipelineGapTest.run(ONE_DAY, option(of("0201"), of("0204"), of()));

        assertThat(day(r.options().get(0))).containsExactly("0201 08:00-08:45", "0204 12:00-13:30");
    }
}
