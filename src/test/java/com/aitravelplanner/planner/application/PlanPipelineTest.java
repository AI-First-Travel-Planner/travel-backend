package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.MockPlannerModel;
import com.aitravelplanner.common.domain.Interest;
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
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.planner.domain.PlanStage;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.planner.domain.ScheduledPlan;
import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.routing.application.RoutingFakes;
import com.aitravelplanner.trip.application.DestinationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalTime;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.HOI_AN;
import static com.aitravelplanner.planner.application.PipelineFixtures.TUESDAY;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.ownPlace;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static com.aitravelplanner.planner.application.PipelineFixtures.retainedOwn;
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

        PipelineResult r = pipeline(new MockPlannerModel()).run(input(9_000_000L, 1, DA_NANG), stages::add, ids());

        assertThat(stages).containsExactly(PlanStage.ANALYZING_REQUEST, PlanStage.LOADING_PLACE_DATA,
                PlanStage.GENERATING_CANDIDATES, PlanStage.VALIDATING_AND_COSTING);
        assertThat(r.options()).hasSize(3);
        assertThat(r.options()).extracting(GeneratedOption::rank).containsExactly(1, 2, 3);
        assertThat(r.options()).allSatisfy(o -> {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            assertThat(o.plan().days()).hasSize(1);
            assertThat(o.costEstimate().isEstimate()).isTrue();
            assertThat(o.costEstimate().travelerCountUsed()).isEqualTo(2);
        });
        assertThat(PlanStage.VALIDATING_AND_COSTING.value()).isEqualTo("validating_and_costing");
    }

    /** Như {@code place}, có giá vé mỗi người. */
    static Place priced(Place place, long ticketVnd) {
        return new Place(place.id(), place.destinationId(), place.type(), place.name(), place.coordinates(),
                place.interestTags(), place.dishes(), place.openingHours(), place.visitDuration(),
                new Place.PlacePrice(ticketVnd, Place.DataStatus.KNOWN, Place.PriceUnit.PER_PERSON, true, "thử",
                        PipelineFixtures.NOW),
                place.rating(), place.ratingCount(), place.providerUrl(), place.source(), place.updatedAt());
    }

    /**
     * Chuyến 1 ngày, 2 khách; phương án thứ i lấy {@code counts[i]} nơi riêng, tổng tiền vé là {@code tickets[i]}. Không
     * có nơi ở, quán ăn nên tổng chi phí là tiền vé cộng dự phòng 10%, làm tròn lên bội 1.000 đồng.
     */
    static PipelineResult runPriced(long budget, int[] counts, long[] tickets) {
        List<Place> places = new ArrayList<>();
        List<OptionChoice> options = new ArrayList<>();
        for (int i = 0; i < counts.length; i++) {
            List<UUID> ids = new ArrayList<>();
            for (int k = 0; k < counts[i]; k++) {
                UUID id = place("02" + (11 + places.size()));
                places.add(priced(PlanPipelinePaceTest.attraction(id, 16.04 + 0.002 * places.size(), 108.20, 60,
                        List.of()), tickets[i] / 2 / counts[i]));
                ids.add(id);
            }
            int split = Math.min(2, ids.size());
            options.add(new OptionChoice(List.of(day(1, ids.subList(0, split), ids.subList(split, ids.size())))));
        }
        PlaceService service = new PlaceService(d -> places, mock(DestinationService.class));
        return new PlanPipeline(service, req -> new PlannerResponse(options), BUFFER)
                .run(input(budget, 1, DA_NANG), s -> { }, ids());
    }

    /** TASK-140 TC-01 · AC-T140-1, 4: phương án dày đứng đầu dù vượt ngân sách, vẫn báo đúng số tiền vượt. */
    @Test
    void task140_tc01_packedOverBudget_stillRankOne_overBudgetReported() {
        PipelineResult r = runPriced(10_000_000L, new int[] {2, 4}, new long[] {6_363_000L, 9_545_000L});

        assertThat(r.options()).extracting(GeneratedOption::rank).containsExactly(1, 2);
        assertThat(r.options()).extracting(GeneratedOption::pace)
                .containsExactly(OptionPace.PACKED, OptionPace.RELAXED);
        assertThat(r.options()).extracting(o -> o.costEstimate().totalVnd()).containsExactly(10_500_000L, 7_000_000L);
        assertThat(r.options()).extracting(o -> o.costEstimate().isOverBudget()).containsExactly(true, false);
        assertThat(r.options()).extracting(o -> o.costEstimate().overBudgetVnd()).containsExactly(500_000L, 0L);
    }

    /** TASK-140 TC-02 · AC-T140-1: thứ tự không theo tổng chi phí. */
    @Test
    void task140_tc02_relaxedMostExpensive_ranksFollowPace() {
        PipelineResult r = runPriced(100_000_000L, new int[] {2, 3, 4},
                new long[] {30_000_000L, 12_000_000L, 8_000_000L});

        assertThat(r.options()).extracting(GeneratedOption::rank).containsExactly(1, 2, 3);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactly(OptionPace.values());
        assertThat(r.options()).extracting(o -> o.costEstimate().totalVnd())
                .containsExactly(8_800_000L, 13_200_000L, 33_000_000L);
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
        assertThat(captured[0].candidates()).hasSize(12);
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

    /** Chuyến Đà Nẵng có giờ đi, giờ về ({@code null} nếu không có) và thời điểm tạo. */
    private static PlanningInput trip(int days, String departure, String ret, LocalDateTime createdAt) {
        return new PlanningInput(PipelineFixtures.TRIP, input(9_000_000L, days, DA_NANG).destinations(), TUESDAY,
                TUESDAY.plusDays(days - 1L), "Asia/Ho_Chi_Minh", 9_000_000L,
                departure == null ? null : LocalTime.parse(departure), ret == null ? null : LocalTime.parse(ret),
                PipelineFixtures.NOW, createdAt, 2, false, List.of(), true, null);
    }

    private static final LocalDateTime CREATED_EARLIER = LocalDateTime.of(2026, 12, 1, 9, 0);

    private static PipelineResult runSpread(boolean daySpread, PlanningInput in, PlaceService places,
                                            List<PlannerRequest> seen, OptionChoice... options) {
        PlanPipeline p = new PlanPipeline(places, req -> {
            seen.add(req);
            return new PlannerResponse(List.of(options));
        }, BUFFER);
        p.setDaySpread(daySpread);
        return p.run(in, s -> { }, ids());
    }

    private static List<String> windows(boolean daySpread, PlanningInput in) {
        List<PlannerRequest> seen = new ArrayList<>();
        runSpread(daySpread, in, PlanPipelinePaceTest.fiftySpots(), seen,
                PlanPipelinePaceTest.fourPerDay(in.calendarDays(), 1));
        return seen.get(0).days().stream().map(d -> d.windowStart() + "-" + d.windowEnd()).toList();
    }

    /** TASK-162 TC-13, AC-T162-11: AI nhận phần 08:00–21:00 của khung ngày. */
    @Test
    void task162_tc13_windowSentToAi_isVisitPartOfDay() {
        assertThat(windows(true, trip(3, "13:00", "15:00", CREATED_EARLIER)))
                .containsExactly("08:00-21:00", "08:00-21:00", "08:00-15:00");
        assertThat(windows(true, trip(1, "13:00", null, CREATED_EARLIER))).containsExactly("13:00-21:00");
        assertThat(windows(true, trip(2, null, null, LocalDateTime.of(TUESDAY, LocalTime.of(20, 45)))))
                .containsExactly("null-null", "08:00-21:00");
        assertThat(windows(false, trip(3, "13:00", "15:00", CREATED_EARLIER)))
                .containsExactly("13:00-21:00", "08:00-21:00", "08:00-15:00");
    }

    /** TASK-162 TC-16, AC-T162-12. */
    @Test
    void task162_tc16_flagOff_departureStillCutsFirstDay() {
        PlanningInput in = trip(2, "13:00", null, CREATED_EARLIER);
        OptionChoice option = PlanPipelinePaceTest.fourPerDay(2, 1);

        PipelineResult off = runSpread(false, in, PlanPipelinePaceTest.fiftySpots(), new ArrayList<>(), option);

        assertThat(off).isEqualTo(new PlanPipeline(PlanPipelinePaceTest.fiftySpots(),
                req -> new PlannerResponse(List.of(option)), BUFFER).run(in, s -> { }, ids()));
        assertThat(off.options()).isNotEmpty().allSatisfy(o -> {
            assertThat(o.plan().days().get(0).activities().get(0).startTime()).isEqualTo(LocalTime.of(13, 0));
            assertThat(o.plan().days().get(1).activities().get(0).startTime()).isEqualTo(LocalTime.of(8, 0));
        });
    }

    /** AC-T162-1: chuyến từ 2 ngày, có giờ đi hay không cho cùng lịch, cùng bữa ăn, cùng chi phí. */
    @Test
    void task162_ac1_flagOn_departureOfLongerTripChangesNothing() {
        OptionChoice option = PlanPipelinePaceTest.fourPerDay(2, 1);

        PipelineResult with = runSpread(true, trip(2, "13:00", null, CREATED_EARLIER),
                PlanPipelinePaceTest.fiftySpots(), new ArrayList<>(), option);
        PipelineResult without = runSpread(true, trip(2, null, null, CREATED_EARLIER),
                PlanPipelinePaceTest.fiftySpots(), new ArrayList<>(), option);

        assertThat(with.options()).isNotEmpty().isEqualTo(without.options());
        assertThat(with.options().get(0).plan().days().get(0).activities().get(0).startTime())
                .isBefore(LocalTime.of(11, 0));
    }

    /** 50 điểm tham quan cộng 8 quán 100.000 đồng/người. */
    private static PlaceService placesWithPricedDining() {
        List<Place> all = new ArrayList<>(PlanPipelinePaceTest.fiftySpots().placesOf(DA_NANG).stream()
                .filter(p -> p.type() == Place.PlaceType.ATTRACTION).toList());
        for (int i = 1; i <= 8; i++) {
            all.add(PlanPipelineDiningTest.dining("029" + i, "Quán " + i, PlanPipelineDiningTest.coord(16.045, 108.2),
                    100_000L, null));
        }
        return new PlaceService(d -> all, mock(DestinationService.class));
    }

    /** TASK-162 TC-20, AC-T162-14. */
    @Test
    void task162_tc20_startsToday_onlyMealsLeftChosenAndPaid() {
        PlaceService places = placesWithPricedDining();
        OptionChoice option = PlanPipelinePaceTest.fourPerDay(3, 1);

        GeneratedOption today = runSpread(true, trip(3, "18:00", null, LocalDateTime.of(TUESDAY, LocalTime.of(15, 0))),
                places, new ArrayList<>(), option).options().get(0);
        GeneratedOption tomorrow = runSpread(true, trip(3, "18:00", null, CREATED_EARLIER), places, new ArrayList<>(),
                option).options().get(0);

        assertThat(today.plan().days().get(0).activities()).isNotEmpty()
                .allSatisfy(a -> assertThat(a.startTime()).isAfterOrEqualTo(LocalTime.of(15, 0)));
        assertThat(today.stayChoices().diningByDay().get(0)).extracting(c -> c.meal().value())
                .contains("dinner").doesNotContain("lunch");
        assertThat(tomorrow.stayChoices().diningByDay().get(0)).extracting(c -> c.meal().value())
                .contains("lunch", "dinner");
        // 2 người × 100.000 mỗi bữa: ngày 1 chỉ có bữa tối, hai ngày sau đủ ba bữa.
        assertThat(PlanPipelineDiningTest.diningCost(today).amountVnd()).isEqualTo(1_400_000L);
        assertThat(PlanPipelineDiningTest.diningCost(tomorrow).amountVnd()).isEqualTo(1_800_000L);
    }

    /** Tạo sau 21:00: ngày 1 không có nơi, không có bữa nào. */
    @Test
    void task162_startsToday_createdAfter2100_firstDayHasNothing() {
        GeneratedOption o = runSpread(true, trip(3, null, null, LocalDateTime.of(TUESDAY, LocalTime.of(21, 15))),
                placesWithPricedDining(), new ArrayList<>(), PlanPipelinePaceTest.fourPerDay(3, 1)).options().get(0);

        assertThat(o.plan().days().get(0).activities()).isEmpty();
        assertThat(o.stayChoices().diningByDay().get(0)).isEmpty();
        assertThat(PlanPipelineDiningTest.diningCost(o).amountVnd()).isEqualTo(1_200_000L);
    }

    /** Nơi 90 phút mở 19:00–23:00 sau hoạt động giữ lại 17:00–19:00 và bữa tối: chỉ còn 20:30–22:00. */
    private static PipelineResult withShow(Interest tag, OptionChoice option) {
        List<Place> places = new ArrayList<>(PlanPipelinePaceTest.fiftySpots().placesOf(DA_NANG));
        Place p = PlanPipelinePaceTest.attraction(place("0290"), 16.045, 108.2, 90, List.of(tag));
        places.add(new Place(p.id(), p.destinationId(), p.type(), p.name(), p.coordinates(), p.interestTags(),
                p.dishes(), new Place.OpeningHours(Place.DataStatus.KNOWN, java.util.stream.IntStream.rangeClosed(1, 7)
                .mapToObj(d -> new Place.DayHours(d, false, List.of(new Place.Period(LocalTime.of(19, 0),
                        LocalTime.of(23, 0))))).toList(), List.of(), "thử", PipelineFixtures.NOW), p.visitDuration(),
                p.price(), p.rating(), p.ratingCount(), p.providerUrl(), p.source(), p.updatedAt()));
        PlanningInput in = input(9_000_000L, 1, DA_NANG)
                .withRetained(List.of(retained(1, "0250", "17:00", "19:00", true, false)));
        return runSpread(true, in, new PlaceService(d -> places, mock(DestinationService.class)), new ArrayList<>(),
                option);
    }

    private static LocalTime endOfShow(PipelineResult r) {
        return r.options().get(0).plan().days().get(0).activities().stream()
                .filter(a -> a.place().id().equals(place("0290"))).findFirst().orElseThrow().endTime();
    }

    /** Nhịp và loại nơi tới được cả bước rải giờ lẫn bộ kiểm. */
    @Test
    void task162_eveningPlace_after2100_onlyWhenPaceAndKindAllow() {
        OptionChoice packed = new OptionChoice(List.of(new DayChoice(1, List.of(PlanPipelinePaceTest.spot(1)),
                List.of(PlanPipelinePaceTest.spot(2)), List.of(place("0290")))));
        OptionChoice relaxed = new OptionChoice(List.of(new DayChoice(1, List.of(), List.of(),
                List.of(place("0290")))));

        PipelineResult show = withShow(Interest.ENTERTAINMENT, packed);
        assertThat(show.options().get(0).pace()).isEqualTo(OptionPace.PACKED);
        assertThat(endOfShow(show)).isEqualTo(LocalTime.of(22, 0));
        assertThat(endOfShow(withShow(Interest.CULTURE_HISTORY, packed))).isBeforeOrEqualTo(LocalTime.of(21, 0));

        PipelineResult slow = withShow(Interest.ENTERTAINMENT, relaxed);
        assertThat(slow.options().get(0).pace()).isEqualTo(OptionPace.RELAXED);
        assertThat(endOfShow(slow)).isBeforeOrEqualTo(LocalTime.of(21, 0));
    }

    /** EVAL-02, lượt có bật cờ (rule 07): mọi phương án trả ra đều qua bộ kiểm theo khung mới. */
    @Test
    void task162_eval02_flagOn_everyOptionPassesValidator() {
        for (PlanningInput in : List.of(trip(3, null, null, CREATED_EARLIER), trip(3, "13:00", "15:00", CREATED_EARLIER),
                trip(2, null, "09:30", CREATED_EARLIER), trip(1, "13:00", null, CREATED_EARLIER),
                trip(3, "18:00", null, LocalDateTime.of(TUESDAY, LocalTime.of(10, 7))),
                trip(2, null, null, LocalDateTime.of(TUESDAY, LocalTime.of(20, 30))))) {
            int days = in.calendarDays();
            PipelineResult r = runSpread(true, in, PlanPipelinePaceTest.fiftySpots(), new ArrayList<>(),
                    PlanPipelinePaceTest.fourPerDay(days, 1), PlanPipelinePaceTest.fourPerDay(days, 13),
                    PlanPipelinePaceTest.fourPerDay(days, 25));

            assertThat(r.options()).isNotEmpty().allSatisfy(o -> assertThat(new PlanValidator().validate(
                    in.toFrame(true), o.plan(), List.of(), o.pace(), id -> false).violations()).isEmpty());
        }
    }

    // --- TASK-179: nơi người dùng tự thêm khi tạo lại ---

    static List<UUID> destinationsOf(PipelineResult r) {
        List<List<UUID>> all = r.options().stream().map(o -> o.plan().days().stream()
                .map(ScheduledPlan.Day::destinationId).toList()).distinct().toList();
        assertThat(all).hasSize(1);
        return all.get(0);
    }

    static PipelineResult run(PlanningInput in, RetainedActivity... retained) {
        return pipeline(new MockPlannerModel()).run(withRetained(in, retained), s -> { }, ids());
    }

    /** TC-01 · AC-T179-1: có tuyến thật giả lập và chỉ ước tính, tắt và bật hai cờ của bộ xếp lịch. */
    @ParameterizedTest
    @CsvSource({"true,false", "true,true", "false,false", "false,true"})
    void task179_tc01_pinnedAndTypedPlace_inEveryOption_noHoursWarning(boolean withRoutes, boolean flags) {
        Place pinnedPlace = ownPlace(1, PlaceType.ATTRACTION, DA_NANG);
        Place typedPlace = ownPlace(2, PlaceType.ATTRACTION, DA_NANG, "Quán bạn Tư", null, null, null);
        RetainedActivity pinned = retainedOwn(1, pinnedPlace, "11:00", "12:00");
        RetainedActivity typed = retainedOwn(2, typedPlace, "11:00", "12:00");
        PlanPipeline pipeline = new PlanPipeline(placeService(), new MockPlannerModel(), withRoutes
                ? RoutingFakes.service(new RoutingFakes.CountingProvider(p -> RouteResult.available(600, 3_000, "_p~iF~ps|U")))
                : null, BUFFER);
        pipeline.setCatalogFill(flags);
        pipeline.setDaySpread(flags);

        PipelineResult r = pipeline.run(PlanPipelineRoutingTest.motorbike(withRetained(input(9_000_000L, 2, DA_NANG),
                pinned, typed)), s -> { }, ids());

        assertThat(r.options()).isNotEmpty().allSatisfy(o -> {
            List<ScheduledPlan.Activity> first = o.plan().days().get(0).activities();
            List<ScheduledPlan.Activity> second = o.plan().days().get(1).activities();
            assertThat(first).filteredOn(pinned::matches).hasSize(1);
            assertThat(second).filteredOn(typed::matches).hasSize(1);
            Set<UUID> own = Stream.concat(first.stream(), second.stream()).filter(ScheduledPlan.Activity::isRetained)
                    .map(ScheduledPlan.Activity::id).collect(Collectors.toSet());
            assertThat(own).hasSize(2);
            assertThat(o.warnings()).extracting(PlanValidator.Warning::activityId).doesNotContainAnyElementsOf(own);
            if (withRoutes) {
                assertThat(o.intracityLegsOfDay(0)).isNotEmpty().allMatch(l -> l.durationMinutes() != null);
                UUID typedId = second.stream().filter(typed::matches).findFirst().orElseThrow().id();
                assertThat(o.intracityLegsOfDay(1)).filteredOn(l -> l.fromActivityId().equals(typedId)
                        || l.toActivityId().equals(typedId)).allMatch(l -> l.durationMinutes() == null);
            }
        });
        assertThat(r.options()).anySatisfy(o -> assertThat(o.plan().days().get(1).activities()).hasSizeGreaterThan(1));
    }

    /** TC-02 · §6.1 dòng 1: chia đều là Đà Nẵng, Đà Nẵng, Hội An; "Nhà cô Ba" ở ngày Hội An kéo ngày 2 về Hội An. */
    @Test
    void task179_tc02_onlyOwnPlace_dayKeepsItsDestination() {
        assertThat(destinationsOf(run(input(9_000_000L, 3, DA_NANG, HOI_AN)))).containsExactly(DA_NANG, DA_NANG, HOI_AN);
        assertThat(destinationsOf(run(input(9_000_000L, 3, DA_NANG, HOI_AN),
                retainedOwn(2, ownPlace(1, PlaceType.ATTRACTION, HOI_AN), "18:00", "19:30"))))
                .containsExactly(DA_NANG, HOI_AN, HOI_AN);
    }

    /** TC-02 · §6.1 dòng 2, cả khi nơi tự thêm đứng trước trong ngày. */
    @Test
    void task179_tc02_withCatalogPlaceSameDay_dayFollowsCatalogPlace() {
        assertThat(destinationsOf(run(input(9_000_000L, 3, DA_NANG, HOI_AN),
                retainedOwn(2, ownPlace(1, PlaceType.ATTRACTION, DA_NANG), "08:00", "09:00"),
                retained(2, "0301", "14:00", "14:45", true, false)))).containsExactly(DA_NANG, HOI_AN, HOI_AN);
    }

    /** TC-02 · §6.1 dòng 3: Đà Nẵng đã bỏ khỏi chuyến. */
    @Test
    void task179_tc02_destinationRemovedFromTrip_noBinding() {
        RetainedActivity own = retainedOwn(1, ownPlace(1, PlaceType.ATTRACTION, DA_NANG), "18:00", "19:30");

        PipelineResult r = run(input(9_000_000L, 2, HOI_AN), own);

        assertThat(destinationsOf(r)).containsExactly(HOI_AN, HOI_AN);
        assertThat(r.options()).allSatisfy(o -> assertThat(o.plan().days().get(0).activities())
                .filteredOn(own::matches).hasSize(1));
    }

    /** TC-02 · §6.1 dòng 4: chỉ bỏ ràng buộc làm không chia được, xét theo thứ tự ngày dù đầu vào xếp ngược. */
    @Test
    void task179_tc02_bindingImpossible_droppedInDayOrder() {
        // Đà Nẵng phải đứng trước Hội An: ngày 2 buộc Hội An được, ngày 3 buộc Đà Nẵng thì không chia được nữa.
        assertThat(destinationsOf(run(input(9_000_000L, 4, DA_NANG, HOI_AN),
                retainedOwn(3, ownPlace(2, PlaceType.ATTRACTION, DA_NANG), "18:00", "19:30"),
                retainedOwn(2, ownPlace(1, PlaceType.ATTRACTION, HOI_AN), "18:00", "19:30"))))
                .containsExactly(DA_NANG, HOI_AN, HOI_AN, HOI_AN);
        // Nơi có sẵn xét trước mọi nơi tự thêm, kể cả nơi ở ngày sớm hơn.
        assertThat(destinationsOf(run(input(9_000_000L, 4, DA_NANG, HOI_AN),
                retainedOwn(2, ownPlace(1, PlaceType.ATTRACTION, HOI_AN), "18:00", "19:30"),
                retained(3, "0201", "14:00", "14:45", true, false))))
                .containsExactly(DA_NANG, DA_NANG, DA_NANG, HOI_AN);
    }

    /** TC-03. */
    @Test
    void task179_tc03_ownPlaceOutsideTripDates_noOption_aiNotCalled() {
        PlannerModel model = mock(PlannerModel.class);

        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class, () -> pipeline(model)
                .run(withRetained(input(9_000_000L, 2, DA_NANG), retainedOwn(3, ownPlace(1, PlaceType.ATTRACTION, DA_NANG),
                        "09:00", "09:45")), s -> { }, ids()));

        assertThat(e.failure()).isEqualTo(Failure.NO_OPTION);
        org.mockito.Mockito.verifyNoInteractions(model);
    }

    /** TC-04 · AC-T179-3, 4: không vào ứng viên, quán ăn, chỗ ở; AI chỉ thấy khoảng giờ và nhãn chung. */
    @Test
    void task179_tc04_ownDiningAndLodging_neverOffered_requestHasOnlyBusySlots() {
        Place dining = ownPlace(1, PlaceType.DINING, DA_NANG);
        Place lodging = ownPlace(2, PlaceType.LODGING, DA_NANG);
        List<PlannerRequest> seen = new ArrayList<>();

        PipelineResult r = pipeline(capturing(seen)).run(withRetained(input(9_000_000L, 2, DA_NANG),
                retainedOwn(1, dining, "11:30", "12:30"), retainedOwn(2, lodging, "14:00", "15:00")), s -> { }, ids());

        assertThat(seen.get(0).candidates()).extracting(PlannerModel.Candidate::id)
                .containsExactlyInAnyOrderElementsOf(candidatesWithoutRetained());
        assertThat(seen.get(0).retained()).containsExactly(
                Retained.custom(1, TUESDAY, LocalTime.of(11, 30), LocalTime.of(12, 30)),
                Retained.custom(2, TUESDAY.plusDays(1), LocalTime.of(14, 0), LocalTime.of(15, 0)));
        assertThat(seen.get(0).retained()).allSatisfy(x -> {
            assertThat(x.placeId()).isNull();
            assertThat(x.label()).isEqualTo("Nơi tự thêm");
        });
        assertThat(r.options()).isNotEmpty().allSatisfy(o -> {
            assertThat(o.stayChoices().diningByDay()).allSatisfy(day -> assertThat(day).isNotEmpty()
                    .extracting(c -> c.place().id()).doesNotContain(dining.id(), lodging.id()));
            assertThat(o.stayChoices().lodging()).isNotEmpty().allSatisfy(l -> assertThat(l.choices()).isNotEmpty()
                    .extracting(Place::id).doesNotContain(dining.id(), lodging.id()));
        });
    }

    private static List<UUID> candidatesWithoutRetained() {
        List<PlannerRequest> seen = new ArrayList<>();
        pipeline(capturing(seen)).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());
        return seen.get(0).candidates().stream().map(PlannerModel.Candidate::id).toList();
    }

    /** §6.2: AI trả đúng id nơi tự thêm thì vẫn là ID lạ. */
    @Test
    void task179_aiReturnsOwnPlaceId_rejectedAsUnknown() {
        Place own = ownPlace(1, PlaceType.ATTRACTION, DA_NANG);
        PlannerModel model = req -> oneOption(new DayChoice(1, List.of(own.id(), place("0205")), List.of(), List.of(),
                List.of(own.id())), day(2, List.of(place("0204")), List.of()));

        PipelineResult r = pipeline(model).run(withRetained(input(9_000_000L, 2, DA_NANG),
                retainedOwn(1, own, "14:00", "15:00")), s -> { }, ids());

        assertThat(r.rejected()).hasSize(2).extracting(PlanPipeline.RejectedPlace::reason)
                .containsOnly(RejectReason.UNKNOWN_PLACE);
        assertThat(r.options()).hasSize(1);
    }

    /** §6.3: nơi tự thêm loại quán ăn không thay cho quán bữa trưa ⇒ lịch xếp như với một nơi không phải quán. */
    @Test
    void task179_ownDiningAtNoon_lunchStillReserved() {
        assertThat(startsAroundNoonStop(PlaceType.DINING)).isEqualTo(startsAroundNoonStop(PlaceType.LODGING));
    }

    private static List<LocalTime> startsAroundNoonStop(PlaceType type) {
        PlanningInput in = withRetained(trip(1, null, null, CREATED_EARLIER),
                retainedOwn(1, ownPlace(1, type, DA_NANG), "11:00", "11:45"));
        PipelineResult r = runSpread(true, in, PlanPipelinePaceTest.fiftySpots(), new ArrayList<>(),
                PlanPipelinePaceTest.fourPerDay(1, 1));
        return r.options().get(0).plan().days().get(0).activities().stream()
                .map(ScheduledPlan.Activity::startTime).toList();
    }
}
