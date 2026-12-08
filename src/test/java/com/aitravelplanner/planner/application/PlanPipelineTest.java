package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.MockPlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerModelException;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.ai.PlannerModel.Retained;
import com.aitravelplanner.planner.application.PlanGenerationException.Failure;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.application.PlanPipeline.RejectReason;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.PlanStage;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.planner.domain.ScheduledPlan;
import com.aitravelplanner.costing.domain.CostEstimate;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.HOI_AN;
import static com.aitravelplanner.planner.application.PipelineFixtures.TUESDAY;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** TASK-011 · FR-T011-4, FR-T011-5 · AC-T011-8, 11, 12, 13. */
class PlanPipelineTest {

    static final int BUFFER = 15;

    static PlanPipeline pipeline(PlannerModel model) {
        return new PlanPipeline(placeService(), model, BUFFER);
    }

    static PlannerResponse oneOption(DayChoice... days) {
        return new PlannerResponse(List.of(new OptionChoice(List.of(days))));
    }

    static DayChoice day(int index, List<UUID> morning, List<UUID> afternoon) {
        return new DayChoice(index, morning, afternoon, List.of());
    }

    @Test
    void defaultMock_threeRankedValidOptions_stagesInOrder() {
        List<PlanStage> stages = new ArrayList<>();

        PipelineResult r = pipeline(new MockPlannerModel()).run(input(9_000_000L, 2, DA_NANG), stages::add, ids());

        assertThat(stages).containsExactly(PlanStage.ANALYZING_REQUEST, PlanStage.LOADING_PLACE_DATA,
                PlanStage.GENERATING_CANDIDATES, PlanStage.VALIDATING_AND_COSTING);
        assertThat(r.options()).hasSize(3);
        assertThat(r.options()).extracting(GeneratedOption::rank).containsExactly(1, 2, 3);
        assertThat(r.options()).allSatisfy(o -> {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            assertThat(o.plan().days()).hasSize(2);
            assertThat(o.costEstimate().isEstimate()).isTrue();
            assertThat(o.costEstimate().travelerCountUsed()).isEqualTo(2);
        });
        assertThat(PlanStage.VALIDATING_AND_COSTING.value()).isEqualTo("validating_and_costing");
    }

    @Test
    void mock1000005_exactlyTwoOptions_noDuplicates() {
        PipelineResult r = pipeline(new MockPlannerModel()).run(input(1_000_005L, 2, DA_NANG), s -> { }, ids());

        assertThat(r.options()).extracting(GeneratedOption::rank).containsExactly(1, 2);
    }

    @Test
    void mock1000002_noValidOption_failsNoOption() {
        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class,
                () -> pipeline(new MockPlannerModel()).run(input(1_000_002L, 2, DA_NANG), s -> { }, ids()));

        assertThat(e).isNotNull();
        assertThat(e.failure()).isEqualTo(Failure.NO_OPTION);
        assertThat(e.failure().code()).isEqualTo("PLANNER_NO_OPTION");
    }

    @Test
    void aiFailsTwice_aiUnavailable_noOptions() {
        PlannerModel model = mock(PlannerModel.class);
        when(model.plan(org.mockito.ArgumentMatchers.any())).thenThrow(new PlannerModelException("down"));

        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class,
                () -> pipeline(model).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids()));

        assertThat(e.failure()).isEqualTo(Failure.AI_UNAVAILABLE);
        assertThat(e.failure().code()).isEqualTo("PLANNER_AI_UNAVAILABLE");
        org.mockito.Mockito.verify(model, org.mockito.Mockito.times(2)).plan(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void mock1000001_aiUnavailable() {
        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class,
                () -> pipeline(new MockPlannerModel()).run(input(1_000_001L, 2, DA_NANG), s -> { }, ids()));

        assertThat(e.failure()).isEqualTo(Failure.AI_UNAVAILABLE);
    }

    @Test
    void aiFailsOnce_thenSucceeds_continues() {
        MockPlannerModel real = new MockPlannerModel();
        AtomicInteger calls = new AtomicInteger();
        PlannerModel flaky = req -> {
            if (calls.incrementAndGet() == 1) {
                throw new PlannerModelException("timeout");
            }
            return real.plan(req);
        };

        PipelineResult r = pipeline(flaky).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());

        assertThat(calls).hasValue(2);
        assertThat(r.options()).isNotEmpty();
    }

    /** BUG-008: nhà cung cấp quá tải (5xx, lỗi mạng) ⇒ chờ trước lần thử lại, không gọi lại ngay. */
    @Test
    void modelError_waitsBeforeRetry() {
        MockPlannerModel real = new MockPlannerModel();
        List<String> events = new ArrayList<>();
        PlannerModel flaky = req -> {
            events.add("call");
            if (events.size() == 1) {
                throw new PlannerModelException("http 503 UNAVAILABLE");
            }
            return real.plan(req);
        };
        PlanPipeline p = new PlanPipeline(placeService(), flaky, BUFFER, 2_000L, ms -> events.add("sleep " + ms));

        PipelineResult r = p.run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());

        assertThat(events).containsExactly("call", "sleep 2000", "call");
        assertThat(r.options()).isNotEmpty();
    }

    /** BUG-008: sai schema không phải quá tải ⇒ thử lại ngay; lỗi không thử lại được ⇒ không chờ. */
    @Test
    void wrongSchemaOrNonRetryable_noWait() {
        List<Long> sleeps = new ArrayList<>();
        PlannerModel wrongSchema = req -> new PlannerResponse(List.of());
        catchThrowableOfType(PlanGenerationException.class,
                () -> new PlanPipeline(placeService(), wrongSchema, BUFFER, 2_000L, sleeps::add)
                        .run(input(9_000_000L, 2, DA_NANG), s -> { }, ids()));
        PlannerModel blocked = req -> {
            throw new PlannerModelException("http 400 INVALID_ARGUMENT", false);
        };
        catchThrowableOfType(PlanGenerationException.class,
                () -> new PlanPipeline(placeService(), blocked, BUFFER, 2_000L, sleeps::add)
                        .run(input(9_000_000L, 2, DA_NANG), s -> { }, ids()));

        assertThat(sleeps).isEmpty();
    }

    @Test
    void wrongSchemaTwice_aiUnavailable() {
        // Sai số ngày (1 ngày cho chuyến 2 ngày) là sai schema.
        PlannerModel model = req -> oneOption(day(1, List.of(place("0201")), List.of()));

        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class,
                () -> pipeline(model).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids()));

        assertThat(e.failure()).isEqualTo(Failure.AI_UNAVAILABLE);
    }

    @Test
    void destinationWithoutAttractions_placeDataUnavailable_aiNotCalled() {
        UUID unknownDestination = UUID.fromString("01900000-0000-7000-8000-000000000099");
        PlannerModel model = mock(PlannerModel.class);

        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class,
                () -> pipeline(model).run(input(9_000_000L, 2, DA_NANG, unknownDestination), s -> { }, ids()));

        assertThat(e.failure()).isEqualTo(Failure.PLACE_DATA_UNAVAILABLE);
        assertThat(e.failure().code()).isEqualTo("PLANNER_PLACE_DATA_UNAVAILABLE");
        org.mockito.Mockito.verifyNoInteractions(model);
    }

    @Test
    void placeOfOtherDestinationOrNotAttraction_rejectedWithReason() {
        // Chuyến Đà Nẵng → Hội An 3 ngày: …0301 là ứng viên của chuyến đi nhưng thuộc Hội An, AI đặt vào ngày 1 (Đà Nẵng).
        PlannerModel model = req -> oneOption(
                day(1, List.of(place("0201"), place("0301"), place("0207")), List.of()),
                day(2, List.of(place("0205")), List.of()),
                day(3, List.of(place("0302")), List.of()));

        PipelineResult r = pipeline(model).run(input(9_000_000L, 3, DA_NANG, HOI_AN), s -> { }, ids());

        assertThat(r.rejected()).extracting(PlanPipeline.RejectedPlace::reason)
                .containsExactly(RejectReason.WRONG_DESTINATION, RejectReason.NOT_ATTRACTION);
        assertThat(r.rejected()).extracting(PlanPipeline.RejectedPlace::dayIndex).containsExactly(1, 1);
        assertThat(r.options().get(0).plan().days().get(0).activities())
                .extracting(a -> a.place().id()).containsExactly(place("0201"));
    }

    @Test
    void twoDestinationsThreeDays_lastDayIsIntercityTravelDay() {
        PipelineResult r = pipeline(new MockPlannerModel())
                .run(input(9_000_000L, 3, DA_NANG, HOI_AN), s -> { }, ids());

        assertThat(r.options()).isNotEmpty().allSatisfy(o -> {
            assertThat(o.plan().days()).extracting(d -> d.destinationId()).containsExactly(DA_NANG, DA_NANG, HOI_AN);
            assertThat(o.plan().days()).extracting(d -> d.isIntercityTravelDay()).containsExactly(false, false, true);
        });
    }

    @Test
    void requestSentToAi_containsOnlyCandidatesOfTripDestinations_andDayDestinations() {
        PlannerRequest[] captured = new PlannerRequest[1];
        MockPlannerModel real = new MockPlannerModel();
        PlannerModel spy = req -> {
            captured[0] = req;
            return real.plan(req);
        };

        pipeline(spy).run(input(9_000_000L, 3, DA_NANG, HOI_AN), s -> { }, ids());

        assertThat(captured[0].candidates()).extracting(PlannerModel.Candidate::destinationId)
                .containsOnly(DA_NANG, HOI_AN);
        assertThat(captured[0].candidates()).hasSize(20);
        assertThat(captured[0].days()).extracting(PlannerModel.Day::destinationId)
                .containsExactly(DA_NANG, DA_NANG, HOI_AN);
        assertThat(captured[0].travelerCount()).isEqualTo(2);
    }

    @Test
    void costWithoutLodgingDiningAndLegPrices_isIncomplete_notZero() {
        GeneratedOption o = pipeline(new MockPlannerModel()).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids())
                .options().get(0);

        assertThat(o.costEstimate().isIncomplete()).isTrue();
        // TASK-028: lưu trú hạng 1 của mock có giá ⇒ đã tính; quán hạng 1 (…0e0210) chưa có giá ⇒ vẫn "chưa gồm".
        assertThat(o.costEstimate().notIncluded()).extracting(Enum::name)
                .contains("DINING").doesNotContain("LODGING");
    }

    // --- TASK-023 · FR-T023-2 → 6 · AC-T023-2, 5, 7, 9 ---

    static PlanningInput withRetained(PlanningInput in, RetainedActivity... retained) {
        return in.withRetained(List.of(retained));
    }

    static long tickets(GeneratedOption o) {
        return o.costEstimate().categories().stream()
                .filter(c -> c.category() == CostEstimate.CostCategory.ATTRACTION_TICKETS)
                .findFirst().orElseThrow().amountVnd();
    }

    @Test
    void retained_inEveryOption_unchangedWithFlags_newIds() {
        RetainedActivity pinned = retained(1, "0201", "14:00", "14:45", true, false);
        RetainedActivity edited = retained(2, "0205", "09:00", "10:00", false, true);

        PipelineResult r = pipeline(new MockPlannerModel())
                .run(withRetained(input(9_000_000L, 2, DA_NANG), pinned, edited), s -> { }, ids());

        assertThat(r.options()).isNotEmpty().allSatisfy(o -> {
            List<ScheduledPlan.Activity> all = o.plan().days().stream().flatMap(d -> d.activities().stream()).toList();
            assertThat(all).filteredOn(a -> pinned.matches(a)).hasSize(1);
            assertThat(all).filteredOn(a -> edited.matches(a)).hasSize(1);
            assertThat(all).filteredOn(a -> a.pinned() || a.manuallyEdited()).hasSize(2);
            assertThat(o.plan().days().get(0).activities()).anyMatch(pinned::matches);
            assertThat(o.plan().days().get(1).activities()).anyMatch(edited::matches);
        });
        assertThat(r.options()).flatExtracting(o -> o.plan().days()).flatExtracting(ScheduledPlan.Day::activities)
                .extracting(ScheduledPlan.Activity::id).doesNotHaveDuplicates();
    }

    @Test
    void aiPicksRetainedPlace_rejectedAsDuplicate_onAnyDay() {
        RetainedActivity pinned = retained(1, "0201", "14:00", "14:45", true, false);
        PlannerModel model = req -> oneOption(
                day(1, List.of(place("0201"), place("0205")), List.of()),
                day(2, List.of(place("0201"), place("0204")), List.of()));

        PipelineResult r = pipeline(model).run(withRetained(input(9_000_000L, 2, DA_NANG), pinned), s -> { }, ids());

        assertThat(r.rejected()).extracting(PlanPipeline.RejectedPlace::reason)
                .containsExactly(RejectReason.DUPLICATE_RETAINED, RejectReason.DUPLICATE_RETAINED);
        assertThat(r.rejected()).extracting(PlanPipeline.RejectedPlace::dayIndex).containsExactly(1, 2);
        ScheduledPlan plan = r.options().get(0).plan();
        assertThat(plan.days().get(0).activities()).extracting(a -> a.place().id())
                .containsExactly(place("0205"), place("0201"));
        assertThat(plan.days().get(1).activities()).extracting(a -> a.place().id()).containsExactly(place("0204"));
    }

    @Test
    void cost_includesTicketOfRetainedActivity() {
        RetainedActivity pinned = retained(1, "0206", "14:00", "16:00", true, false);
        PlannerModel withRetained = req -> oneOption(day(1, List.of(place("0205")), List.of()),
                day(2, List.of(place("0204")), List.of()));
        PlannerModel allByAi = req -> oneOption(day(1, List.of(place("0206"), place("0205")), List.of()),
                day(2, List.of(place("0204")), List.of()));

        GeneratedOption a = pipeline(withRetained)
                .run(withRetained(input(9_000_000L, 2, DA_NANG), pinned), s -> { }, ids()).options().get(0);
        GeneratedOption b = pipeline(allByAi).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids()).options().get(0);

        assertThat(tickets(a)).isPositive().isEqualTo(tickets(b));
    }

    @Test
    void retainedOutsideTripDates_noOption_aiNotCalled() {
        PlannerModel model = mock(PlannerModel.class);

        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class, () -> pipeline(model)
                .run(withRetained(input(9_000_000L, 2, DA_NANG), retained(3, "0201", "09:00", "09:45", true, false)),
                        s -> { }, ids()));

        assertThat(e.failure()).isEqualTo(Failure.NO_OPTION);
        org.mockito.Mockito.verifyNoInteractions(model);
    }

    @Test
    void retainedPlaceNotInTripData_noOption_aiNotCalled() {
        PlannerModel model = mock(PlannerModel.class);
        // …0301 thuộc Hội An, chuyến đi chỉ còn Đà Nẵng.
        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class, () -> pipeline(model)
                .run(withRetained(input(9_000_000L, 2, DA_NANG), retained(1, "0301", "09:00", "09:45", true, false)),
                        s -> { }, ids()));

        assertThat(e.failure()).isEqualTo(Failure.NO_OPTION);
        org.mockito.Mockito.verifyNoInteractions(model);
    }

    @Test
    void noSplitSatisfiesRetained_noOption_aiNotCalled() {
        PlannerModel model = mock(PlannerModel.class);
        // Thứ tự [Hội An, Đà Nẵng], 3 ngày: Đà Nẵng ở ngày 1 ⇒ Hội An không còn ngày nào đứng trước.
        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class, () -> pipeline(model)
                .run(withRetained(input(9_000_000L, 3, HOI_AN, DA_NANG), retained(1, "0201", "09:00", "09:45", true,
                        false)), s -> { }, ids()));

        assertThat(e.failure()).isEqualTo(Failure.NO_OPTION);
        org.mockito.Mockito.verifyNoInteractions(model);
    }

    @Test
    void newDestinationOrder_retainedDayKeepsItsDestination() {
        // Thứ tự mới [Hội An, Đà Nẵng], 3 ngày; hoạt động Đà Nẵng ở ngày 2 ⇒ ngày 1 Hội An, ngày 2–3 Đà Nẵng.
        PipelineResult r = pipeline(new MockPlannerModel()).run(withRetained(input(9_000_000L, 3, HOI_AN, DA_NANG),
                retained(2, "0201", "14:00", "14:45", true, false)), s -> { }, ids());

        assertThat(r.options()).isNotEmpty().allSatisfy(o -> assertThat(o.plan().days())
                .extracting(ScheduledPlan.Day::destinationId).containsExactly(HOI_AN, DA_NANG, DA_NANG));
    }

    @Test
    void noRetained_behavesAsInitial() {
        PipelineResult plain = pipeline(new MockPlannerModel()).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());
        PipelineResult empty = pipeline(new MockPlannerModel())
                .run(withRetained(input(9_000_000L, 2, DA_NANG)), s -> { }, ids());

        assertThat(empty.options()).extracting(o -> o.plan()).isEqualTo(plain.options().stream().map(o -> o.plan())
                .toList());
    }

    @Test
    void optionsIdenticalAfterDroppingRetainedDuplicates_keptOnce() {
        // Review: hai phương án AI khác nhau chỉ ở địa điểm trùng hoạt động giữ lại ⇒ sau khi lọc giống hệt ⇒ giữ một
        // (BRULE-ATP-10).
        RetainedActivity pinned = retained(1, "0201", "14:00", "14:45", true, false);
        PlannerModel model = req -> new PlannerResponse(List.of(
                new OptionChoice(List.of(day(1, List.of(place("0201"), place("0205")), List.of()),
                        day(2, List.of(place("0204")), List.of()))),
                new OptionChoice(List.of(day(1, List.of(place("0205")), List.of()),
                        day(2, List.of(place("0204")), List.of())))));

        PipelineResult r = pipeline(model).run(withRetained(input(9_000_000L, 2, DA_NANG), pinned), s -> { }, ids());

        assertThat(r.options()).hasSize(1);
    }

    /** Model ghi lại request gửi AI rồi trả như mock. */
    static PlannerModel capturing(List<PlannerRequest> seen) {
        MockPlannerModel real = new MockPlannerModel();
        return req -> {
            seen.add(req);
            return real.plan(req);
        };
    }

    // TASK-024 TC-1
    @Test
    void requestSentToAi_carriesRetained_byDayThenStart() {
        List<PlannerRequest> seen = new ArrayList<>();

        pipeline(capturing(seen)).run(withRetained(input(9_000_000L, 3, DA_NANG),
                retained(3, "0204", "09:00", "10:30", false, true),
                retained(2, "0201", "10:00", "11:00", true, false)), s -> { }, ids());

        assertThat(seen).hasSize(1);
        assertThat(seen.get(0).retained()).containsExactly(
                new Retained(2, TUESDAY.plusDays(1), place("0201"), LocalTime.of(10, 0), LocalTime.of(11, 0)),
                new Retained(3, TUESDAY.plusDays(2), place("0204"), LocalTime.of(9, 0), LocalTime.of(10, 30)));
    }

    // TASK-024 TC-2
    @Test
    void requestSentToAi_retainedDayIndexFollowsNewSplit() {
        List<PlannerRequest> seen = new ArrayList<>();

        pipeline(capturing(seen)).run(withRetained(input(9_000_000L, 3, HOI_AN, DA_NANG),
                retained(2, "0201", "14:00", "14:45", true, false)), s -> { }, ids());

        Retained r = seen.get(0).retained().get(0);
        assertThat(r.dayIndex()).isEqualTo(2);
        assertThat(r.date()).isEqualTo(TUESDAY.plusDays(1));
        assertThat(seen.get(0).days().get(r.dayIndex() - 1).destinationId()).isEqualTo(DA_NANG);
    }

    // TASK-024 TC-3
    @Test
    void requestSentToAi_noRetained_emptyList() {
        List<PlannerRequest> seen = new ArrayList<>();

        pipeline(capturing(seen)).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());

        assertThat(seen.get(0).retained()).isEmpty();
    }
}
