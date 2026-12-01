package com.aitravelplanner.planner.application;

import com.aitravelplanner.costing.domain.CostCalculator;
import com.aitravelplanner.costing.domain.CostCalculator.CostInput;
import com.aitravelplanner.costing.domain.CostCalculator.LodgingStay;
import com.aitravelplanner.costing.domain.CostCalculator.Price;
import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel.Candidate;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.application.PlanGenerationException.Failure;
import com.aitravelplanner.planner.domain.DaySelection;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.PlanRanker;
import com.aitravelplanner.planner.domain.PlanScheduler;
import com.aitravelplanner.planner.domain.PlanStage;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.ScheduledPlan;
import com.aitravelplanner.planner.domain.SchedulablePlace;
import com.aitravelplanner.planner.domain.TripFrame;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Pipeline sinh phương án (FR-BE-22, TASK-011): nạp ứng viên → AI chọn ID → lọc ID lạ → xếp giờ → kiểm → chi phí →
 * xếp hạng. AI chỉ đề xuất; hợp lệ, giờ, chi phí, thứ hạng do code tất định quyết (rule 07). Không I/O ngoài
 * {@link PlaceService} và {@link PlannerModel}; không log yêu cầu/đầu ra AI (AC-AI-04.5).
 */
@Service
public class PlanPipeline {

    private static final Logger log = LoggerFactory.getLogger(PlanPipeline.class);
    /** Thử lại 1 lần khi AI lỗi hoặc sai schema (OQ-22, Bình chốt 01/12/2026). */
    static final int MAX_ATTEMPTS = 2;

    private final PlaceService places;
    private final PlannerModel model;
    private final int unknownLegBufferMinutes;
    private final PlanScheduler scheduler = new PlanScheduler();
    private final PlanValidator validator = new PlanValidator();

    public PlanPipeline(PlaceService places, PlannerModel model,
                        @Value("${app.planner.unknown-leg-buffer-minutes:15}") int unknownLegBufferMinutes) {
        this.places = places;
        this.model = model;
        this.unknownLegBufferMinutes = unknownLegBufferMinutes;
    }

    /**
     * @param stages      nhận giai đoạn theo đúng thứ tự (TASK-015 ghi vào {@code PlanJob.stage})
     * @param activityIds nguồn id hoạt động
     * @throws PlanGenerationException khi không sinh được phương án nào
     */
    public PipelineResult run(PlanningInput input, Consumer<PlanStage> stages, Supplier<UUID> activityIds) {
        Objects.requireNonNull(input, "input");
        stages.accept(PlanStage.ANALYZING_REQUEST);
        TripFrame frame = input.toFrame();
        List<UUID> dayDestinations = PlanScheduler.splitDays(input.destinationIds(), input.calendarDays());

        stages.accept(PlanStage.LOADING_PLACE_DATA);
        Map<UUID, Place> candidates = loadCandidates(input);

        stages.accept(PlanStage.GENERATING_CANDIDATES);
        PlannerResponse response = callModel(request(input, frame, dayDestinations, candidates), input.calendarDays());

        stages.accept(PlanStage.VALIDATING_AND_COSTING);
        List<RejectedPlace> rejected = new ArrayList<>();
        List<Evaluated> valid = new ArrayList<>();
        Set<List<DayChoice>> seen = new HashSet<>();
        for (OptionChoice option : response.options()) {
            List<DayChoice> days = option.days().stream().sorted(Comparator.comparingInt(DayChoice::dayIndex)).toList();
            if (!seen.add(days)) {
                continue; // phương án AI trùng hệt ⇒ giữ một (BRULE-ATP-10)
            }
            List<DaySelection> selections = selections(days, dayDestinations, candidates, rejected);
            ScheduledPlan plan = scheduler.schedule(frame, selections, unknownLegBufferMinutes, activityIds);
            PlanValidator.ValidationResult result = validator.validate(frame, plan);
            if (result.isValid()) {
                valid.add(new Evaluated(plan, cost(input, plan, dayDestinations, candidates), result.warnings()));
            }
        }
        if (valid.isEmpty()) {
            log.info("plan pipeline tripId={} candidates={} rejected={} options=0", input.tripId(), candidates.size(),
                    rejected.size());
            throw new PlanGenerationException(Failure.NO_OPTION, "no option passed the validator");
        }

        List<PlanRanker.RankCandidate> rankInput = new ArrayList<>();
        for (int i = 0; i < valid.size(); i++) {
            rankInput.add(new PlanRanker.RankCandidate(valid.get(i).cost(), i));
        }
        List<GeneratedOption> options = PlanRanker.rank(rankInput).stream()
                .map(r -> {
                    Evaluated e = valid.get(r.candidate().generationOrder());
                    return new GeneratedOption(r.rank(), GeneratedOption.Kind.VALID, e.plan(), e.cost(), e.warnings());
                })
                .toList();
        log.info("plan pipeline tripId={} candidates={} rejected={} options={}", input.tripId(), candidates.size(),
                rejected.size(), options.size());
        return new PipelineResult(options, rejected);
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

    private PlannerResponse callModel(PlannerRequest request, int calendarDays) {
        RuntimeException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                PlannerResponse response = model.plan(request);
                if (isWellFormed(response, calendarDays)) {
                    return response;
                }
                last = new IllegalStateException("AI output does not match schema");
            } catch (RuntimeException e) {
                last = e;
            }
            log.warn("planner model attempt {} failed: {}", attempt, last.getClass().getSimpleName());
        }
        throw new PlanGenerationException(Failure.AI_UNAVAILABLE, last.getClass().getSimpleName());
    }

    /** Schema §5.2: 1–3 phương án, mỗi phương án đúng {@code calendarDays} ngày, mỗi ngày 1..n đúng một lần. */
    static boolean isWellFormed(PlannerResponse response, int calendarDays) {
        if (response == null || response.options() == null || response.options().isEmpty()
                || response.options().size() > PlanRanker.MAX_OPTIONS) {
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

    private static PlannerRequest request(PlanningInput input, TripFrame frame, List<UUID> dayDestinations,
                                          Map<UUID, Place> candidates) {
        List<PlannerModel.Destination> destinations = input.destinations().stream()
                .map(d -> new PlannerModel.Destination(d.id(), d.name(), d.order()))
                .toList();
        List<PlannerModel.Day> days = new ArrayList<>();
        for (int i = 1; i <= input.calendarDays(); i++) {
            TripFrame.DayWindow w = frame.windowOf(i).orElse(null);
            days.add(new PlannerModel.Day(i, frame.dateOf(i), dayDestinations.get(i - 1),
                    w == null ? null : w.start(), w == null ? null : w.end()));
        }
        List<Candidate> list = candidates.values().stream().map(PlanPipeline::candidate).toList();
        return new PlannerRequest(destinations, input.startDate(), input.endDate(), input.calendarDays(), days,
                input.budgetVnd(), input.travelerCountUsed(), input.interests(), input.usePopularPlaces(),
                input.transportMode(), list);
    }

    private static Candidate candidate(Place p) {
        List<Place.DayHours> hours = p.openingHours() != null && p.openingHours().status() == DataStatus.KNOWN
                ? p.openingHours().weekly() : null;
        Integer minutes = p.visitDuration() != null && p.visitDuration().status() == DataStatus.KNOWN
                ? p.visitDuration().minutes() : null;
        Long price = p.price() != null && p.price().status() == DataStatus.KNOWN ? p.price().amountVnd() : null;
        return new Candidate(p.id(), p.destinationId(), p.name(), p.type(), p.interestTags(), hours, minutes, price);
    }

    /** Lọc ID lạ theo điểm đến của từng ngày (AC-BE-22.2) và dựng đầu vào bộ xếp giờ. */
    private static List<DaySelection> selections(List<DayChoice> days, List<UUID> dayDestinations,
                                                 Map<UUID, Place> candidates, List<RejectedPlace> rejected) {
        List<DaySelection> out = new ArrayList<>();
        for (DayChoice day : days) {
            UUID destination = dayDestinations.get(day.dayIndex() - 1);
            List<UUID> ordered = new ArrayList<>(day.morning());
            ordered.addAll(day.afternoon());
            ordered.addAll(day.evening());
            List<SchedulablePlace> kept = new ArrayList<>();
            for (UUID id : ordered) {
                Place place = candidates.get(id);
                RejectReason reason = place == null ? RejectReason.UNKNOWN_PLACE
                        : !place.destinationId().equals(destination) ? RejectReason.WRONG_DESTINATION
                        : place.type() != PlaceType.ATTRACTION ? RejectReason.NOT_ATTRACTION
                        : null;
                if (reason != null) {
                    rejected.add(new RejectedPlace(id, day.dayIndex(), reason));
                } else {
                    kept.add(PlaceInputMapper.toSchedulable(place));
                }
            }
            DaySelection.IntercityLeg leg = null;
            int i = day.dayIndex() - 1;
            if (i > 0 && !dayDestinations.get(i - 1).equals(destination)) {
                leg = new DaySelection.IntercityLeg(dayDestinations.get(i - 1), destination, null);
            }
            out.add(new DaySelection(destination, kept, Map.of(), leg));
        }
        return out;
    }

    /**
     * Chi phí theo TASK-010. Chưa có lựa chọn lưu trú/ăn uống (FR-BE-27, 28) và giá chặng (FR-BE-29) ⇒ các khoản đó
     * là {@code null} — không bịa giá.
     */
    private static CostEstimate cost(PlanningInput input, ScheduledPlan plan, List<UUID> dayDestinations,
                                     Map<UUID, Place> candidates) {
        Price unknown = new Price(null, null);
        List<LodgingStay> lodging = new ArrayList<>();
        int run = 0;
        for (int i = 0; i < dayDestinations.size(); i++) {
            run++;
            boolean last = i == dayDestinations.size() - 1;
            if (last || !dayDestinations.get(i + 1).equals(dayDestinations.get(i))) {
                lodging.add(new LodgingStay(dayDestinations.get(i), run, unknown));
                run = 0;
            }
        }
        List<Price> dining = dayDestinations.stream().map(d -> unknown).toList();
        List<Price> tickets = new ArrayList<>();
        List<Price> legs = new ArrayList<>();
        for (ScheduledPlan.Day day : plan.days()) {
            day.activities().forEach(a -> tickets.add(PlaceInputMapper.ticketPrice(candidates.get(a.place().id()))));
            for (int k = 1; k < day.activities().size(); k++) {
                legs.add(unknown);
            }
        }
        Set<com.aitravelplanner.common.domain.TransportMode> modes = input.transportMode() == null ? Set.of()
                : Set.of(input.transportMode());
        Integer travelers = input.isTravelerCountAssumed() ? null : input.travelerCountUsed();
        return CostCalculator.calculate(new CostInput(input.calendarDays(), travelers, input.budgetVnd(), lodging,
                dining, tickets, legs, modes), input.createdAt());
    }

    private record Evaluated(ScheduledPlan plan, CostEstimate cost, List<PlanValidator.Warning> warnings) {
    }

    /** Kết quả pipeline: 1–3 phương án đã xếp hạng + ID AI chọn bị loại (dấu vết cho bản ghi chạy AI). */
    public record PipelineResult(List<GeneratedOption> options, List<RejectedPlace> rejected) {

        public PipelineResult {
            options = List.copyOf(options);
            rejected = List.copyOf(rejected);
        }
    }

    public record RejectedPlace(UUID placeId, int dayIndex, RejectReason reason) {
    }

    public enum RejectReason {
        UNKNOWN_PLACE("unknown_place"),
        WRONG_DESTINATION("wrong_destination"),
        NOT_ATTRACTION("not_attraction");

        private final String value;

        RejectReason(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }
}
