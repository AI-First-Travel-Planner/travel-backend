package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static com.aitravelplanner.planner.application.PlanPipelineGapTest.of;
import static com.aitravelplanner.planner.application.PlanPipelineGapTest.run;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * BUG-012 — AI chọn lại địa điểm đã có ở ngày trước: bỏ lần lặp, thay bằng địa điểm dự phòng nếu vừa, và không làm mất
 * phương án nào. Chuyến 2 ngày Đà Nẵng; 01 45 phút, 02 và 05 60 phút, 04 90 phút, 06 120 phút (đóng cửa 17:00).
 */
class PlanPipelineRepeatTest {

    static final PlanningInput TWO_DAYS = input(9_000_000L, 2, DA_NANG);

    static DayChoice day(int index, List<UUID> morning, List<UUID> afternoon, List<UUID> evening, List<UUID> extra) {
        return new DayChoice(index, morning, afternoon, evening, extra);
    }

    static OptionChoice option(DayChoice... days) {
        return new OptionChoice(List.of(days));
    }

    static List<String> acts(GeneratedOption o, int dayIndex) {
        return o.plan().days().get(dayIndex - 1).activities().stream()
                .map(a -> a.place().id().toString().substring(32) + " " + a.startTime() + "-" + a.endTime()).toList();
    }

    @Test
    void repeatOnLaterDay_replacedByExtraInSameSlot() {
        PipelineResult r = run(TWO_DAYS, option(
                day(1, of("0201", "0202"), of("0204"), of(), of()),
                day(2, of("0201"), of("0205"), of(), of("0206"))));

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(acts(o, 1)).containsExactly("0201 08:00-08:45", "0202 09:00-10:00", "0204 12:00-13:30");
            assertThat(acts(o, 2)).containsExactly("0206 08:00-10:00", "0205 12:00-13:00");
            assertThat(new PlanValidator().validate(TWO_DAYS.toFrame(), o.plan()).violations()).isEmpty();
        });
    }

    @Test
    void repeatOnLaterDay_noExtra_dropped() {
        PipelineResult r = run(TWO_DAYS, option(
                day(1, of("0201", "0202"), of("0204"), of(), of()),
                day(2, of("0201"), of("0205"), of(), of())));

        assertThat(r.options()).singleElement()
                .satisfies(o -> assertThat(acts(o, 2)).containsExactly("0205 12:00-13:00"));
    }

    @Test
    void repeatIsOnlyActivityOfDay_noExtra_keptSoOptionSurvives() {
        PipelineResult r = run(TWO_DAYS, option(
                day(1, of("0201", "0202"), of("0204"), of(), of()),
                day(2, of("0201"), of(), of(), of())));

        assertThat(r.options()).singleElement()
                .satisfies(o -> assertThat(acts(o, 2)).containsExactly("0201 08:00-08:45"));
    }

    @Test
    void droppingWouldEqualAnotherOption_keptSoBothOptionsSurvive() {
        PipelineResult r = run(TWO_DAYS,
                option(day(1, of("0201", "0202"), of(), of(), of()), day(2, of("0202"), of("0204"), of(), of())),
                option(day(1, of("0201", "0202"), of(), of(), of()), day(2, of(), of("0204"), of(), of())));

        assertThat(r.options()).hasSize(2);
        assertThat(r.options()).anySatisfy(o -> assertThat(acts(o, 2))
                .containsExactly("0202 08:00-09:00", "0204 12:00-13:30"));
    }

    @Test
    void firstChoiceCouldNotBeScheduled_laterDayKeepsPlace() {
        // 06 đóng cửa 17:00 nên không xếp được buổi tối ngày 1 ⇒ ngày 2 không phải lặp.
        PipelineResult r = run(TWO_DAYS, option(
                day(1, of("0201"), of(), of("0206"), of()),
                day(2, of("0206"), of("0204"), of(), of())));

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(acts(o, 1)).containsExactly("0201 08:00-08:45");
            assertThat(acts(o, 2)).containsExactly("0206 08:00-10:00", "0204 12:00-13:30");
        });
    }

    @Test
    void samePlaceTwiceInOneDay_onlyFirstKept() {
        PipelineResult r = run(TWO_DAYS, option(
                day(1, of("0201", "0202"), of("0201"), of(), of()),
                day(2, of("0205"), of("0204"), of(), of())));

        assertThat(r.options()).singleElement()
                .satisfies(o -> assertThat(acts(o, 1)).containsExactly("0201 08:00-08:45", "0202 09:00-10:00"));
    }

    @Test
    void extraMakesOptionsTooSimilar_notUsedAsReplacement() {
        // {01, 02, 04} và {02, 04, 05} khác nhau 2 địa điểm; thêm 05 thì giống hơn nữa.
        PipelineResult r = run(TWO_DAYS,
                option(day(1, of("0201", "0202"), of(), of(), of()), day(2, of("0201"), of("0204"), of(), of("0205"))),
                option(day(1, of("0205", "0202"), of(), of(), of()), day(2, of(), of("0204"), of(), of())));

        assertThat(r.options()).hasSize(2);
        assertThat(r.options()).filteredOn(o -> acts(o, 1).contains("0201 08:00-08:45")).singleElement()
                .satisfies(o -> assertThat(acts(o, 2)).containsExactly("0204 12:00-13:30"));
    }

    @Test
    void retainedActivityUntouched_repeatDropped() {
        PlanningInput in = TWO_DAYS.withRetained(List.of(retained(2, "0205", "15:00", "16:00", true, false)));
        PipelineResult r = run(in, option(
                day(1, of("0201"), of("0204"), of(), of()),
                day(2, of("0201"), of(), of(), of())));

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(acts(o, 2)).containsExactly("0205 15:00-16:00");
            assertThat(o.plan().days().get(1).activities()).allMatch(Activity::pinned);
        });
    }
}
