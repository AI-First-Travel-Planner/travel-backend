package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-039 §10 TC-6 — pipeline giữ buổi AI đề xuất tới bộ xếp giờ (FR-T039-1). */
class PlanPipelineSlotTest {

    @Test
    void tc6_eveningChoice_scheduledFrom1700() {
        // …0202 chưa biết giờ mở cửa ⇒ chỉ bị giới hạn bởi khung ngày 08:00–21:00 và mốc buổi.
        DayChoice day = new DayChoice(1, List.of(place("0201")), List.of(), List.of(place("0202")));
        PlannerResponse response = new PlannerResponse(List.of(new OptionChoice(List.of(day))));

        PipelineResult r = new PlanPipeline(placeService(), req -> response, 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(r.options()).singleElement().satisfies(o -> {
            List<Activity> acts = o.plan().days().get(0).activities();
            assertThat(acts).filteredOn(a -> a.place().id().equals(place("0201"))).singleElement()
                    .satisfies(a -> assertThat(a.startTime()).isEqualTo(LocalTime.of(8, 0)));
            assertThat(acts).filteredOn(a -> a.place().id().equals(place("0202"))).singleElement()
                    .satisfies(a -> assertThat(a.startTime()).isAfterOrEqualTo(LocalTime.of(17, 0)));
        });
    }

    @Test
    void tc6_afternoonChoice_scheduledFrom1200() {
        DayChoice day = new DayChoice(1, List.of(place("0201")), List.of(place("0204")), List.of());
        PlannerResponse response = new PlannerResponse(List.of(new OptionChoice(List.of(day))));

        PipelineResult r = new PlanPipeline(placeService(), req -> response, 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(r.options()).singleElement().satisfies(o -> assertThat(o.plan().days().get(0).activities())
                .filteredOn(a -> a.place().id().equals(place("0204"))).singleElement()
                .satisfies(a -> assertThat(a.startTime()).isEqualTo(LocalTime.of(12, 0))));
    }
}
