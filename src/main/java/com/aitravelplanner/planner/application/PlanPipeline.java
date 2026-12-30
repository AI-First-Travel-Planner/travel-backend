package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.costing.domain.CostCalculator;
import com.aitravelplanner.costing.application.PlanCostInputs;
import com.aitravelplanner.costing.domain.CostCalculator.Price;
import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.costing.domain.MealSlots;
import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel.Candidate;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.application.PlanGenerationException.Failure;
import com.aitravelplanner.planner.domain.AiCandidates;
import com.aitravelplanner.planner.domain.BudgetLimit;
import com.aitravelplanner.planner.domain.CatalogPlaces;
import com.aitravelplanner.planner.domain.DayAnchors;
import com.aitravelplanner.planner.domain.DayOrderOptimizer;
import com.aitravelplanner.planner.domain.DaySelection;
import com.aitravelplanner.planner.domain.DaySlot;
import com.aitravelplanner.planner.domain.DaySpreader;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.aitravelplanner.planner.domain.DuplicateSwapper;
import com.aitravelplanner.planner.domain.GapFiller;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.IntracityLeg;
import com.aitravelplanner.planner.domain.LegTimes;
import com.aitravelplanner.planner.domain.LodgingBudget;
import com.aitravelplanner.planner.domain.MealBudget;
import com.aitravelplanner.planner.domain.OptionDiversity;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.planner.domain.PaceSelector;
import com.aitravelplanner.planner.domain.PlanScheduler;
import com.aitravelplanner.planner.domain.PlanStage;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.RepeatedPlaces;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.planner.domain.ScheduledPlan;
import com.aitravelplanner.planner.domain.SchedulablePlace;
import com.aitravelplanner.planner.domain.StayChoices;
import com.aitravelplanner.planner.domain.TicketReducer;
import com.aitravelplanner.planner.domain.TripFrame;
import com.aitravelplanner.routing.application.IntercityLegLookup;
import com.aitravelplanner.routing.application.JobRoutes;
import com.aitravelplanner.routing.application.RouteService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Pipeline sinh phương án (FR-BE-22, TASK-011): nạp ứng viên → AI chọn ID → lọc ID lạ → xếp giờ → kiểm → chi phí →
 * xếp hạng. AI chỉ đề xuất; hợp lệ, giờ, chi phí, thứ hạng do code tất định quyết (rule 07). Không I/O ngoài
 * {@link PlaceService}, {@link PlannerModel} và {@link RouteService} (chặng nội thành, TASK-030); không log yêu cầu/đầu
 * ra AI (AC-AI-04.5).
 */
@Service
public class PlanPipeline {

    private static final Logger log = LoggerFactory.getLogger(PlanPipeline.class);
    /** Thử lại 1 lần khi AI lỗi hoặc sai schema (OQ-22, Bình chốt 01/12/2026). */
    static final int MAX_ATTEMPTS = 2;
    /** Lần gọi đầu lâu hơn mức này ⇒ không gọi thêm khi chưa có phương án nào (TASK-041, Bình chốt 12/12/2026). */
    static final long MAX_FIRST_CALL_NANOS = TimeUnit.SECONDS.toNanos(20);
    /** Địa điểm dự phòng dùng tối đa mỗi ngày (TASK-042 FR-T042-1). */
    static final int MAX_EXTRAS_PER_DAY = 3;
    /** 60 km/h theo đường chim bay: nhanh hơn mọi tuyến nội thành thật, nên là cận dưới (TASK-042 §6). */
    private static final double OPTIMISTIC_METERS_PER_MINUTE = 1_000;
    private static final Set<Interest> EVENING_INTERESTS = Set.of(Interest.ENTERTAINMENT, Interest.SHOPPING,
            Interest.FOOD, Interest.BEACH);

    private final PlaceService places;
    private final PlannerModel model;
    /** {@code null} ⇒ không tính chặng nội thành (test của các task trước TASK-030). */
    private final RouteService routes;
    private IntercityLegLookup intercityLegs;
    private boolean catalogFill;
    private boolean daySpread;
    private final int unknownLegBufferMinutes;
    private final long retryDelayMillis;
    private final Sleeper sleeper;
    /** Đồng hồ đo thời gian gọi AI; thay được trong test. */
    private final LongSupplier nanoClock;
    private final PlanScheduler scheduler = new PlanScheduler();
    private final PlanValidator validator = new PlanValidator();

    /** Không chờ giữa hai lần gọi AI — cho test. */
    public PlanPipeline(PlaceService places, PlannerModel model, int unknownLegBufferMinutes) {
        this(places, model, null, unknownLegBufferMinutes, 0L, Thread::sleep);
    }

    /** Có chặng nội thành, không chờ giữa hai lần gọi AI — cho test (TASK-030). */
    public PlanPipeline(PlaceService places, PlannerModel model, RouteService routes, int unknownLegBufferMinutes) {
        this(places, model, routes, unknownLegBufferMinutes, 0L, Thread::sleep);
    }

    @Autowired
    public PlanPipeline(PlaceService places, PlannerModel model, RouteService routes,
                        @Value("${app.planner.unknown-leg-buffer-minutes:15}") int unknownLegBufferMinutes,
                        @Value("${app.planner.ai-retry-delay-ms:2000}") long retryDelayMillis) {
        this(places, model, routes, unknownLegBufferMinutes, retryDelayMillis, Thread::sleep);
    }

    /** Bảng chặng liên tỉnh (TASK-036); không có ⇒ chặng liên tỉnh chưa xác định như TASK-012. */
    @Autowired(required = false)
    public void setIntercityLegs(IntercityLegLookup intercityLegs) {
        this.intercityLegs = intercityLegs;
    }

    /**
     * Có lấp khoảng trống bằng địa điểm trong danh mục khi địa điểm dự phòng AI đề xuất không đủ hay không (TASK-105
     * FR-T105-6). Việc thay địa điểm trùng luôn dùng danh mục (TASK-144).
     * Mặc định tắt; bật bằng {@code app.planner.catalog-fill=true}.
     */
    @Autowired
    public void setCatalogFill(@Value("${app.planner.catalog-fill:false}") boolean catalogFill) {
        this.catalogFill = catalogFill;
    }

    /**
     * Rải các nơi ra cả ngày, chừa giờ ăn, nhận và trả phòng (TASK-161, CR-016); khung ngày 07:00–22:00, giờ đi chỉ cắt
     * chuyến trong ngày (TASK-162). Mặc định tắt tới khi App hiện được các quãng đó và TASK-163 đã xong;
     * bật bằng {@code app.planner.day-spread=true}.
     */
    @Autowired
    public void setDaySpread(@Value("${app.planner.day-spread:false}") boolean daySpread) {
        this.daySpread = daySpread;
    }

    PlanPipeline(PlaceService places, PlannerModel model, int unknownLegBufferMinutes, long retryDelayMillis,
                 Sleeper sleeper) {
        this(places, model, null, unknownLegBufferMinutes, retryDelayMillis, sleeper);
    }

    PlanPipeline(PlaceService places, PlannerModel model, RouteService routes, int unknownLegBufferMinutes,
                 long retryDelayMillis, Sleeper sleeper) {
        this(places, model, routes, unknownLegBufferMinutes, retryDelayMillis, sleeper, System::nanoTime);
    }

    PlanPipeline(PlaceService places, PlannerModel model, RouteService routes, int unknownLegBufferMinutes,
                 long retryDelayMillis, Sleeper sleeper, LongSupplier nanoClock) {
        this.places = places;
        this.model = model;
        this.routes = routes;
        this.unknownLegBufferMinutes = unknownLegBufferMinutes;
        this.retryDelayMillis = retryDelayMillis;
        this.sleeper = sleeper;
        this.nanoClock = nanoClock;
    }

    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    /**
     * @param stages      nhận giai đoạn theo đúng thứ tự (TASK-015 ghi vào {@code PlanJob.stage})
     * @param activityIds nguồn id hoạt động
     * @throws PlanGenerationException khi không sinh được phương án nào
     */
    public PipelineResult run(PlanningInput input, Consumer<PlanStage> stages, Supplier<UUID> activityIds) {
        return run(input, stages, activityIds, () -> { });
    }

    /**
     * @param beforeModelCall gọi trước mỗi lần gọi AI (gồm lần thử lại, lần gọi thêm); ném lỗi để dừng,
     *                        lỗi giữ nguyên ra ngoài
     */
    public PipelineResult run(PlanningInput input, Consumer<PlanStage> stages, Supplier<UUID> activityIds,
                              Runnable beforeModelCall) {
        Objects.requireNonNull(input, "input");
        long startedNanos = System.nanoTime();
        stages.accept(PlanStage.ANALYZING_REQUEST);
        TripFrame frame = input.toFrame(daySpread);

        stages.accept(PlanStage.LOADING_PLACE_DATA);
        long loadingStarted = System.nanoTime();
        PlaceTable candidates = PlaceTable.of(loadCandidates(input), input.retained());
        List<UUID> dayDestinations = splitDays(input, candidates);
        Set<UUID> retainedPlaceIds = new HashSet<>();
        input.retained().forEach(r -> retainedPlaceIds.add(r.placeId()));

        long loadingMillis = millisSince(loadingStarted);

        stages.accept(PlanStage.GENERATING_CANDIDATES);
        List<GenerationRunLog.Attempt> attempts = new ArrayList<>();
        Map<IntercityLegLookup.Pair, IntercityLegLookup.Leg> intercity = intercityLegs(input, dayDestinations);
        List<OptionDiversity.DayTarget> targets = dayTargets(input, frame, dayDestinations, candidates, intercity);
        Map<UUID, Integer> usable = usablePlaces(candidates, retainedPlaceIds);
        boolean enoughPlaces = OptionDiversity.enoughPlaces(targets, usable);
        PlannerRequest request = request(input, frame, targets, candidates);
        ModelReply first;
        try {
            first = callModel(request, input.calendarDays(), beforeModelCall, attempts);
        } catch (PlanGenerationException e) {
            throw e.withRunLog(new GenerationRunLog(attempts));
        }
        ModelReply chosen = againIfNoOption(first, request, beforeModelCall, attempts,
                new Trial(input, frame, dayDestinations, candidates, retainedPlaceIds, intercity,
                        OptionDiversity.reachablePaces(targets, usable)));
        PlannerResponse response = chosen.response();

        stages.accept(PlanStage.VALIDATING_AND_COSTING);
        long validatingStarted = System.nanoTime();
        List<GenerationRunLog.OptionViolations> violations = new ArrayList<>();
        int optionIndex = 0;
        // Lưu trú do code chọn, không hỏi AI. Ngân sách (TASK-157) và ăn uống (TASK-043 FR-T043-1) xét theo từng phương
        // án, sau khi lịch của phương án đã xong.
        List<StayChoices.LodgingOptions> rankedLodging = StayChoices.rankedLodging(input.destinationIds(),
                candidates.choosable(), input.interests());
        JobRoutes jobRoutes = routes == null ? null : routes.forJob(input.transportMode());
        LegTimes legTimes = jobRoutes == null ? LegTimes.UNKNOWN : (a, b) -> {
            Place from = candidates.get(a.id());
            Place to = candidates.get(b.id());
            return from == null || to == null ? null : jobRoutes.leg(from, to).minutes();
        };
        List<RejectedPlace> rejected = new ArrayList<>();
        List<Draft> drafts = new ArrayList<>();
        List<Evaluated> valid = new ArrayList<>();
        Set<List<DayChoice>> seen = new HashSet<>();
        Set<List<List<Object>>> seenPlans = new HashSet<>();
        int[] reorderedDays = {0}; // số ngày nhận thứ tự mới trong buổi (TASK-040 FR-T040-5), chỉ ghi log
        for (OptionChoice option : response.options()) {
            optionIndex++;
            List<DayChoice> days = sortedDays(option);
            if (!seen.add(mainPlaces(days))) {
                continue; // phương án AI trùng hệt ⇒ giữ một (BRULE-ATP-10)
            }
            List<DaySelection> selections = selections(days, dayDestinations, candidates, retainedPlaceIds, rejected,
                    input.intercityTransport(), intercity);
            Set<UUID> placeIds = placeIds(selections);
            List<List<SchedulablePlace>> extras = extras(days, dayDestinations, candidates, retainedPlaceIds,
                    rejected);
            selections = withinSlotOrder(frame, input, selections, candidates, reorderedDays);
            ScheduledPlan plan = scheduler.schedule(frame, selections, unknownLegBufferMinutes, activityIds,
                    retainedActivities(input, candidates, activityIds), legTimes);
            if (!seenPlans.add(scheduleKey(plan))) {
                continue; // khác nhau ở đầu ra AI nhưng giống hệt sau khi lọc và xếp giờ ⇒ giữ một (BRULE-ATP-10)
            }
            drafts.add(new Draft(optionIndex, plan, placeIds, extras, Set.of(), selections, null));
        }
        int withoutRepeats = dropRepeats(frame, input, drafts, enoughPlaces, candidates, legTimes, jobRoutes != null,
                activityIds, reorderedDays);
        PaceSelector paces = new PaceSelector(frame, unknownLegBufferMinutes, interestMatcher(input, candidates),
                id -> point(candidates.get(id)));
        int trimmed = trimToIntendedPaces(paces, frame, input, drafts, legTimes);
        FillCounts inserted = fillGaps(frame, input, drafts, enoughPlaces, paces, candidates, legTimes,
                jobRoutes != null, activityIds);
        List<PaceSelector.Candidate> toAssign = new ArrayList<>();
        for (int i = 0; i < drafts.size(); i++) {
            Draft draft = drafts.get(i);
            PlanValidator.ValidationResult result = validator.validate(frame, draft.plan(), input.retained());
            if (result.isValid()) {
                toAssign.add(new PaceSelector.Candidate(i, draft.pace(), draft.plan(),
                        rescheduler(frame, input, draft, legTimes)));
            } else {
                violations.add(violations(draft, result));
            }
        }
        // Gắn nhịp theo số nơi thật (TASK-138 FR-T138-4). Bước thay địa điểm trùng xét theo thứ tự sinh.
        List<PaceSelector.Assigned> assigned = paces.assign(toAssign).stream()
                .sorted(Comparator.comparingInt(PaceSelector.Assigned::index)).toList();
        for (PaceSelector.Assigned a : assigned) {
            trimmed += placeCount(drafts.get(a.index()).plan()) - placeCount(a.plan());
        }
        List<PaceSelector.Assigned> paced = assigned;
        Map<UUID, DaySlot> slots = daySpread ? slotsByActivity(paced, drafts) : Map.of();
        assigned = swapDuplicates(paced, frame, input, drafts, enoughPlaces, candidates, legTimes, jobRoutes,
                (before, after) -> keepsSlots(before, after, slots));
        int swapped = changedPlaces(paced, assigned);
        BiPredicate<ScheduledPlan.Day, ScheduledPlan.Day> keepsSpread = (before, after) -> true;
        if (daySpread) {
            assigned = spreadDays(assigned, frame, input, candidates, slots,
                    lowerBound(candidates, jobRoutes != null), legTimes);
            keepsSpread = keepsSpread(assigned, frame, candidates, slots, legTimes);
        }
        List<PaceSelector.Assigned> passed = new ArrayList<>();
        for (PaceSelector.Assigned a : assigned) {
            PlanValidator.ValidationResult result = validate(frame, a.plan(), input, a.pace(), candidates);
            if (result.isValid()) {
                passed.add(a);
                valid.add(evaluated(input, frame, a.pace(), a.plan(), candidates, rankedLodging, result.warnings(),
                        DiningChoices.PriceOrder.REAL_PRICE_FIRST));
            } else {
                violations.add(violations(drafts.get(a.index()), result));
            }
        }
        int budgetSwapped = keepWithinBudget(valid, frame, input, passed.stream().map(a -> drafts.get(a.index()))
                .toList(), candidates, rankedLodging, legTimes, jobRoutes, keepsSpread);
        GenerationRunLog runLog = finalLog(attempts, chosen.attempt(), rejected, violations, Map.of(
                "loadingPlaceData", loadingMillis,
                "validatingAndCosting", millisSince(validatingStarted),
                "total", millisSince(startedNanos)));
        if (valid.isEmpty()) {
            log.info("plan pipeline tripId={} candidates={} rejected={} options=0 routeCalls={} routeRequests={}"
                            + " routeQuotaReached={} reorderedDays={}", input.tripId(), candidates.choosable().size(),
                    rejected.size(), jobRoutes == null ? 0 : jobRoutes.calls(),
                    jobRoutes == null ? 0 : jobRoutes.vehicleRequests(),
                    jobRoutes != null && jobRoutes.quotaReached(), reorderedDays[0]);
            throw new PlanGenerationException(Failure.NO_OPTION, "no option passed the validator").withRunLog(runLog);
        }

        // Hạng theo nhịp đi, dày trước, không theo chi phí (TASK-140 FR-T140-1, AC-BE-32.10); mỗi nhịp một phương án.
        valid.sort(Comparator.comparing(Evaluated::pace));
        List<GeneratedOption> options = new ArrayList<>();
        for (Evaluated e : valid) {
            options.add(new GeneratedOption(options.size() + 1, GeneratedOption.Kind.VALID, e.pace(), e.plan(),
                    e.cost(), e.warnings(), e.stay(), intracityLegs(e.plan(), candidates, jobRoutes)));
        }
        log.info("plan pipeline tripId={} candidates={} rejected={} options={} routeCalls={} routeRequests={}"
                        + " routeQuotaReached={} reorderedDays={}"
                        + " insertedPlaces={} insertedDayEnd={} insertedCatalog={} optionsWithoutRepeats={}"
                        + " paces={} trimmedPlaces={} swappedPlaces={} budgetSwappedPlaces={} mealPriceOrder={}",
                input.tripId(), candidates.choosable().size(), rejected.size(), options.size(),
                jobRoutes == null ? 0 : jobRoutes.calls(),
                jobRoutes == null ? 0 : jobRoutes.vehicleRequests(),
                jobRoutes != null && jobRoutes.quotaReached(), reorderedDays[0], inserted.midDay(), inserted.dayEnd(),
                inserted.catalog(), withoutRepeats, paceSummary(drafts, assigned), trimmed, swapped, budgetSwapped,
                valid.stream().map(Evaluated::mealOrder).toList());
        return new PipelineResult(options, rejected, runLog);
    }

    /**
     * Một phương án đã xếp giờ, chưa qua bộ kiểm. {@code placeIds}: địa điểm chính sau khi lọc, cộng địa điểm đã chèn
     * ({@code inserted}). {@code selections}: địa điểm và buổi đã đưa vào bộ xếp giờ. {@code pace}: nhịp dự định,
     * {@code null} trước bước chia nhịp (TASK-138).
     */
    private record Draft(int optionIndex, ScheduledPlan plan, Set<UUID> placeIds,
                         List<List<SchedulablePlace>> extras, Set<UUID> inserted, List<DaySelection> selections,
                         OptionPace pace) {
    }

    /** Số địa điểm đã chèn: dự phòng AI giữa ngày, cuối ngày, và từ danh mục (TASK-105); chỉ ghi log. */
    private record FillCounts(int midDay, int dayEnd, int catalog) {
    }

    private interface GapFill {
        GapFiller.Result apply(Draft draft, List<Set<UUID>> others);
    }

    /**
     * Bỏ địa điểm AI chọn lại trong cùng phương án (BUG-012), trước khi lấp khoảng trống. Bản mới trùng hệt lịch của
     * phương án khác, có ngày mất hết hoạt động, mất hẳn một địa điểm đang có trong lịch, hoặc không qua bộ kiểm ⇒ giữ
     * bản cũ, để không mất phương án hay địa điểm nào.
     *
     * @return số phương án đã đổi
     */
    private int dropRepeats(TripFrame frame, PlanningInput input, List<Draft> drafts, boolean enoughPlaces,
                            PlaceTable candidates, LegTimes legTimes, boolean routesAvailable,
                            Supplier<UUID> activityIds, int[] reorderedDays) {
        LegTimes estimate = lowerBound(candidates, routesAvailable);
        int[] n = {0};
        Supplier<UUID> trialIds = () -> new UUID(0L, ++n[0]);
        int changed = 0;
        for (int i = 0; i < drafts.size(); i++) {
            Draft draft = drafts.get(i);
            List<Draft> others = new ArrayList<>(drafts);
            others.remove(i);
            RepeatedPlaces.Result result = RepeatedPlaces.drop(draft.selections(), draft.extras(),
                    draft.plan().days().stream().map(day -> catalogOf(day, input, candidates)).toList(),
                    draft.placeIds(),
                    placesToDifferFrom(others, enoughPlaces),
                    days -> withinSlotOrder(frame, input, days, candidates, new int[1]),
                    days -> scheduler.schedule(frame, days, unknownLegBufferMinutes, trialIds,
                            retainedActivities(input, candidates, trialIds), estimate),
                    days -> scheduler.schedule(frame, days, unknownLegBufferMinutes, trialIds,
                            retainedActivities(input, candidates, trialIds), legTimes)).orElse(null);
            if (result == null) {
                continue;
            }
            List<DaySelection> selections = withinSlotOrder(frame, input, result.days(), candidates, reorderedDays);
            ScheduledPlan plan = scheduler.schedule(frame, selections, unknownLegBufferMinutes, activityIds,
                    retainedActivities(input, candidates, activityIds), legTimes);
            if (losesDay(draft.plan(), plan) || !scheduledPlaces(plan).containsAll(scheduledPlaces(draft.plan()))
                    || others.stream().anyMatch(o -> scheduleKey(o.plan()).equals(scheduleKey(plan)))
                    || validator.validate(frame, draft.plan(), input.retained()).isValid()
                    && !validator.validate(frame, plan, input.retained()).isValid()) {
                continue;
            }
            Set<UUID> placeIds = new HashSet<>(draft.placeIds());
            placeIds.addAll(result.replacements());
            drafts.set(i, new Draft(draft.optionIndex(), plan, placeIds, draft.extras(), draft.inserted(),
                    selections, draft.pace()));
            changed++;
        }
        return changed;
    }

    /**
     * Thay địa điểm lặp và địa điểm chung sau khi gắn nhịp (TASK-144, AC-BE-23.15). Bản thay không qua bộ kiểm ⇒ giữ bản
     * cũ của phương án đó. Nguồn tuyến lỗi hoặc hết hạn mức ⇒ bỏ lần thay đang thử và không thay nữa, để chặng đang có giờ
     * thật không thành chưa xác định.
     */
    private List<PaceSelector.Assigned> swapDuplicates(List<PaceSelector.Assigned> assigned, TripFrame frame,
                                                       PlanningInput input, List<Draft> drafts, boolean enoughPlaces,
                                                       PlaceTable candidates, LegTimes legTimes,
                                                       JobRoutes jobRoutes,
                                                       BiPredicate<ScheduledPlan.Day, ScheduledPlan.Day> keeps) {
        List<ScheduledPlan> swapped = DuplicateSwapper.swap(
                assigned.stream().map(PaceSelector.Assigned::plan).toList(), enoughPlaces,
                (i, day) -> replacementsFor(day, drafts.get(assigned.get(i).index()), input, candidates),
                replaceInPlace(frame, candidates, legTimes, jobRoutes, keeps),
                interestMatcher(input, candidates), id -> point(candidates.get(id)));
        List<PaceSelector.Assigned> out = new ArrayList<>();
        for (int i = 0; i < assigned.size(); i++) {
            PaceSelector.Assigned a = assigned.get(i);
            out.add(validator.validate(frame, swapped.get(i), input.retained()).isValid()
                    ? new PaceSelector.Assigned(a.index(), a.pace(), swapped.get(i)) : a);
        }
        return out;
    }

    /** Địa điểm có thể thay vào một ngày: dự phòng AI đề xuất trước, rồi danh mục (TASK-144 §6.2). */
    private static List<SchedulablePlace> replacementsFor(ScheduledPlan.Day day, Draft draft, PlanningInput input,
                                                          PlaceTable candidates) {
        Set<SchedulablePlace> pool = new LinkedHashSet<>(draft.extras().get(day.dayIndex() - 1));
        pool.addAll(catalogOf(day, input, candidates));
        return List.copyOf(pool);
    }

    /**
     * Buổi của từng hoạt động theo id: buổi AI đặt, nơi được chèn thì theo giờ đang có. Lấy trước khi thay địa điểm trùng;
     * nơi thay giữ id hoạt động nên nhận buổi của nơi bị thay (TASK-161 §6.2).
     */
    private static Map<UUID, DaySlot> slotsByActivity(List<PaceSelector.Assigned> assigned, List<Draft> drafts) {
        Map<UUID, DaySlot> slots = new HashMap<>();
        for (PaceSelector.Assigned a : assigned) {
            for (ScheduledPlan.Day day : a.plan().days()) {
                DaySelection chosen = drafts.get(a.index()).selections().get(day.dayIndex() - 1);
                day.activities().stream().filter(x -> !x.isRetained())
                        .forEach(x -> slots.put(x.id(), slotOf(chosen, x)));
            }
        }
        return slots;
    }

    /**
     * Rải giờ từng ngày của mọi phương án (TASK-161 §6.4). Ngày đã rải làm phương án không qua bộ kiểm ⇒ giữ giờ cũ của
     * ngày đó.
     */
    private List<PaceSelector.Assigned> spreadDays(List<PaceSelector.Assigned> assigned, TripFrame frame,
                                                   PlanningInput input, PlaceTable candidates,
                                                   Map<UUID, DaySlot> slots, LegTimes estimate, LegTimes legTimes) {
        int spread = 0;
        int reordered = 0;
        int kept = 0;
        int noLunch = 0;
        int noDinner = 0;
        List<PaceSelector.Assigned> out = new ArrayList<>();
        for (PaceSelector.Assigned a : assigned) {
            ScheduledPlan plan = a.plan();
            for (int i = 0; i < plan.days().size(); i++) {
                DayAnchors anchors = dayAnchors(frame, plan, i + 1, candidates, legTimes);
                DaySpreader.Result result = DaySpreader.spread(plan.days().get(i), anchors, slots,
                        id -> isEveningPlace(candidates.get(id)), a.pace(), unknownLegBufferMinutes, estimate,
                        legTimes);
                if (result.outcome() != DaySpreader.Outcome.NOTHING_TO_SPREAD) {
                    List<ScheduledPlan.Day> days = new ArrayList<>(plan.days());
                    days.set(i, result.day());
                    ScheduledPlan changed = new ScheduledPlan(days, plan.unscheduledSuggestions(), plan.dropped());
                    if (result.outcome() == DaySpreader.Outcome.KEPT
                            || !validate(frame, changed, input, a.pace(), candidates).isValid()) {
                        kept++;
                    } else {
                        plan = changed;
                        spread++;
                        reordered += result.outcome() == DaySpreader.Outcome.REORDERED ? 1 : 0;
                    }
                }
                ScheduledPlan.Day day = plan.days().get(i);
                noLunch += anchors.misses(DayAnchors.Kind.LUNCH, day, unknownLegBufferMinutes, legTimes) ? 1 : 0;
                noDinner += anchors.misses(DayAnchors.Kind.DINNER, day, unknownLegBufferMinutes, legTimes) ? 1 : 0;
            }
            out.add(new PaceSelector.Assigned(a.index(), a.pace(), plan));
        }
        log.info("plan pipeline day spread tripId={} spreadDays={} reorderedDays={} keptDays={} daysWithoutLunch={}"
                + " daysWithoutDinner={}", input.tripId(), spread, reordered, kept, noLunch, noDinner);
        return out;
    }

    private DayAnchors dayAnchors(TripFrame frame, ScheduledPlan plan, int dayIndex, PlaceTable candidates,
                                  LegTimes legTimes) {
        return DayAnchors.of(frame, plan, dayIndex, id -> isRestaurant(candidates.get(id)), unknownLegBufferMinutes,
                legTimes);
    }

    /** Lần thay của bước giảm chi phí không lấn bữa ăn đã chừa, không đặt nơi thay trước mốc buổi (TASK-161 §6.4). */
    private BiPredicate<ScheduledPlan.Day, ScheduledPlan.Day> keepsSpread(
            List<PaceSelector.Assigned> assigned, TripFrame frame, PlaceTable candidates,
            Map<UUID, DaySlot> slots, LegTimes legTimes) {
        // Quãng chừa chỉ theo khung ngày và hoạt động giữ lại, nên mọi phương án có cùng quãng cho một ngày.
        Map<Integer, DayAnchors> anchors = new HashMap<>();
        if (!assigned.isEmpty()) {
            ScheduledPlan plan = assigned.get(0).plan();
            plan.days().forEach(d -> anchors.put(d.dayIndex(), dayAnchors(frame, plan, d.dayIndex(), candidates,
                    legTimes)));
        }
        return (before, after) -> keepsSlots(before, after, slots) && anchors.get(before.dayIndex())
                .keepsMeals(before, after, unknownLegBufferMinutes, legTimes);
    }

    /** Nơi vừa thay vào không bắt đầu trước mốc buổi của nơi bị thay (AC-T161-9). */
    private static boolean keepsSlots(ScheduledPlan.Day before, ScheduledPlan.Day after, Map<UUID, DaySlot> slots) {
        return after.activities().stream().filter(a -> !a.isRetained() && !before.activities().contains(a))
                .noneMatch(a -> isBeforeSlot(a, slots.get(a.id())));
    }

    private static boolean isBeforeSlot(ScheduledPlan.Activity a, DaySlot slot) {
        return slot != null && slot.earliestStart() != null && a.startTime().isBefore(slot.earliestStart());
    }

    /** Quán của một bữa; nơi tự thêm không tính dù người dùng chọn loại ăn uống (TASK-179 §6.3). */
    private static boolean isRestaurant(Place place) {
        return place != null && !place.origin().isCustom() && place.type() == PlaceType.DINING
                && !DiningChoices.isCafePlace(place);
    }

    /** Kiểm phương án đã gắn nhịp: nhịp và loại nơi quyết nơi nào được xong sau 21:00 (TASK-162 §6.2). */
    private PlanValidator.ValidationResult validate(TripFrame frame, ScheduledPlan plan, PlanningInput input,
                                                    OptionPace pace, PlaceTable candidates) {
        return validator.validate(frame, plan, input.retained(), pace, id -> isEveningPlace(candidates.get(id)));
    }

    /** Nơi hợp để đi sau 19:00 (TASK-161 §6.2), và sau 21:00 khi biết còn mở (TASK-162 §6.2). */
    private static boolean isEveningPlace(Place place) {
        return place != null && place.interestTags() != null
                && place.interestTags().stream().anyMatch(EVENING_INTERESTS::contains);
    }

    /** Thay tại chỗ; nguồn tuyến đã lỗi hoặc lỗi trong lúc thử ⇒ không thay. */
    private DuplicateSwapper.Replace replaceInPlace(TripFrame frame, PlaceTable candidates, LegTimes legTimes,
                                                    JobRoutes jobRoutes,
                                                    BiPredicate<ScheduledPlan.Day, ScheduledPlan.Day> keeps) {
        LegTimes estimate = lowerBound(candidates, jobRoutes != null);
        BooleanSupplier routesDown = () -> jobRoutes != null && jobRoutes.isSourceDown();
        return (day, old, pool, accept) -> routesDown.getAsBoolean() ? Optional.empty()
                : GapFiller.replace(frame, day, old, pool,
                        accept.and(changed -> !gainsFailedLeg(day, changed, candidates, jobRoutes)
                                && keeps.test(day, changed)),
                        unknownLegBufferMinutes, estimate, legTimes)
                .filter(changed -> !routesDown.getAsBoolean());
    }

    /**
     * Giảm chi phí phương án quá hạn chi của nhịp đi (TASK-160 §6.2): nơi ở đã xét ngân sách, rồi đổi quán, rồi thay từng
     * điểm có vé đắt. Dừng ngay khi vừa hạn chi; hết cách ⇒ giữ mức thấp nhất tìm được.
     *
     * @param valid  phương án hợp lệ, được thay bằng bản đã giảm
     * @param drafts bản nháp cùng thứ tự với {@code valid}
     * @param keepsSpread điều kiện thêm khi thay nơi: ngày trước và sau khi thay
     * @return số điểm đã thay
     */
    private int keepWithinBudget(List<Evaluated> valid, TripFrame frame, PlanningInput input, List<Draft> drafts,
                                 PlaceTable candidates, List<StayChoices.LodgingOptions> rankedLodging,
                                 LegTimes legTimes, JobRoutes jobRoutes,
                                 BiPredicate<ScheduledPlan.Day, ScheduledPlan.Day> keepsSpread) {
        DuplicateSwapper.Replace replace = replaceInPlace(frame, candidates, legTimes, jobRoutes, keepsSpread);
        int swapped = 0;
        for (OptionPace pace : OptionPace.values()) {
            for (int i = 0; i < valid.size(); i++) {
                if (valid.get(i).pace() != pace) {
                    continue;
                }
                for (DiningChoices.PriceOrder order : List.of(DiningChoices.PriceOrder.WITHIN_CAP_FIRST,
                        DiningChoices.PriceOrder.CHEAPEST_FIRST)) {
                    Evaluated now = valid.get(i);
                    if (isOverLimit(input, now)) {
                        Evaluated cheaper = evaluated(input, frame, pace, now.plan(), candidates, rankedLodging,
                                now.warnings(), order);
                        valid.set(i, isCheaper(cheaper, now) ? cheaper : now);
                    }
                }
                Set<UUID> tried = new HashSet<>();
                while (isOverLimit(input, valid.get(i))) {
                    Evaluated now = valid.get(i);
                    ScheduledPlan plan = TicketReducer.next(valid.stream().map(Evaluated::plan).toList(), i, tried,
                            id -> PlanCostInputs.ticketPrice(candidates.get(id)).amountVnd(),
                            (k, day) -> replacementsFor(day, drafts.get(k), input, candidates), replace,
                            interestMatcher(input, candidates), id -> point(candidates.get(id)))
                            .map(TicketReducer.Change::plan).orElse(null);
                    if (plan == null) {
                        break;
                    }
                    PlanValidator.ValidationResult result = validate(frame, plan, input, pace, candidates);
                    if (!result.isValid()) {
                        continue;
                    }
                    Evaluated cheaper = evaluated(input, frame, pace, plan, candidates, rankedLodging, result.warnings(),
                            now.mealOrder());
                    if (isCheaper(cheaper, now)) {
                        valid.set(i, cheaper);
                        swapped++;
                    }
                }
            }
        }
        return swapped;
    }

    private static boolean isOverLimit(PlanningInput input, Evaluated option) {
        return BudgetLimit.exceeds(option.cost().totalVnd(), input.budgetVnd(), option.pace());
    }

    /** Tổng giảm thật, không phải vì có thêm bữa chưa biết giá (FR-T160-5). */
    private static boolean isCheaper(Evaluated a, Evaluated b) {
        return a.cost().totalVnd() < b.cost().totalVnd() && unpricedMeals(a) <= unpricedMeals(b);
    }

    private static long unpricedMeals(Evaluated option) {
        return option.stay().diningByDay().stream().flatMap(List::stream).filter(DiningChoices.Choice::usedForCost)
                .filter(c -> !c.place().hasPrice(Place.PriceUnit.PER_PERSON)).count();
    }

    /** Nơi vừa thay có chặng bị nguồn tuyến báo lỗi (BUG-014): nhận thì chặng đang có giờ thật thành chưa xác định. */
    private static boolean gainsFailedLeg(ScheduledPlan.Day before, ScheduledPlan.Day after,
                                          PlaceTable candidates, JobRoutes jobRoutes) {
        if (jobRoutes == null) {
            return false;
        }
        Set<UUID> old = before.activities().stream().map(a -> a.place().id())
                .collect(java.util.stream.Collectors.toSet());
        List<ScheduledPlan.Activity> acts = after.activities();
        for (int i = 1; i < acts.size(); i++) {
            UUID from = acts.get(i - 1).place().id();
            UUID to = acts.get(i).place().id();
            if ((!old.contains(from) || !old.contains(to)) && candidates.get(from) != null && candidates.get(to) != null
                    && jobRoutes.isFailed(candidates.get(from), candidates.get(to))) {
                return true;
            }
        }
        return false;
    }

    /** Số hoạt động đổi địa điểm; chỉ ghi log. */
    private static int changedPlaces(List<PaceSelector.Assigned> before, List<PaceSelector.Assigned> after) {
        int changed = 0;
        for (int i = 0; i < before.size(); i++) {
            Set<ScheduledPlan.Activity> old = before.get(i).plan().days().stream()
                    .flatMap(d -> d.activities().stream()).collect(java.util.stream.Collectors.toSet());
            changed += (int) after.get(i).plan().days().stream().flatMap(d -> d.activities().stream())
                    .filter(a -> !old.contains(a)).count();
        }
        return changed;
    }

    /** Dự định nhịp cho từng phương án rồi cắt nơi vượt trần (TASK-138 FR-T138-2); trả số nơi đã cắt. */
    private int trimToIntendedPaces(PaceSelector paces, TripFrame frame, PlanningInput input, List<Draft> drafts,
                                    LegTimes legTimes) {
        List<OptionPace> intended = PaceSelector.intended(drafts.stream().map(Draft::plan).toList());
        int cut = 0;
        for (int i = 0; i < drafts.size(); i++) {
            Draft draft = drafts.get(i);
            ScheduledPlan plan = paces.trim(draft.plan(), intended.get(i), rescheduler(frame, input, draft, legTimes));
            // Nơi bị cắt không còn trong phương án ⇒ không tính khi so với phương án khác.
            Set<UUID> gone = scheduledPlaces(draft.plan());
            gone.removeAll(scheduledPlaces(plan));
            Set<UUID> placeIds = new HashSet<>(draft.placeIds());
            placeIds.removeAll(gone);
            cut += placeCount(draft.plan()) - placeCount(plan);
            drafts.set(i, new Draft(draft.optionIndex(), plan, placeIds, draft.extras(), draft.inserted(),
                    draft.selections(), intended.get(i)));
        }
        return cut;
    }

    /**
     * Xếp lại giờ các nơi còn lại của một ngày đã cắt (TASK-138 §6.2), giữ thứ tự đang có, buổi AI đã đặt và id hoạt
     * động. Địa điểm được chèn không có buổi AI đặt ⇒ lấy buổi theo giờ đang có.
     */
    private UnaryOperator<ScheduledPlan.Day> rescheduler(TripFrame frame, PlanningInput input, Draft draft,
                                                         LegTimes legTimes) {
        return day -> {
            DaySelection chosen = draft.selections().get(day.dayIndex() - 1);
            List<SchedulablePlace> kept = new ArrayList<>();
            List<DaySlot> slots = new ArrayList<>();
            List<UUID> activityIds = new ArrayList<>();
            List<ScheduledPlan.Activity> retained = new ArrayList<>();
            for (ScheduledPlan.Activity a : day.activities()) {
                if (a.isRetained()) {
                    retained.add(a);
                    continue;
                }
                kept.add(a.place());
                slots.add(slotOf(chosen, a));
                activityIds.add(a.id());
            }
            // Các ngày xếp độc lập ⇒ để trống ngày khác. Có nơi không xếp được thì bản này bị bỏ, nên id luôn đúng nơi.
            List<DaySelection> days = new ArrayList<>();
            for (int i = 1; i <= input.calendarDays(); i++) {
                days.add(i == day.dayIndex()
                        ? new DaySelection(day.destinationId(), kept, chosen.legMinutesBefore(), day.intercityLeg(),
                        slots)
                        : new DaySelection(day.destinationId(), List.of(), Map.of(), null));
            }
            return scheduler.schedule(frame, days, unknownLegBufferMinutes, activityIds.iterator()::next,
                    Map.of(day.date(), retained), legTimes).days().get(day.dayIndex() - 1);
        };
    }

    /** Buổi AI đặt cho địa điểm; địa điểm được chèn không có ⇒ theo giờ đang có. */
    private static DaySlot slotOf(DaySelection chosen, ScheduledPlan.Activity a) {
        for (int i = 0; i < chosen.places().size(); i++) {
            if (chosen.places().get(i).id().equals(a.place().id())) {
                return chosen.slots().get(i);
            }
        }
        return slotAt(a.startTime());
    }

    private static DaySlot slotAt(LocalTime start) {
        return !start.isBefore(DaySlot.EVENING.earliestStart()) ? DaySlot.EVENING
                : !start.isBefore(DaySlot.AFTERNOON.earliestStart()) ? DaySlot.AFTERNOON : DaySlot.MORNING;
    }

    /** Địa điểm khớp ít nhất một sở thích; chuyến không có sở thích ⇒ mọi địa điểm như nhau (TASK-138 §6.2). */
    private static Predicate<UUID> interestMatcher(PlanningInput input, PlaceTable candidates) {
        if (input.interests().isEmpty()) {
            return id -> true;
        }
        return id -> {
            Place place = candidates.get(id);
            return place != null && place.interestTags() != null
                    && place.interestTags().stream().anyMatch(input.interests()::contains);
        };
    }

    private static int placeCount(ScheduledPlan plan) {
        return plan.days().stream().mapToInt(OptionPace::placesIn).sum();
    }

    /** Nhịp dự định, nhịp thật và số nơi của từng phương án, để ghi log; không có id hay tên địa điểm. */
    private static List<String> paceSummary(List<Draft> drafts, List<PaceSelector.Assigned> assigned) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < drafts.size(); i++) {
            int index = i;
            Draft draft = drafts.get(i);
            out.add(draft.pace().value() + "->" + assigned.stream().filter(a -> a.index() == index).findFirst()
                    .map(a -> a.pace().value() + ":" + placeCount(a.plan()))
                    .orElse("none:" + placeCount(draft.plan())));
        }
        return out;
    }

    private static GenerationRunLog.OptionViolations violations(Draft draft, PlanValidator.ValidationResult result) {
        return new GenerationRunLog.OptionViolations(draft.optionIndex(), result.violations().stream()
                .map(v -> v.type().value()).distinct().toList());
    }

    private static Set<UUID> scheduledPlaces(ScheduledPlan plan) {
        return plan.days().stream().flatMap(d -> d.activities().stream()).map(a -> a.place().id())
                .collect(java.util.stream.Collectors.toSet());
    }

    /** Có ngày đang có hoạt động mà bản mới thì không. */
    private static boolean losesDay(ScheduledPlan before, ScheduledPlan after) {
        for (int i = 0; i < before.days().size(); i++) {
            if (!before.days().get(i).activities().isEmpty() && after.days().get(i).activities().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Chèn địa điểm dự phòng vào khoảng trống giữa ngày của mọi phương án (TASK-042), rồi mới tới cuối ngày (TASK-104),
     * để lấp cuối ngày không đổi kết quả lấp giữa ngày. Xong mọi phương án mới lấp phần còn trống bằng địa điểm trong
     * danh mục (TASK-105), để địa điểm AI đề xuất luôn được dùng trước. Ngày đủ trần của nhịp dự định thì không chèn
     * (TASK-138 FR-T138-3).
     */
    private FillCounts fillGaps(TripFrame frame, PlanningInput input, List<Draft> drafts, boolean enoughPlaces,
                                PaceSelector paces, PlaceTable candidates, LegTimes legTimes,
                                boolean routesAvailable, Supplier<UUID> activityIds) {
        LegTimes estimate = lowerBound(candidates, routesAvailable);
        int midDay = fillEach(drafts, enoughPlaces, (draft, others) -> GapFiller.fill(frame, draft.plan(), draft.extras(),
                paces.caps(draft.plan(), draft.pace()), unknownLegBufferMinutes, estimate, legTimes,
                draft.placeIds(), others, activityIds));
        int dayEnd = fillEach(drafts, enoughPlaces, (draft, others) -> GapFiller.fillDayEnds(frame, draft.plan(), draft.extras(),
                paces.caps(draft.plan(), draft.pace()), draft.inserted(), unknownLegBufferMinutes, estimate,
                legTimes, draft.placeIds(), others, activityIds));
        int catalog = fillEach(drafts, enoughPlaces, (draft, others) -> GapFiller.fillFromCatalog(frame, draft.plan(),
                catalog(input, draft.plan(), candidates), paces.caps(draft.plan(), draft.pace()), draft.inserted(),
                unknownLegBufferMinutes, estimate, legTimes, draft.placeIds(), others, activityIds));
        return new FillCounts(midDay, dayEnd, catalog);
    }

    /**
     * Áp một lượt chèn cho từng phương án, theo thứ tự AI trả. Bản đã chèn trùng hệt lịch của phương án khác ⇒ giữ bản
     * trước lượt này, để không mất phương án nào (BRULE-ATP-10).
     *
     * @return số địa điểm đã chèn
     */
    private static int fillEach(List<Draft> drafts, boolean enoughPlaces, GapFill fill) {
        int count = 0;
        for (int i = 0; i < drafts.size(); i++) {
            Draft draft = drafts.get(i);
            List<Draft> others = new ArrayList<>(drafts);
            others.remove(i);
            GapFiller.Result filled = fill.apply(draft, placesToDifferFrom(others, enoughPlaces));
            if (filled.inserted().isEmpty() || others.stream()
                    .anyMatch(o -> scheduleKey(o.plan()).equals(scheduleKey(filled.plan())))) {
                continue;
            }
            Set<UUID> placeIds = new HashSet<>(draft.placeIds());
            placeIds.addAll(filled.inserted());
            Set<UUID> inserted = new HashSet<>(draft.inserted());
            inserted.addAll(filled.inserted());
            drafts.set(i, new Draft(draft.optionIndex(), filled.plan(), placeIds, draft.extras(), inserted,
                    draft.selections(), draft.pace()));
            count += filled.inserted().size();
        }
        return count;
    }

    /** Không đủ địa điểm để làm khác ⇒ rỗng: được dùng lại tự do (TASK-139 FR-T139-6). */
    private static List<Set<UUID>> placesToDifferFrom(List<Draft> others, boolean enoughPlaces) {
        return enoughPlaces ? others.stream().map(Draft::placeIds).toList() : List.of();
    }

    /** Cận dưới thời gian chặng để loại sớm địa điểm; không tính tuyến thì mọi chặng dùng khoảng đệm. */
    private static LegTimes lowerBound(PlaceTable candidates, boolean routesAvailable) {
        return routesAvailable ? (a, b) -> optimisticMinutes(candidates.get(a.id()), candidates.get(b.id()))
                : LegTimes.UNKNOWN;
    }

    /**
     * Cận dưới thời gian chặng theo đường chim bay, chỉ để loại sớm địa điểm chắc chắn không vừa mà không gọi tuyến
     * (TASK-042 §6); không hiển thị, không dùng để xếp giờ. Thiếu toạ độ ⇒ {@code null}.
     */
    private static Integer optimisticMinutes(Place from, Place to) {
        DayOrderOptimizer.Point a = point(from);
        DayOrderOptimizer.Point b = point(to);
        return a == null || b == null ? null
                : (int) (DayOrderOptimizer.pathMeters(List.of(a, b)) / OPTIMISTIC_METERS_PER_MINUTE);
    }

    private static long millisSince(long startedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }

    /** Gắn ID bị loại, vi phạm, độ trễ các bước vào lần gọi có đầu ra được dùng (FR-T037-3, FR-T041-6). */
    private static GenerationRunLog finalLog(List<GenerationRunLog.Attempt> attempts, int chosenAttempt,
                                             List<RejectedPlace> rejected,
                                             List<GenerationRunLog.OptionViolations> violations,
                                             Map<String, Long> stepMillis) {
        List<GenerationRunLog.Attempt> out = new ArrayList<>(attempts);
        int index = chosenAttempt - 1;
        GenerationRunLog.Attempt a = out.get(index);
        Map<String, Long> latency = new LinkedHashMap<>(a.latencyMs());
        latency.putAll(stepMillis);
        out.set(index, a.withOutcome(rejected.stream()
                .map(r -> new GenerationRunLog.Rejected(r.placeId(), r.dayIndex(), r.reason().value()))
                .toList(), violations, latency));
        return new GenerationRunLog(out);
    }

    /**
     * Chặng nội thành cho mỗi cặp hoạt động liền nhau trong ngày, theo giờ bắt đầu (TASK-030 FR-T030-8, FR-T030-9);
     * cùng kết quả tuyến bộ xếp giờ đã dùng.
     */
    private List<List<IntracityLeg>> intracityLegs(ScheduledPlan plan, PlaceTable candidates,
                                                   JobRoutes jobRoutes) {
        if (jobRoutes == null) {
            return List.of();
        }
        List<List<IntracityLeg>> out = new ArrayList<>();
        for (ScheduledPlan.Day day : plan.days()) {
            List<ScheduledPlan.Activity> acts = day.activities().stream()
                    .sorted(Comparator.comparing(ScheduledPlan.Activity::startTime)
                            .thenComparing(ScheduledPlan.Activity::endTime))
                    .toList();
            List<IntracityLeg> legs = new ArrayList<>();
            for (int k = 1; k < acts.size(); k++) {
                ScheduledPlan.Activity a = acts.get(k - 1);
                ScheduledPlan.Activity b = acts.get(k);
                JobRoutes.Leg leg = jobRoutes.leg(candidates.get(a.place().id()), candidates.get(b.place().id()));
                RouteProfile profile = JobRoutes.profileOf(leg.mode());
                legs.add(new IntracityLeg(a.id(), b.id(), leg.mode(), leg.minutes(), leg.meters(), leg.available(),
                        routes.sourceName(profile), routes.sourceUpdatedAt(profile),
                        jobRoutes.polyline(candidates.get(a.place().id()), candidates.get(b.place().id()))));
            }
            out.add(legs);
        }
        return out;
    }

    /**
     * Địa điểm của một lượt tạo (TASK-179 §6.2). {@code catalog}: nơi có sẵn, là nơi duy nhất được chọn, gửi AI hay xếp hạng.
     * {@code all}: thêm nơi tự thêm đang giữ lại, chỉ để tra theo id (chặng, toạ độ, giá).
     */
    private record PlaceTable(Map<UUID, Place> catalog, Map<UUID, Place> all) {

        static PlaceTable of(Map<UUID, Place> catalog, List<RetainedActivity> retained) {
            Map<UUID, Place> all = new HashMap<>(catalog);
            retained.stream().filter(RetainedActivity::isCustom).forEach(r -> all.put(r.placeId(), r.customPlace()));
            return new PlaceTable(catalog, all);
        }

        Place get(UUID id) {
            return all.get(id);
        }

        Collection<Place> choosable() {
            return catalog.values();
        }

        /** {@code null} khi không phải nơi có sẵn. */
        Place choosable(UUID id) {
            return catalog.get(id);
        }
    }

    private Map<UUID, Place> loadCandidates(PlanningInput input) {
        Map<UUID, Place> out = new LinkedHashMap<>();
        for (UUID destinationId : input.destinationIds()) {
            List<Place> ofDestination = places.placesOf(destinationId);
            if (ofDestination.stream().noneMatch(p -> p.type() == PlaceType.ATTRACTION)) {
                throw new PlanGenerationException(Failure.PLACE_DATA_UNAVAILABLE,
                        "no attraction for destination " + destinationId);
            }
            ofDestination.forEach(p -> out.put(p.id(), p));
        }
        return out;
    }

    /**
     * Gọi AI thêm đúng một lần khi đầu ra đầu tiên xếp thử không được phương án nào. Thiếu nhịp hay trùng địa điểm thì
     * không gọi thêm (TASK-144 FR-T144-5, Q3 (a)). Lần hai lỗi hoặc cũng không ra phương án nào ⇒ giữ lần đầu. Xếp thử
     * không gọi tuyến.
     */
    private ModelReply againIfNoOption(ModelReply first, PlannerRequest request, Runnable beforeModelCall,
                                       List<GenerationRunLog.Attempt> attempts, Trial trial) {
        if (first.attempt() >= MAX_ATTEMPTS || first.nanos() > MAX_FIRST_CALL_NANOS) {
            return first;
        }
        int firstPaces = trial.paces(first.response());
        if (firstPaces < trial.reachablePaces()) {
            log.info("plan pipeline paces tripId={} paces={} reachablePaces={}", trial.input().tripId(), firstPaces,
                    trial.reachablePaces());
        }
        if (firstPaces > 0 || trial.reachablePaces() == 0) {
            return first;
        }
        ModelReply second;
        try {
            second = callOnce(request.withPreviousOptions(trial.placeSets(first.response()).stream()
                    .map(s -> List.copyOf(s)).toList()), request.calendarDays(), first.attempt() + 1, beforeModelCall,
                    attempts);
        } catch (ModelCallFailed e) {
            return first;
        }
        int secondPaces = trial.paces(second.response());
        log.info("plan pipeline second call tripId={} paces=0->{} chosenAttempt={}", trial.input().tripId(),
                secondPaces, secondPaces > 0 ? second.attempt() : first.attempt());
        return secondPaces > 0 ? second : first;
    }

    private static List<DayChoice> sortedDays(OptionChoice option) {
        return option.days().stream().sorted(Comparator.comparingInt(DayChoice::dayIndex)).toList();
    }

    /** Cùng lựa chọn, bỏ địa điểm dự phòng: so trùng giữa các phương án không tính {@code extra} (FR-T042-5). */
    private static List<DayChoice> mainPlaces(List<DayChoice> days) {
        return days.stream().map(d -> new DayChoice(d.dayIndex(), d.morning(), d.afternoon(), d.evening())).toList();
    }

    private static Set<UUID> placeIds(List<DaySelection> selections) {
        Set<UUID> ids = new LinkedHashSet<>();
        selections.forEach(d -> d.places().forEach(p -> ids.add(p.id())));
        return ids;
    }

    /** Đầu ra AI đúng schema, lần gọi thứ {@code attempt} (từ 1), mất {@code nanos}. */
    private record ModelReply(PlannerResponse response, int attempt, long nanos) {
    }

    /** Một lần gọi AI hỏng (lỗi dịch vụ hoặc sai schema), đã ghi vào {@code attempts}; {@code error} là lỗi gốc. */
    private static final class ModelCallFailed extends Exception {
        private final RuntimeException error;

        ModelCallFailed(RuntimeException error) {
            super(error);
            this.error = error;
        }
    }

    /** Xếp thử đầu ra AI để biết có phương án nào không: không gọi tuyến, không dùng nguồn id thật, không ghi ID bị loại. */
    private final class Trial {
        private final PlanningInput input;
        private final TripFrame frame;
        private final List<UUID> dayDestinations;
        private final PlaceTable candidates;
        private final Set<UUID> retainedPlaceIds;
        private final Map<IntercityLegLookup.Pair, IntercityLegLookup.Leg> intercity;
        private final int reachablePaces;

        Trial(PlanningInput input, TripFrame frame, List<UUID> dayDestinations, PlaceTable candidates,
              Set<UUID> retainedPlaceIds, Map<IntercityLegLookup.Pair, IntercityLegLookup.Leg> intercity,
              int reachablePaces) {
            this.input = input;
            this.frame = frame;
            this.dayDestinations = dayDestinations;
            this.candidates = candidates;
            this.retainedPlaceIds = retainedPlaceIds;
            this.intercity = intercity;
            this.reachablePaces = reachablePaces;
        }

        PlanningInput input() {
            return input;
        }

        private List<DaySelection> select(List<DayChoice> days) {
            return selections(days, dayDestinations, candidates, retainedPlaceIds, new ArrayList<>(),
                    input.intercityTransport(), intercity);
        }

        /** Bộ địa điểm của từng phương án sau khi lọc ID, theo thứ tự AI trả. */
        List<Set<UUID>> placeSets(PlannerResponse response) {
            List<Set<UUID>> out = new ArrayList<>();
            for (OptionChoice option : response.options()) {
                out.add(placeIds(select(sortedDays(option))));
            }
            return out;
        }

        int reachablePaces() {
            return reachablePaces;
        }

        /** Số nhịp gắn được khi mọi chặng nội thành chưa xác định, chưa lấp khoảng trống (§6.4). */
        int paces(PlannerResponse response) {
            int[] n = {0};
            Supplier<UUID> trialIds = () -> new UUID(0L, ++n[0]);
            Set<List<List<Object>>> seenPlans = new HashSet<>();
            List<Draft> drafts = new ArrayList<>();
            for (OptionChoice option : response.options()) {
                List<DaySelection> selections = withinSlotOrder(frame, input, select(sortedDays(option)), candidates,
                        new int[1]);
                ScheduledPlan plan = scheduler.schedule(frame, selections, unknownLegBufferMinutes, trialIds,
                        retainedActivities(input, candidates, trialIds), LegTimes.UNKNOWN);
                if (seenPlans.add(scheduleKey(plan))) {
                    drafts.add(new Draft(drafts.size() + 1, plan, Set.of(), List.of(), Set.of(), selections, null));
                }
            }
            PaceSelector paces = new PaceSelector(frame, unknownLegBufferMinutes, interestMatcher(input, candidates),
                    id -> point(candidates.get(id)));
            trimToIntendedPaces(paces, frame, input, drafts, LegTimes.UNKNOWN);
            List<PaceSelector.Candidate> toAssign = new ArrayList<>();
            for (int i = 0; i < drafts.size(); i++) {
                Draft draft = drafts.get(i);
                if (validator.validate(frame, draft.plan(), input.retained()).isValid()) {
                    toAssign.add(new PaceSelector.Candidate(i, draft.pace(), draft.plan(),
                            rescheduler(frame, input, draft, LegTimes.UNKNOWN)));
                }
            }
            return (int) paces.assign(toAssign).stream()
                    .filter(a -> validator.validate(frame, a.plan(), input.retained()).isValid()).count();
        }
    }

    /** Địa điểm tham quan có thời lượng, không tính địa điểm đang giữ, theo điểm đến (TASK-139 §6.2). */
    private static Map<UUID, Integer> usablePlaces(PlaceTable candidates, Set<UUID> retainedPlaceIds) {
        Map<UUID, Integer> usable = new HashMap<>();
        candidates.choosable().stream()
                .filter(p -> p.type() == PlaceType.ATTRACTION && !retainedPlaceIds.contains(p.id())
                        && p.visitDuration() != null && p.visitDuration().status() == DataStatus.KNOWN)
                .forEach(p -> usable.merge(p.destinationId(), 1, Integer::sum));
        return usable;
    }

    /** Số nơi mục tiêu của từng ngày: trần của ba nhịp trừ nơi giữ lại (FR-T139-1). */
    private List<OptionDiversity.DayTarget> dayTargets(PlanningInput input, TripFrame frame,
                                                       List<UUID> dayDestinations, PlaceTable candidates,
                                                       Map<IntercityLegLookup.Pair, IntercityLegLookup.Leg> intercity) {
        Map<LocalDate, List<ScheduledPlan.Activity>> retained = retainedActivities(input, candidates,
                () -> new UUID(0L, 0L));
        List<OptionDiversity.DayTarget> out = new ArrayList<>();
        for (int i = 1; i <= dayDestinations.size(); i++) {
            ScheduledPlan.Day day = new ScheduledPlan.Day(frame.dateOf(i), i, dayDestinations.get(i - 1),
                    retained.getOrDefault(frame.dateOf(i), List.of()),
                    intercityLegBefore(i, dayDestinations, input.intercityTransport(), intercity));
            out.add(new OptionDiversity.DayTarget(day.destinationId(), Arrays.stream(OptionPace.values())
                    .map(p -> p.capOf(frame, day, unknownLegBufferMinutes) - OptionPace.placesIn(day)).toList()));
        }
        return out;
    }

    /** Một lần gọi AI, kiểm schema và ghi vào {@code attempts}; lỗi của {@code beforeModelCall} giữ nguyên ra ngoài. */
    private ModelReply callOnce(PlannerRequest request, int calendarDays, int attempt, Runnable beforeModelCall,
                                List<GenerationRunLog.Attempt> attempts) throws ModelCallFailed {
        List<UUID> candidateIds = request.candidates().stream().map(PlannerModel.Candidate::id).toList();
        beforeModelCall.run();
        long called = nanoClock.getAsLong();
        PlannerResponse response = null;
        RuntimeException error;
        try {
            response = model.plan(request);
            if (isWellFormed(response, calendarDays)) {
                long nanos = nanoClock.getAsLong() - called;
                attempts.add(attempt(attempt, candidateIds, response, null, nanos));
                return new ModelReply(response, attempt, nanos);
            }
            error = new IllegalStateException("AI output does not match schema");
        } catch (RuntimeException e) {
            error = e;
        }
        attempts.add(attempt(attempt, candidateIds, null, errorOf(error, response), nanoClock.getAsLong() - called));
        log.warn("planner model attempt {} failed: {}", attempt, error.getClass().getSimpleName());
        throw new ModelCallFailed(error);
    }

    private ModelReply callModel(PlannerRequest request, int calendarDays, Runnable beforeModelCall,
                                 List<GenerationRunLog.Attempt> attempts) {
        RuntimeException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return callOnce(request, calendarDays, attempt, beforeModelCall, attempts);
            } catch (ModelCallFailed e) {
                last = e.error;
            }
            if (last instanceof PlannerModel.PlannerModelException pme) {
                if (!pme.isRetryable()) {
                    break; // AC-AI-03.1: chỉ thử lại lỗi mạng, 5xx, sai schema
                }
                if (attempt < MAX_ATTEMPTS) {
                    waitBeforeRetry(); // BUG-008: nhà cung cấp quá tải ⇒ gọi lại ngay thường gặp lại 503
                }
            }
        }
        throw new PlanGenerationException(Failure.AI_UNAVAILABLE, last.getClass().getSimpleName());
    }

    private GenerationRunLog.Attempt attempt(int n, List<UUID> candidateIds, PlannerResponse output, String error,
                                             long nanos) {
        return new GenerationRunLog.Attempt(n, model.promptVersion(), model.modelId(), candidateIds, output, error,
                error == null ? GenerationRunLog.Status.SUCCEEDED : GenerationRunLog.Status.FAILED,
                Map.of("model", TimeUnit.NANOSECONDS.toMillis(nanos)), List.of(), List.of());
    }

    /**
     * Thông điệp lỗi để lưu: lỗi của adapter đã chuẩn hoá mã, không chứa chữ của phản hồi (GeminiPlannerModel);
     * lỗi khác chỉ lưu tên lớp. Tối đa 128 ký tự (cột {@code error}).
     */
    private static String errorOf(RuntimeException e, PlannerResponse response) {
        String message;
        if (e instanceof PlannerModel.PlannerModelException pme && pme.getMessage() != null) {
            message = pme.getMessage();
        } else if (response != null) {
            message = "output does not match schema";
        } else {
            message = e.getClass().getSimpleName();
        }
        return message.length() <= 128 ? message : message.substring(0, 128);
    }

    /** Chờ {@code retryDelayMillis}; job bị huỷ (ngắt luồng) ⇒ giữ cờ ngắt, báo AI không dùng được. */
    private void waitBeforeRetry() {
        if (retryDelayMillis <= 0) {
            return;
        }
        try {
            sleeper.sleep(retryDelayMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PlanGenerationException(Failure.AI_UNAVAILABLE, "interrupted while waiting to retry");
        }
    }

    /** Schema §5.2: 1–3 phương án, mỗi phương án đúng {@code calendarDays} ngày, mỗi ngày 1..n đúng một lần. */
    static boolean isWellFormed(PlannerResponse response, int calendarDays) {
        if (response == null || response.options() == null || response.options().isEmpty()
                || response.options().size() > PaceSelector.MAX_OPTIONS) {
            return false;
        }
        for (OptionChoice option : response.options()) {
            if (option == null || option.days() == null || option.days().size() != calendarDays) {
                return false;
            }
            Set<Integer> indexes = new HashSet<>();
            for (DayChoice day : option.days()) {
                if (day == null || day.dayIndex() < 1 || day.dayIndex() > calendarDays || !indexes.add(day.dayIndex())
                        || day.morning() == null || day.afternoon() == null || day.evening() == null) {
                    return false;
                }
            }
        }
        return true;
    }

    private static PlannerRequest request(PlanningInput input, TripFrame frame,
                                          List<OptionDiversity.DayTarget> targets,
                                          PlaceTable candidates) {
        List<PlannerModel.Destination> destinations = input.destinations().stream()
                .map(d -> new PlannerModel.Destination(d.id(), d.name(), d.order()))
                .toList();
        List<PlannerModel.Day> days = new ArrayList<>();
        for (int i = 1; i <= input.calendarDays(); i++) {
            TripFrame.DayWindow w = frame.visitWindowOf(i).orElse(null);
            days.add(new PlannerModel.Day(i, frame.dateOf(i), targets.get(i - 1).destinationId(),
                    w == null ? null : w.start(), w == null ? null : w.end(), PlannerModel.TargetPlaces.of(targets.get(i - 1).places())));
        }
        // Hoạt động giữ lại có thể là quán ăn, nơi ở: vẫn gửi để retained.placeId luôn có trong candidates (TASK-158).
        Set<UUID> sent = input.retained().stream().filter(r -> !r.isCustom()).map(RetainedActivity::placeId)
                .collect(java.util.stream.Collectors.toCollection(HashSet::new));
        sent.addAll(AiCandidates.select(candidates.choosable().stream()
                        .filter(p -> isSelectableByAi(p) && !sent.contains(p.id())).toList(),
                targets.stream().map(OptionDiversity.DayTarget::destinationId).toList(), input.interests()));
        List<Candidate> list = candidates.choosable().stream().filter(p -> sent.contains(p.id()))
                .map(PlanPipeline::candidate).toList();
        return new PlannerRequest(destinations, input.startDate(), input.endDate(), input.calendarDays(), days,
                input.budgetVnd(), input.travelerCountUsed(), input.interests(), input.usePopularPlaces(),
                input.transportMode(), list, retained(input));
    }

    /**
     * Hoạt động giữ lại gửi AI (TASK-024 FR-T024-1): {@code dayIndex} theo ngày lịch trên chuyến đi hiện tại, sắp theo
     * ngày rồi giờ bắt đầu. Chỉ gọi sau {@link #splitDays}, khi mọi ngày đã nằm trong chuyến đi. Nơi tự thêm chỉ gửi khoảng
     * giờ (TASK-179 FR-T179-3).
     */
    private static List<PlannerModel.Retained> retained(PlanningInput input) {
        return input.retained().stream()
                .sorted(Comparator.comparing(RetainedActivity::date).thenComparing(RetainedActivity::startTime)
                        .thenComparing(RetainedActivity::endTime))
                .map(r -> {
                    int dayIndex = dayIndex(input, r);
                    return r.isCustom()
                            ? PlannerModel.Retained.custom(dayIndex, r.date(), r.startTime(), r.endTime())
                            : new PlannerModel.Retained(dayIndex, r.date(), r.placeId(), r.startTime(), r.endTime());
                })
                .toList();
    }

    private static Candidate candidate(Place p) {
        List<Place.DayHours> hours = p.openingHours() != null && p.openingHours().status() == DataStatus.KNOWN
                ? p.openingHours().weekly() : null;
        Integer minutes = p.visitDuration() != null && p.visitDuration().status() == DataStatus.KNOWN
                ? p.visitDuration().minutes() : null;
        Long price = p.price() != null && p.price().status() == DataStatus.KNOWN ? p.price().amountVnd() : null;
        return new Candidate(p.id(), p.destinationId(), p.name(), p.type(), p.interestTags(), hours, minutes, price);
    }

    /**
     * Chia ngày cho điểm đến (FR-T009-3); khi tạo lại, ngày có hoạt động giữ lại phải thuộc điểm đến của nó (TASK-023
     * FR-T023-2). Hoạt động giữ lại ngoài ngày chuyến đi, địa điểm không còn trong dữ liệu của chuyến đi, hai điểm đến
     * cùng một ngày, hoặc không chia được ⇒ {@code PLANNER_NO_OPTION}, chưa gọi AI (⏳ CQ-IT-06 đường (a), FR-T023-6).
     *
     * <p>Nơi tự thêm chỉ được ưu tiên: ngày theo nơi có sẵn trước, rồi thử giữ điểm đến cũ của từng ngày có nơi tự thêm, theo
     * thứ tự ngày; không chia được thì bỏ ràng buộc đó (TASK-179 §6.1).
     */
    private static List<UUID> splitDays(PlanningInput input, PlaceTable candidates) {
        if (input.retained().isEmpty()) {
            return PlanScheduler.splitDays(input.destinationIds(), input.calendarDays());
        }
        Map<Integer, UUID> required = new HashMap<>();
        Map<Integer, UUID> preferred = new TreeMap<>();
        for (RetainedActivity r : input.retained()) {
            Place place = candidates.get(r.placeId());
            if (r.date().isBefore(input.startDate()) || r.date().isAfter(input.endDate()) || place == null) {
                throw retainedConflict();
            }
            int dayIndex = dayIndex(input, r);
            if (r.isCustom()) {
                preferred.putIfAbsent(dayIndex, r.customPlace().destinationId());
                continue;
            }
            UUID previous = required.putIfAbsent(dayIndex, place.destinationId());
            if (previous != null && !previous.equals(place.destinationId())) {
                throw retainedConflict();
            }
        }
        List<UUID> split = PlanScheduler.splitDaysRetaining(input.destinationIds(), input.calendarDays(), required)
                .orElseThrow(PlanPipeline::retainedConflict);
        for (Map.Entry<Integer, UUID> e : preferred.entrySet()) {
            if (required.putIfAbsent(e.getKey(), e.getValue()) != null) {
                continue; // ngày đã theo nơi có sẵn
            }
            Optional<List<UUID>> kept = PlanScheduler.splitDaysRetaining(input.destinationIds(), input.calendarDays(),
                    required);
            if (kept.isEmpty()) {
                required.remove(e.getKey());
            }
            split = kept.orElse(split);
        }
        return split;
    }

    private static int dayIndex(PlanningInput input, RetainedActivity r) {
        return (int) ChronoUnit.DAYS.between(input.startDate(), r.date()) + 1;
    }

    /** Khoá so trùng của lịch đã xếp: mỗi ngày là dãy (địa điểm, giờ bắt đầu, giờ kết thúc, cờ) — bỏ qua id hoạt động. */
    private static List<List<Object>> scheduleKey(ScheduledPlan plan) {
        List<List<Object>> key = new ArrayList<>();
        for (ScheduledPlan.Day day : plan.days()) {
            List<Object> d = new ArrayList<>();
            for (ScheduledPlan.Activity a : day.activities()) {
                d.add(List.of(a.place().id(), a.startTime(), a.endTime(), a.pinned(), a.manuallyEdited()));
            }
            key.add(d);
        }
        return key;
    }

    private static PlanGenerationException retainedConflict() {
        return new PlanGenerationException(Failure.NO_OPTION, "retained activities do not fit the trip");
    }

    /** Hoạt động giữ lại theo ngày, id mới cho từng phương án (A-T023-2), địa điểm lấy từ dữ liệu hiện tại. */
    /**
     * Sắp lại thứ tự trong từng buổi (TASK-040 FR-T040-3): xếp thử thứ tự AI và thứ tự mới bằng
     * {@link LegTimes#UNKNOWN} (không gọi tuyến), rồi chọn theo từng ngày — các ngày xếp độc lập. Nhận thứ tự mới khi số
     * hoạt động có giờ của ngày không ít hơn và tổng quãng đường đường chim bay của ngày ngắn hơn.
     */
    private List<DaySelection> withinSlotOrder(TripFrame frame, PlanningInput input, List<DaySelection> aiOrder,
                                               PlaceTable candidates, int[] reorderedDays) {
        List<DaySelection> proposed = aiOrder.stream().map(d -> proposeOrder(d, candidates)).toList();
        if (proposed.equals(aiOrder)) {
            return aiOrder;
        }
        // Id hoạt động của lần xếp thử bị bỏ; nguồn riêng để không lấy id của phương án thật.
        int[] n = {0};
        Supplier<UUID> trialIds = () -> new UUID(0L, ++n[0]);
        ScheduledPlan ai = scheduler.schedule(frame, aiOrder, unknownLegBufferMinutes, trialIds,
                retainedActivities(input, candidates, trialIds), LegTimes.UNKNOWN);
        ScheduledPlan alt = scheduler.schedule(frame, proposed, unknownLegBufferMinutes, trialIds,
                retainedActivities(input, candidates, trialIds), LegTimes.UNKNOWN);
        List<DaySelection> out = new ArrayList<>(aiOrder.size());
        for (int i = 0; i < aiOrder.size(); i++) {
            DaySelection mine = aiOrder.get(i);
            DaySelection theirs = proposed.get(i);
            boolean better = !theirs.equals(mine)
                    && alt.days().get(i).activities().size() >= ai.days().get(i).activities().size()
                    && dayMeters(theirs, candidates) < dayMeters(mine, candidates);
            if (better) {
                reorderedDays[0]++;
            }
            out.add(better ? theirs : mine);
        }
        return out;
    }

    /** Thứ tự đề xuất của một ngày: sắp trong từng buổi, buổi sau xuất phát từ địa điểm cuối của buổi trước. */
    private static DaySelection proposeOrder(DaySelection day, PlaceTable candidates) {
        List<SchedulablePlace> places = new ArrayList<>(day.places().size());
        List<DaySlot> slots = new ArrayList<>(day.places().size());
        DayOrderOptimizer.Point start = null;
        int from = 0;
        while (from < day.places().size()) {
            DaySlot slot = day.slots().get(from);
            int to = from;
            while (to < day.places().size() && day.slots().get(to) == slot) {
                to++;
            }
            List<SchedulablePlace> group = day.places().subList(from, to);
            List<DayOrderOptimizer.Point> points = group.stream().map(p -> point(candidates.get(p.id()))).toList();
            for (int k : DayOrderOptimizer.order(points, start)) {
                places.add(group.get(k));
                slots.add(slot);
            }
            start = point(candidates.get(places.get(places.size() - 1).id()));
            from = to;
        }
        return new DaySelection(day.destinationId(), places, day.legMinutesBefore(), day.intercityLeg(), slots);
    }

    private static double dayMeters(DaySelection day, PlaceTable candidates) {
        return DayOrderOptimizer.pathMeters(day.places().stream().map(p -> point(candidates.get(p.id()))).toList());
    }

    /** Toạ độ để so thứ tự; thiếu ⇒ {@code null} (không đoán, rule 04). */
    private static DayOrderOptimizer.Point point(Place place) {
        if (place == null || place.coordinates() == null) {
            return null;
        }
        return new DayOrderOptimizer.Point(place.coordinates().lat().doubleValue(),
                place.coordinates().lng().doubleValue());
    }

    private static Map<LocalDate, List<ScheduledPlan.Activity>> retainedActivities(PlanningInput input,
                                                                                   PlaceTable candidates,
                                                                                   Supplier<UUID> activityIds) {
        Map<LocalDate, List<ScheduledPlan.Activity>> out = new HashMap<>();
        for (RetainedActivity r : input.retained()) {
            SchedulablePlace place = PlaceInputMapper.toSchedulable(candidates.get(r.placeId()));
            out.computeIfAbsent(r.date(), d -> new ArrayList<>()).add(new ScheduledPlan.Activity(activityIds.get(),
                    r.date(), r.startTime(), r.endTime(), place, r.pinned(), r.manuallyEdited()));
        }
        return out;
    }

    /**
     * Lọc ID lạ theo điểm đến của từng ngày (AC-BE-22.2), địa điểm trùng hoạt động giữ lại (TASK-023 FR-T023-3) và dựng
     * đầu vào bộ xếp giờ.
     */
    /** Dòng bảng chặng liên tỉnh cho phương tiện của chuyến đi; một truy vấn mỗi job (TASK-036 §6). */
    private Map<IntercityLegLookup.Pair, IntercityLegLookup.Leg> intercityLegs(PlanningInput input,
                                                                             List<UUID> dayDestinations) {
        if (intercityLegs == null || input.intercityTransport() == null) {
            return Map.of();
        }
        return intercityLegs.find(input.intercityTransport(), new java.util.LinkedHashSet<>(dayDestinations));
    }

    /** Loại địa điểm AI được chọn; dùng chung cho danh sách gửi AI và bộ lọc đầu ra. */
    private static boolean isSelectableByAi(Place place) {
        return place.type() == PlaceType.ATTRACTION;
    }

    /** Lý do loại một ID AI trả cho ngày thuộc {@code destination}; {@code null} khi dùng được. */
    private static RejectReason rejectReason(Place place, UUID destination, Set<UUID> retainedPlaceIds) {
        return place == null ? RejectReason.UNKNOWN_PLACE
                : !place.destinationId().equals(destination) ? RejectReason.WRONG_DESTINATION
                : !isSelectableByAi(place) ? RejectReason.NOT_ATTRACTION
                : retainedPlaceIds.contains(place.id()) ? RejectReason.DUPLICATE_RETAINED
                : null;
    }

    /** Điểm tham quan trong danh mục có thể lấp cho từng ngày, theo độ ưu tiên (TASK-105 FR-T105-2); tắt ⇒ rỗng. */
    private List<List<SchedulablePlace>> catalog(PlanningInput input, ScheduledPlan plan,
                                                 PlaceTable candidates) {
        if (!catalogFill) {
            return java.util.Collections.nCopies(plan.days().size(), List.of());
        }
        return plan.days().stream().map(day -> catalogOf(day, input, candidates)).toList();
    }

    /** Như {@link #catalog}, không xét cờ: dùng để thay địa điểm trùng hoặc lặp (TASK-144 FR-T144-2). */
    private static List<SchedulablePlace> catalogOf(ScheduledPlan.Day day, PlanningInput input,
                                                    PlaceTable candidates) {
        Set<UUID> retainedPlaceIds = input.retained().stream().map(RetainedActivity::placeId)
                .collect(java.util.stream.Collectors.toSet());
        return CatalogPlaces.ordered(day, candidates.choosable().stream()
                        .filter(p -> rejectReason(p, day.destinationId(), retainedPlaceIds) == null).toList(),
                candidates.all(), input.interests()).stream().map(PlaceInputMapper::toSchedulable).toList();
    }

    /** Địa điểm dự phòng dùng được của từng ngày, lọc như địa điểm chính (TASK-042 FR-T042-1). */
    private static List<List<SchedulablePlace>> extras(List<DayChoice> days, List<UUID> dayDestinations,
                                                       PlaceTable candidates, Set<UUID> retainedPlaceIds,
                                                       List<RejectedPlace> rejected) {
        List<List<SchedulablePlace>> out = new ArrayList<>();
        for (DayChoice day : days) {
            List<SchedulablePlace> kept = new ArrayList<>();
            for (UUID id : day.extra().subList(0, Math.min(MAX_EXTRAS_PER_DAY, day.extra().size()))) {
                Place place = candidates.choosable(id);
                RejectReason reason = rejectReason(place, dayDestinations.get(day.dayIndex() - 1), retainedPlaceIds);
                if (reason != null) {
                    rejected.add(new RejectedPlace(id, day.dayIndex(), reason));
                } else {
                    kept.add(PlaceInputMapper.toSchedulable(place));
                }
            }
            out.add(kept);
        }
        return out;
    }

    private static List<DaySelection> selections(List<DayChoice> days, List<UUID> dayDestinations,
                                                 PlaceTable candidates, Set<UUID> retainedPlaceIds,
                                                 List<RejectedPlace> rejected,
                                                 com.aitravelplanner.common.domain.TransportMode intercityTransport,
                                                 Map<IntercityLegLookup.Pair, IntercityLegLookup.Leg> intercity) {
        List<DaySelection> out = new ArrayList<>();
        for (DayChoice day : days) {
            UUID destination = dayDestinations.get(day.dayIndex() - 1);
            // Giữ buổi của từng địa điểm theo thứ tự AI trả: sáng → chiều → tối (TASK-039 FR-T039-1).
            List<UUID> ordered = new ArrayList<>(day.morning());
            ordered.addAll(day.afternoon());
            ordered.addAll(day.evening());
            List<DaySlot> orderedSlots = new ArrayList<>(Collections.nCopies(day.morning().size(), DaySlot.MORNING));
            orderedSlots.addAll(Collections.nCopies(day.afternoon().size(), DaySlot.AFTERNOON));
            orderedSlots.addAll(Collections.nCopies(day.evening().size(), DaySlot.EVENING));
            List<SchedulablePlace> kept = new ArrayList<>();
            List<DaySlot> keptSlots = new ArrayList<>();
            for (int k = 0; k < ordered.size(); k++) {
                UUID id = ordered.get(k);
                Place place = candidates.choosable(id);
                RejectReason reason = rejectReason(place, destination, retainedPlaceIds);
                if (reason != null) {
                    rejected.add(new RejectedPlace(id, day.dayIndex(), reason));
                } else {
                    kept.add(PlaceInputMapper.toSchedulable(place));
                    keptSlots.add(orderedSlots.get(k));
                }
            }
            DaySelection.IntercityLeg leg = intercityLegBefore(day.dayIndex(), dayDestinations, intercityTransport,
                    intercity);
            out.add(new DaySelection(destination, kept, Map.of(), leg, keptSlots));
        }
        return out;
    }

    /** Chặng liên tỉnh đầu ngày {@code dayIndex} (từ 1); {@code null} khi ngày trước cùng điểm đến. */
    private static DaySelection.IntercityLeg intercityLegBefore(
            int dayIndex, List<UUID> dayDestinations,
            com.aitravelplanner.common.domain.TransportMode intercityTransport,
            Map<IntercityLegLookup.Pair, IntercityLegLookup.Leg> intercity) {
        UUID destination = dayDestinations.get(dayIndex - 1);
        if (dayIndex == 1 || dayDestinations.get(dayIndex - 2).equals(destination)) {
            return null;
        }
        UUID from = dayDestinations.get(dayIndex - 2);
        IntercityLegLookup.Leg row = intercity.get(new IntercityLegLookup.Pair(from, destination));
        // Thiếu dòng ⇒ giữ phương tiện đã chọn, thời lượng chưa xác định; không thay phương tiện (S17).
        return row == null
                ? new DaySelection.IntercityLeg(from, destination, intercityTransport, null, null, null, null)
                : new DaySelection.IntercityLeg(from, destination, intercityTransport, row.durationMinutes(),
                row.distanceMeters(), row.sourceName(), row.updatedAt());
    }

    /** Quán ăn uống theo ngày của chính phương án: ngày, giờ và toạ độ các hoạt động, bữa có trong ngày (TASK-080). */
    private static List<List<DiningChoices.Choice>> dining(PlanningInput input, TripFrame frame, ScheduledPlan plan,
                                                          PlaceTable candidates,
                                                          DiningChoices.PriceOrder order) {
        List<DiningChoices.Day> days = new ArrayList<>();
        for (ScheduledPlan.Day day : plan.days()) {
            days.add(new DiningChoices.Day(day.destinationId(), day.date(), day.activities().stream()
                    .filter(a -> candidates.get(a.place().id()) != null)
                    .map(a -> new DiningChoices.Stop(candidates.get(a.place().id()).coordinates(), a.startTime(),
                            a.endTime()))
                    .toList(), mealSlots(input, frame, day.dayIndex())));
        }
        return DiningChoices.of(days, candidates.choosable(), input.interests(),
                MealBudget.capPerMeal(input.budgetVnd(), input.travelerCountUsed(), input.calendarDays()),
                order);
    }

    private static MealSlots mealSlots(PlanningInput input, TripFrame frame, int dayIndex) {
        return MealSlots.of(dayIndex, input.calendarDays(), input.departureTime(), input.returnTime(),
                frame.wideDay(), frame.firstDayStartToday());
    }

    /** Chọn quán, nơi ở vừa ngân sách rồi tính chi phí cho một phương án đã xếp giờ (TASK-043, TASK-157). */
    private static Evaluated evaluated(PlanningInput input, TripFrame frame, OptionPace pace, ScheduledPlan plan,
                                       PlaceTable candidates, List<StayChoices.LodgingOptions> rankedLodging,
                                       List<PlanValidator.Warning> warnings, DiningChoices.PriceOrder mealOrder) {
        List<List<DiningChoices.Choice>> dining = dining(input, frame, plan, candidates, mealOrder);
        Function<Map<UUID, Place>, CostEstimate> costWith = costWithLodging(input, frame, plan, candidates,
                dining);
        List<StayChoices.LodgingOptions> lodging = LodgingBudget.choose(rankedLodging,
                plan.days().stream().map(ScheduledPlan.Day::destinationId).toList(),
                chosen -> !costWith.apply(chosen).isOverBudget());
        Map<UUID, Place> first = new HashMap<>();
        lodging.stream().filter(l -> !l.choices().isEmpty())
                .forEach(l -> first.put(l.destinationId(), l.choices().get(0)));
        return new Evaluated(pace, plan, costWith.apply(first), warnings, new StayChoices.Result(lodging, dining),
                mealOrder);
    }

    /**
     * Chi phí theo TASK-010, đầu vào dựng chung với lịch trình đã lưu ({@link PlanCostInputs}, TASK-016), khi mỗi điểm đến
     * dùng nơi ở đã cho (hạng 1 của phương án, TASK-028 FR-T028-4); ăn uống theo quán trưa, tối đang chọn (TASK-080).
     */
    private static Function<Map<UUID, Place>, CostEstimate> costWithLodging(
            PlanningInput input, TripFrame frame, ScheduledPlan plan, PlaceTable candidates,
            List<List<DiningChoices.Choice>> diningByDay) {
        List<PlanCostInputs.DayCost> days = new ArrayList<>();
        for (ScheduledPlan.Day day : plan.days()) {
            days.add(new PlanCostInputs.DayCost(day.destinationId(), day.activities().stream()
                    .map(a -> PlaceInputMapper.ticketPrice(candidates.get(a.place().id()))).toList()));
        }
        Set<com.aitravelplanner.common.domain.TransportMode> modes = input.transportMode() == null ? Set.of()
                : Set.of(input.transportMode());
        Integer travelers = input.isTravelerCountAssumed() ? null : input.travelerCountUsed();
        List<CostCalculator.DayDining> dining = new ArrayList<>();
        for (int i = 0; i < plan.days().size(); i++) {
            List<DiningChoices.Choice> day = i < diningByDay.size() ? diningByDay.get(i) : List.of();
            dining.add(PlanCostInputs.dining(mealSlots(input, frame, plan.days().get(i).dayIndex()),
                    DiningChoices.selected(day, DiningChoices.Meal.LUNCH),
                    DiningChoices.selected(day, DiningChoices.Meal.DINNER)));
        }
        return chosen -> {
            Map<UUID, Price> lodging = new HashMap<>();
            chosen.forEach((destination, place) -> lodging.put(destination, PlanCostInputs.lodgingPrice(place)));
            return CostCalculator.calculate(PlanCostInputs.of(days, lodging, dining, travelers, input.budgetVnd(),
                    modes), input.createdAt());
        };
    }

    private record Evaluated(OptionPace pace, ScheduledPlan plan, CostEstimate cost,
                             List<PlanValidator.Warning> warnings, StayChoices.Result stay,
                             DiningChoices.PriceOrder mealOrder) {
    }

    /** Kết quả pipeline: 1–3 phương án theo thứ tự nhịp đi + ID AI chọn bị loại (dấu vết cho bản ghi chạy AI). */
    public record PipelineResult(List<GeneratedOption> options, List<RejectedPlace> rejected, GenerationRunLog runLog) {

        public PipelineResult {
            options = List.copyOf(options);
            rejected = List.copyOf(rejected);
            runLog = runLog == null ? GenerationRunLog.EMPTY : runLog;
        }

        public PipelineResult(List<GeneratedOption> options, List<RejectedPlace> rejected) {
            this(options, rejected, GenerationRunLog.EMPTY);
        }

        /**
         * Kết quả so theo phương án và địa điểm bị loại; bản ghi chạy AI có độ trễ đo theo đồng hồ nên không tham gia,
         * để cùng đầu vào, cùng đầu ra AI vẫn cho kết quả bằng nhau (tính tất định của pipeline).
         */
        @Override
        public boolean equals(Object o) {
            return o instanceof PipelineResult other && options.equals(other.options)
                    && rejected.equals(other.rejected);
        }

        @Override
        public int hashCode() {
            return Objects.hash(options, rejected);
        }
    }

    public record RejectedPlace(UUID placeId, int dayIndex, RejectReason reason) {
    }

    public enum RejectReason {
        UNKNOWN_PLACE("unknown_place"),
        WRONG_DESTINATION("wrong_destination"),
        NOT_ATTRACTION("not_attraction"),
        /** Địa điểm đã có trong hoạt động giữ lại (TASK-023). */
        DUPLICATE_RETAINED("duplicate_retained");

        private final String value;

        RejectReason(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }
}
