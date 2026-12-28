package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.routing.application.RoutingFakes;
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
import static com.aitravelplanner.planner.application.PlanPipelineGapTest.run;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-104 §10 TC-10 → TC-13 — lấp cuối ngày qua pipeline (AC-BE-23.11). Chuyến 1 ngày Đà Nẵng: …01 08:00–08:45, …02
 * 09:00–10:00, …04 12:00–13:30 ⇒ không có khoảng trống giữa ngày từ 120 phút, cuối ngày trống từ 13:30.
 */
class PlanPipelineDayEndTest {

    @Test
    void dayEndsEarly_extraInsertedAfterLastActivity_valid() {
        PipelineResult r = run(ONE_DAY, option(of("0201", "0202"), of("0204"), of("0206")));

        assertThat(day(r, "0201")).containsExactly("0201 08:00-08:45", "0202 09:00-10:00", "0204 12:00-13:30",
                "0206 13:45-15:45");
        assertThat(r.options()).allSatisfy(o ->
                assertThat(new PlanValidator().validate(ONE_DAY.toFrame(), o.plan()).violations()).isEmpty());
    }

    @Test
    void tc10_insertWouldLeaveTwoDifferences_notInserted() {
        // {01, 02, 04} và {01, 02, 06, 05} khác nhau 3 địa điểm; chèn 06 ⇒ còn 2.
        PipelineResult r = run(ONE_DAY, option(of("0201", "0202"), of("0204"), of("0206")),
                option(of("0201", "0202"), of("0206", "0205"), List.of()));

        assertThat(r.options()).hasSize(2);
        assertThat(r.options()).anySatisfy(o -> assertThat(day(o)).containsExactly("0201 08:00-08:45",
                "0202 09:00-10:00", "0204 12:00-13:30"));
    }

    @Test
    void tc11_retainedActivityIsLast_keepsTimeAndFlags_extraInsertedAfter() {
        PlanningInput in = ONE_DAY.withRetained(List.of(retained(1, "0202", "13:00", "14:30", true, false)));
        PipelineResult r = run(in, option(of("0201", "0206"), List.of(), of("0204")));

        assertThat(day(r, "0201")).containsExactly("0201 08:00-08:45", "0206 09:00-11:00", "0202 13:00-14:30",
                "0204 14:45-16:15");
        List<Activity> acts = r.options().get(0).plan().days().get(0).activities();
        assertThat(acts).filteredOn(Activity::pinned).singleElement()
                .satisfies(a -> assertThat(a.place().id()).isEqualTo(place("0202")));
    }

    @Test
    void tc12_oneExtraFitsBothGapAndDayEnd_goesToGap() {
        PipelineResult r = run(ONE_DAY, option(of("0201"), of("0204"), of("0202")));

        assertThat(day(r, "0201")).containsExactly("0201 08:00-08:45", "0202 09:00-10:00", "0204 12:00-13:30");
    }

    @Test
    void midDayFillOfEveryOptionRunsBeforeAnyDayEndFill() {
        // Cả hai phương án cùng muốn 05. Nếu phương án 1 lấp cuối ngày trước thì phương án 2 mất địa điểm giữa ngày vì
        // hai phương án giống nhau hơn. Ngày 2 (4 và 3 nơi) để hai phương án đủ nơi cho nhịp dày và vừa. 11 địa
        // điểm: đủ để làm khác cho 2 ngày (TASK-139 §6.2).
        PlannerModel ai = req -> new PlannerResponse(List.of(
                new OptionChoice(List.of(new DayChoice(1, of("0201", "0202"), of("0204"), List.of(), of("0205")),
                        new DayChoice(2, of("0211", "0212"), of("0213", "0214"), List.of(), List.of()))),
                new OptionChoice(List.of(new DayChoice(1, of("0202"), of("0204"), List.of(), of("0205")),
                        new DayChoice(2, of("0211", "0212"), of("0213"), List.of(), List.of())))));
        PipelineResult r = new PlanPipeline(placeServicePlus(6), ai, 15)
                .run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());

        assertThat(day(r, "0202")).containsExactly("0202 08:00-09:00", "0205 09:15-10:15", "0204 12:00-13:30");
        assertThat(day(r, "0201")).hasSize(3);
    }

    @Test
    void tc13_realRouteLongerThanEstimate_nextExtraInserted() {
        RoutingFakes.CountingProvider provider = new RoutingFakes.CountingProvider(
                p -> RouteResult.available(1_600, 2_000, "poly")); // × 1,5 giờ nội thành = 40 phút
        PlannerModel ai = req -> new PlannerResponse(List.of(
                option(of("0201", "0205"), List.of(), of("0206", "0204"))));
        PlanningInput in = ONE_DAY.withRetained(List.of(retained(1, "0202", "12:00", "14:45", true, false)));

        PipelineResult r = new PlanPipeline(placeService(), ai, RoutingFakes.service(provider), 15)
                .run(in, s -> { }, ids());

        // 06 (120 phút) đóng cửa 17:00: ước lượng vừa, tuyến thật 15:25–17:25 không vừa; 04 (90 phút) vừa.
        assertThat(day(r.options().get(0))).endsWith("0202 12:00-14:45", "0204 15:25-16:55");
    }
}
