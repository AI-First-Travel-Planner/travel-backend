package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.account.application.TravelProfileService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.account.domain.TravelProfile;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.costing.application.PlanCostInputs;
import com.aitravelplanner.costing.domain.CostCalculator;
import com.aitravelplanner.costing.domain.CostCalculator.Price;
import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.costing.domain.MealSlots;
import com.aitravelplanner.itinerary.domain.ActivityExtras;
import com.aitravelplanner.itinerary.domain.ActivityExtrasMatcher;
import com.aitravelplanner.itinerary.domain.ActivityWarnings;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryDayRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryLegEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryLegRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.place.api.dto.CoverPhotos;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.application.PlanOptionService;
import com.aitravelplanner.itinerary.domain.ChoiceLists;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.aitravelplanner.planner.domain.DiningRows;
import com.aitravelplanner.planner.domain.TripFrame;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Chọn phương án làm lịch trình (FR-BE-36) và xem lịch trình đã lưu (FR-BE-37) — TASK-016. Gọi {@code trip} (khoá
 * chuyến đi, xoá cờ lệch), {@code planner} (lấy và bỏ phương án), {@code place}, {@code account}, {@code costing}
 * qua service của từng module (rule 03 luật 4).
 */
@Service
public class ItineraryService {

    private static final Logger log = LoggerFactory.getLogger(ItineraryService.class);

    private final TripService trips;
    private final PlanOptionService planOptions;
    private final PlaceService places;
    private final CustomPlaces customPlaces;
    private final TravelProfileService profiles;
    private final ItineraryRepository itineraries;
    private final ItineraryDayRepository days;
    private final ItineraryActivityRepository activities;
    private final ItineraryLegRepository legs;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;
    private boolean daySpread;

    public ItineraryService(TripService trips, PlanOptionService planOptions, PlaceService places,
                            CustomPlaces customPlaces, TravelProfileService profiles,
                            ItineraryRepository itineraries, ItineraryDayRepository days,
                            ItineraryActivityRepository activities, ItineraryLegRepository legs,
                            TransactionTemplate tx, ObjectMapper json, Clock clock) {
        this.trips = trips;
        this.planOptions = planOptions;
        this.places = places;
        this.customPlaces = customPlaces;
        this.profiles = profiles;
        this.itineraries = itineraries;
        this.days = days;
        this.activities = activities;
        this.legs = legs;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Bữa ăn của lịch đã lưu theo khung ngày 07:00–22:00 (TASK-162 §6.4), dùng chung cờ với bước tạo phương án. Mặc định tắt;
     * bật bằng {@code app.planner.day-spread=true}.
     */
    @Autowired
    public void setDaySpread(@Value("${app.planner.day-spread:false}") boolean daySpread) {
        this.daySpread = daySpread;
    }

    /** @param created {@code true} ⇒ vừa lưu (201); {@code false} ⇒ đã chọn đúng phương án này trước đó (200) */
    public record Selection(ItineraryView itinerary, boolean created) {
    }

    /**
     * Một giao dịch (tham gia giao dịch idempotency của người gọi nếu có): khoá chuyến đi → đã chọn đúng phương án
     * này ⇒ trả lịch trình hiện tại → lấy phương án và bỏ mọi phương án của job → ghi/thay lịch trình → xoá cờ lệch.
     * Lỗi ở bất kỳ bước nào ⇒ rollback cả, phương án chờ chọn còn nguyên (TASK-016 §6).
     */
    public Selection select(AccountRef account, String tripId, UUID jobId, UUID optionId) {
        return tx.execute(s -> {
            Trip trip = trips.lockForPlanning(account, tripId);
            ItineraryEntity current = itineraries.findByTripId(trip.id()).orElse(null);
            if (current != null && current.getSourceOptionId().equals(optionId)) {
                return new Selection(view(trips.get(account, tripId), current, account), false);
            }
            PlanOptionService.PickedOption picked = planOptions.takeForSelection(trip.id(), jobId, optionId);
            SelectedOption option = parse(picked.snapshotJson());
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            JsonNode suggestions = option.unscheduledSuggestions();
            ItineraryEntity itinerary = current;
            List<ActivityExtrasMatcher.Old> attached = List.of();
            if (itinerary == null) {
                itinerary = ItineraryEntity.create(UuidV7.next(), trip.id());
            } else {
                suggestions = mergeSuggestions(trip, itinerary, option);
                attached = activities.findAttached(itinerary.getId()).stream().map(ItineraryService::attached).toList();
                days.deleteByItineraryId(itinerary.getId());
            }
            itinerary.select(picked.kind(), picked.optionId(), option.timezone(),
                    write(suggestions), write(option.lodgingOptions()), now);
            itineraries.saveAndFlush(itinerary);
            saveDays(itinerary.getId(), option, attached, now);
            saveCustomDestinations(trip.id(), option, suggestions);
            trips.clearItineraryMismatch(trip.id());
            log.info("itinerary selected tripId={} version={} kind={}", trip.id(), itinerary.getVersion(),
                    picked.kind());
            ItineraryEntity saved = itineraries.findByTripId(trip.id()).orElseThrow();
            return new Selection(view(trips.get(account, tripId), saved, account), true);
        });
    }

    /** Giữ dòng "Chưa xếp giờ" do người dùng thêm ở lịch đang bị thay (TASK-169 §6.4). */
    private JsonNode mergeSuggestions(Trip trip, ItineraryEntity current, SelectedOption option) {
        Set<UUID> destinationIds = new HashSet<>();
        trip.destinations().forEach(st -> destinationIds.add(st.destinationId()));
        Map<UUID, UUID> destinationOf = new HashMap<>();
        places.placesById(destinationIds).values().forEach(p -> destinationOf.put(p.id(), p.destinationId()));
        customPlaces.ofTrip(trip.id()).values().forEach(p -> destinationOf.put(p.id(), p.destinationId()));
        Set<UUID> scheduled = new HashSet<>();
        option.days().forEach(d -> nullSafe(d.activities()).forEach(a -> scheduled.add(a.place().id())));
        return UnscheduledSuggestions.merge(
                UnscheduledSuggestions.read(json, current.getUnscheduledSuggestions()),
                UnscheduledSuggestions.read(json, write(option.unscheduledSuggestions())), scheduled, destinationOf,
                destinationIds, option.days().stream()
                        .map(d -> new UnscheduledSuggestions.PlanDay(d.date(), d.destinationId())).toList());
    }

    /** Nơi tự thêm theo điểm đến của ngày mới trong phương án vừa chọn (TASK-170 §6.1). */
    private void saveCustomDestinations(UUID tripId, SelectedOption option, JsonNode suggestions) {
        Map<UUID, LocalDate> dateByPlace = UnscheduledSuggestions.dates(suggestions);
        Map<LocalDate, UUID> destinationOfDay = new HashMap<>();
        for (SelectedOption.Day d : option.days()) {
            destinationOfDay.put(d.date(), d.destinationId());
            nullSafe(d.activities()).forEach(a -> dateByPlace.merge(a.place().id(), d.date(),
                    (x, y) -> x.isAfter(y) ? x : y));
        }
        customPlaces.saveDestinations(tripId, dateByPlace, destinationOfDay);
    }

    /** Lúc chọn phương án của các chuyến trong lô, một truy vấn; chưa chọn ⇒ không có khoá (TASK-206). */
    public Map<UUID, Instant> selectedAt(Collection<UUID> tripIds) {
        return tripIds.isEmpty() ? Map.of() : itineraries.findByTripIdIn(tripIds).stream()
                .collect(Collectors.toMap(ItineraryEntity::getTripId, ItineraryEntity::getSelectedAt));
    }

    /** Chuyến đi không có / của người khác ⇒ {@code TRIP_NOT_FOUND}; chưa chọn ⇒ {@code ITINERARY_NOT_FOUND}. */
    public ItineraryView get(AccountRef account, String tripId) {
        return tx.execute(s -> {
            // FOR SHARE: chờ lần chọn phương án đang ghi commit, mọi câu đọc sau thấy cùng một lịch trình (review TASK-016).
            Trip trip = trips.lockForRead(account, tripId);
            ItineraryEntity itinerary = itineraries.findByTripId(trip.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_NOT_FOUND));
            return view(trip, itinerary, account);
        });
    }

    private static ActivityExtrasMatcher.Old attached(ItineraryActivityRepository.Attached a) {
        return new ActivityExtrasMatcher.Old(new ActivityExtrasMatcher.Slot(a.getId(), a.getPlaceId(), a.getDate(),
                a.getStart()), new ActivityExtras(a.getNote(), a.getBudgetVnd(), a.getBackupPlaceId()));
    }

    /** @param attached ghi chú, ngân sách riêng, nơi dự phòng của lịch đang bị thay, giữ lại theo nơi (TASK-190) */
    private void saveDays(UUID itineraryId, SelectedOption option, List<ActivityExtrasMatcher.Old> attached,
                          Instant now) {
        Map<UUID, ActivityExtras> kept = attached.isEmpty() ? Map.of() : ActivityExtrasMatcher.match(attached,
                option.days().stream().flatMap(d -> nullSafe(d.activities()).stream()
                        .map(a -> new ActivityExtrasMatcher.Slot(a.id(), a.place().id(), d.date(), a.startTime())))
                        .toList());
        List<ItineraryDayEntity> dayRows = new ArrayList<>();
        List<ItineraryActivityEntity> activityRows = new ArrayList<>();
        List<ItineraryLegEntity> legRows = new ArrayList<>();
        for (SelectedOption.Day d : option.days()) {
            ItineraryDayEntity day = ItineraryDayEntity.of(UuidV7.next(), itineraryId, d.date(), d.dayIndex(),
                    d.destinationId(), d.isIntercityTravelDay(), write(d.diningOptions()));
            dayRows.add(day);
            for (SelectedOption.Activity a : nullSafe(d.activities())) {
                ItineraryActivityEntity row = ItineraryActivityEntity.of(a.id(), day.getId(), a.place().id(),
                        a.startTime(), a.endTime(), a.isPinned(), a.isManuallyEdited(), now);
                if (kept.containsKey(a.id())) {
                    row.attach(kept.get(a.id()), now);
                }
                activityRows.add(row);
            }
            for (SelectedOption.Leg l : nullSafe(d.legs())) {
                legRows.add(ItineraryLegEntity.of(day.getId(), new ItineraryLegEntity.Values(l.id(), l.scope(),
                        l.fromActivityId(), l.toActivityId(), l.fromDestinationId(), l.toDestinationId(),
                        l.transportMode(), intOf(l.duration() == null ? null : l.duration().minutes()),
                        intOf(l.distance() == null ? null : l.distance().meters()),
                        l.cost() == null ? null : l.cost().amountVnd(), l.source().name(), l.source().isEstimate(),
                        l.source().updatedAt(), l.routeStatus(), l.encodedPolyline())));
            }
        }
        days.saveAllAndFlush(dayRows);
        activities.saveAllAndFlush(activityRows);
        legs.saveAllAndFlush(legRows);
    }

    /**
     * Ghép lịch trình đã lưu với dữ liệu địa điểm, cảnh báo, chi phí theo chuyến đi hiện tại (FR-T016-4). Mở cho
     * package: sửa tay (TASK-025) và ghim (TASK-027) trả cùng shape với {@code GET …/itinerary}.
     */
    ItineraryView view(Trip trip, ItineraryEntity itinerary, AccountRef account) {
        return compose(List.of(trip), List.of(itinerary), null).get(trip.id());
    }

    /**
     * Lịch trình hiện tại của nhiều chuyến đi, không kiểm chủ (TASK-054: chuyến được chia sẻ). Chuyến không có lịch
     * trình ⇒ không có khoá. Cùng phép tính chi phí với {@code GET …/itinerary}, đọc theo lô. Lịch trình dựng lỗi
     * (địa điểm bị gỡ, OQ-BE-12) ⇒ ghi vào {@code unreadable}, không làm hỏng cả lô. Phải gọi trong giao dịch.
     */
    Map<UUID, ItineraryView> viewAll(List<Trip> tripList, Set<UUID> unreadable) {
        if (tripList.isEmpty()) {
            return Map.of();
        }
        List<ItineraryEntity> rows = itineraries.findByTripIdIn(tripList.stream().map(Trip::id).toList());
        Map<UUID, Trip> byId = new HashMap<>();
        tripList.forEach(t -> byId.put(t.id(), t));
        return compose(rows.stream().map(i -> byId.get(i.getTripId())).toList(), rows, unreadable);
    }

    /**
     * {@code trips.get(i)} là chuyến của {@code itineraryRows.get(i)}. Mọi truy vấn chạy một lần cho cả lô.
     * {@code unreadable} {@code null} ⇒ lỗi dựng ném ra như cũ; khác ⇒ bỏ chuyến lỗi, ghi id vào đó.
     */
    private Map<UUID, ItineraryView> compose(List<Trip> tripList, List<ItineraryEntity> itineraryRows,
                                             Set<UUID> unreadable) {
        List<UUID> itineraryIds = itineraryRows.stream().map(ItineraryEntity::getId).toList();
        Map<UUID, List<ItineraryDayEntity>> daysByItinerary = new HashMap<>();
        if (!itineraryIds.isEmpty()) {
            days.findByItineraryIdInOrderByDayIndexAsc(itineraryIds).forEach(d -> daysByItinerary
                    .computeIfAbsent(d.getItineraryId(), k -> new ArrayList<>()).add(d));
        }
        List<UUID> dayIds = daysByItinerary.values().stream().flatMap(List::stream).map(ItineraryDayEntity::getId)
                .toList();
        Map<UUID, List<ItineraryActivityEntity>> actsByDay = new HashMap<>();
        Map<UUID, ItineraryActivityEntity> actById = new HashMap<>();
        Map<UUID, List<ItineraryLegEntity.Values>> legsByDay = new HashMap<>();
        if (!dayIds.isEmpty()) {
            for (ItineraryActivityEntity a : activities.findByDayIdInOrderByStartTimeAscEndTimeAsc(dayIds)) {
                actsByDay.computeIfAbsent(a.getDayId(), k -> new ArrayList<>()).add(a);
                actById.put(a.getId(), a);
            }
            legs.findByDayIdIn(dayIds).forEach(l -> legsByDay.computeIfAbsent(l.getDayId(), k -> new ArrayList<>())
                    .add(l.values()));
        }
        Set<UUID> destinationIds = new java.util.LinkedHashSet<>();
        daysByItinerary.values().forEach(list -> list.forEach(d -> destinationIds.add(d.getDestinationId())));
        tripList.forEach(t -> t.destinations().forEach(st -> destinationIds.add(st.destinationId())));
        Map<UUID, Place> placeById = places.placesById(destinationIds);
        Map<UUID, Map<UUID, Place>> customByTrip = customPlaces.ofTrips(tripList.stream().map(Trip::id).toList());
        // Nơi dự phòng ngoài các điểm đến trên: đọc thêm một lần, thường là không có. Chuyến chia sẻ không trả dự phòng
        // nên không đọc
        Map<UUID, Place> otherBackups = unreadable != null ? null : places.placesIncludingRetired(actById.values().stream()
                .map(a -> a.extras().backupPlaceId())
                .filter(id -> id != null && !placeById.containsKey(id)
                        && customByTrip.values().stream().noneMatch(c -> c.containsKey(id)))
                .toList());
        Map<UUID, TravelProfile> profileByAccount = new HashMap<>();
        List<SavedDays> saved = new ArrayList<>();
        for (int i = 0; i < itineraryRows.size(); i++) {
            ItineraryEntity itinerary = itineraryRows.get(i);
            List<ItineraryDayEntity> dayRows = daysByItinerary.getOrDefault(itinerary.getId(), List.of());
            saved.add(new SavedDays(tripList.get(i), dayRows.stream().filter(d -> d.getDayIndex() == 1)
                    .map(ItineraryDayEntity::getDayDate).findFirst().orElse(null), dayRows.size(),
                    ZoneId.of(itinerary.getTimezone()), itinerary.getSelectedAt()));
        }
        Map<UUID, LocalTime> firstDayStarts = firstDayStarts(saved, daySpread);

        Map<UUID, ItineraryView> out = new LinkedHashMap<>();
        for (int i = 0; i < itineraryRows.size(); i++) {
            Trip trip = tripList.get(i);
            ItineraryEntity itinerary = itineraryRows.get(i);
            TravelProfile profile = profileByAccount.computeIfAbsent(trip.accountId(),
                    id -> profiles.get(new AccountRef(id)));
            try {
                out.put(trip.id(), composeOne(trip, itinerary,
                        daysByItinerary.getOrDefault(itinerary.getId(), List.of()), actsByDay, actById, legsByDay,
                        placeById, customByTrip.getOrDefault(trip.id(), Map.of()), otherBackups, profile,
                        firstDayStarts.get(trip.id())));
            } catch (IllegalStateException e) {
                if (unreadable == null) {
                    throw e;
                }
                unreadable.add(trip.id());
            }
        }
        return out;
    }

    /** Ghép một lịch trình từ dữ liệu đã nạp (FR-T016-4). */
    private ItineraryView composeOne(Trip trip, ItineraryEntity itinerary, List<ItineraryDayEntity> dayRows,
                                     Map<UUID, List<ItineraryActivityEntity>> actsByDay,
                                     Map<UUID, ItineraryActivityEntity> actById,
                                     Map<UUID, List<ItineraryLegEntity.Values>> legsByDay,
                                     Map<UUID, Place> placeById, Map<UUID, Place> custom,
                                     Map<UUID, Place> otherBackups, TravelProfile profile, LocalTime firstDayStart) {
        Map<LocalDate, UUID> destinationOfDay = new HashMap<>();
        dayRows.forEach(d -> destinationOfDay.put(d.getDayDate(), d.getDestinationId()));
        List<ItineraryView.Day> outDays = new ArrayList<>();
        List<PlanCostInputs.DayCost> costDays = new ArrayList<>();
        List<CostCalculator.DayDining> diningPrices = new ArrayList<>();
        for (ItineraryDayEntity d : dayRows) {
            List<ItineraryActivityEntity> acts = actsByDay.getOrDefault(d.getId(), List.of());
            List<ActivityWarnings.Slot> slots = new ArrayList<>();
            Map<UUID, Place> placeOfActivity = new LinkedHashMap<>();
            for (ItineraryActivityEntity a : acts) {
                Place place = placeById.get(a.getPlaceId());
                if (place == null && custom.containsKey(a.getPlaceId())) {
                    place = custom.get(a.getPlaceId()).inDestination(d.getDestinationId());
                }
                if (place == null) {
                    // OQ-BE-12: địa điểm bị gỡ khỏi dữ liệu — chưa quyết cách xử lý (TASK-016 §6).
                    log.error("itinerary place missing tripId={} placeId={}", trip.id(), a.getPlaceId());
                    throw new IllegalStateException("place not found " + a.getPlaceId());
                }
                placeOfActivity.put(a.getId(), place);
                slots.add(new ActivityWarnings.Slot(a.getId(), d.getDayDate(), a.getStartTime(), a.getEndTime(),
                        place));
            }
            Map<UUID, List<ActivityWarnings.Warning>> warnings = ActivityWarnings.of(slots);
            List<ItineraryView.Activity> outActs = acts.stream()
                    .map(a -> new ItineraryView.Activity(a.getId(), d.getDayDate(), a.getStartTime(), a.getEndTime(),
                            placeOfActivity.get(a.getId()), a.isPinned(), a.isManuallyEdited(),
                            warnings.getOrDefault(a.getId(), List.of()), a.extras(),
                            backup(trip, d, a, placeById, custom, otherBackups)))
                    .toList();
            List<ItineraryLegEntity.Values> dayLegs = new ArrayList<>(legsByDay.getOrDefault(d.getId(), List.of()));
            dayLegs.sort(legOrder(actById));
            JsonNode dining = withCovers(DiningRows.normalize(read(d.getDiningOptions())), placeById);
            outDays.add(new ItineraryView.Day(d.getDayDate(), d.getDayIndex(), d.getDestinationId(),
                    d.isIntercityTravelDay(), outActs, List.copyOf(dayLegs), dining));
            diningPrices.add(PlanCostInputs.dining(mealSlots(trip, d.getDayIndex(), dayRows.size(), daySpread,
                            firstDayStart),
                    selectedPlace(dining, DiningChoices.Meal.LUNCH, placeById, trip),
                    selectedPlace(dining, DiningChoices.Meal.DINNER, placeById, trip)));
            costDays.add(PlanCostInputs.DayCost.of(d.getDestinationId(), acts.stream()
                    .map(a -> new PlanCostInputs.ActivityCost(PlanCostInputs.ticketPrice(placeOfActivity.get(a.getId())),
                            a.extras().budgetVnd())).toList()));
        }

        JsonNode lodgingOptions = read(itinerary.getLodgingOptions());
        Map<UUID, Price> lodgingPrices = new HashMap<>();
        for (JsonNode o : lodgingOptions) {
            lodgingPrices.put(UUID.fromString(o.path("destinationId").asText()),
                    PlanCostInputs.lodgingPrice(topChoice(o.path("choices"), placeById, trip)));
        }
        CostEstimate cost = estimate(trip, profile, costDays, lodgingPrices, diningPrices,
                hasUnpricedIntercityLeg(outDays));

        return new ItineraryView(trip.id(), itinerary.getVersion(), itinerary.getSourceOptionKind(),
                itinerary.getTimezone(), trip.itineraryMismatch(), trip.itineraryMismatchReasons(), outDays,
                withCovers(UnscheduledSuggestions.fillIds(UnscheduledSuggestions.withCustomPlaces(json,
                        read(itinerary.getUnscheduledSuggestions()), custom, destinationOfDay)), placeById),
                withCovers(lodgingOptions, placeById), cost,
                itinerary.getSelectedAt(), itinerary.getUpdatedAt());
    }

    /**
     * Không còn trong dữ liệu ⇒ {@code null}, không ném lỗi như nơi chính (TASK-191 §6.3). {@code others} {@code null} ⇒ đọc
     * cho chuyến chia sẻ, không tìm thêm.
     */
    private static Place backup(Trip trip, ItineraryDayEntity day, ItineraryActivityEntity a,
                                Map<UUID, Place> placeById, Map<UUID, Place> custom, Map<UUID, Place> others) {
        UUID id = a.extras().backupPlaceId();
        if (id == null) {
            return null;
        }
        if (custom.containsKey(id)) {
            return custom.get(id).inDestination(day.getDestinationId());
        }
        Place place = placeById.get(id);
        if (place != null || others == null) {
            return place;
        }
        place = others.get(id);
        if (place == null) {
            log.warn("itinerary backup place missing tripId={} placeId={}", trip.id(), id);
        }
        return place;
    }

    private CostEstimate estimate(Trip trip, TravelProfile profile, List<PlanCostInputs.DayCost> days,
                                  Map<UUID, Price> lodging, List<CostCalculator.DayDining> dining,
                                  boolean unpricedIntercity) {
        TransportMode mode = trip.preferredTransport() != null ? trip.preferredTransport()
                : profile == null ? null : profile.preferredTransport();
        CostEstimate cost = CostCalculator.calculate(PlanCostInputs.of(days, lodging, dining, trip.travelerCount(),
                trip.budgetVnd(), mode == null ? Set.of() : Set.of(mode)), clock.instant().truncatedTo(ChronoUnit.MILLIS));
        return unpricedIntercity ? cost.excludingIntercityTransport() : cost; // AC-BE-31.6, TASK-038
    }

    /**
     * Lịch trình nếu đổi như {@code variant}, chỉ để tính tiền, không lưu (TASK-079).
     *
     * @param activities     các hoạt động theo từng ngày, đủ mọi ngày; hoạt động giữ id thì giữ ngân sách riêng (TASK-192)
     * @param dining         quán mới của những bữa có đổi, chỉ ngày có đổi (TASK-081)
     * @param lodging        danh sách nơi ở mới, chỉ điểm đến có đổi
     */
    public record Variant(List<VariantDay> activities,
                          Map<LocalDate, Map<DiningChoices.Meal, ChoiceLists.MealPick>> dining,
                          Map<UUID, List<UUID>> lodging) {

        /** Chỉ biết địa điểm, không hoạt động nào có ngân sách riêng. */
        public Variant(Map<LocalDate, List<UUID>> activityPlaces,
                       Map<LocalDate, Map<DiningChoices.Meal, ChoiceLists.MealPick>> dining,
                       Map<UUID, List<UUID>> lodging) {
            this(activityPlaces.entrySet().stream().map(e -> new VariantDay(e.getKey(), e.getValue().stream()
                    .map(place -> new VariantActivity(null, place)).toList())).toList(), dining, lodging);
        }
    }

    public record VariantDay(LocalDate date, List<VariantActivity> activities) {
    }

    /** @param id {@code null} khi là hoạt động mới */
    public record VariantActivity(UUID id, UUID placeId) {
    }

    /** Cùng phép tính với {@code view.costEstimate()}. */
    public CostEstimate previewCost(Trip trip, ItineraryView view, Variant variant) {
        Set<UUID> destinationIds = new java.util.LinkedHashSet<>();
        view.days().forEach(d -> destinationIds.add(d.destinationId()));
        trip.destinations().forEach(st -> destinationIds.add(st.destinationId()));
        Map<UUID, Place> placeById = places.placesById(destinationIds);
        Map<UUID, Place> custom = customPlaces.ofTrip(trip.id());
        List<PlanCostInputs.DayCost> costDays = new ArrayList<>();
        List<CostCalculator.DayDining> dining = new ArrayList<>();
        Map<Integer, MealSlots> slots = mealSlots(trip, view, daySpread);
        Map<LocalDate, List<VariantActivity>> activitiesOf = new HashMap<>();
        variant.activities().forEach(d -> activitiesOf.put(d.date(), d.activities()));
        Map<UUID, Long> budgetOf = new HashMap<>();
        view.days().forEach(d -> d.activities().forEach(a -> budgetOf.put(a.id(), a.extras().budgetVnd())));
        for (ItineraryView.Day d : view.days()) {
            costDays.add(PlanCostInputs.DayCost.of(d.destinationId(), activitiesOf.get(d.date()).stream()
                    .map(a -> new PlanCostInputs.ActivityCost(PlanCostInputs.ticketPrice(
                            placeById.getOrDefault(a.placeId(), custom.get(a.placeId()))), budgetOf.get(a.id())))
                    .toList()));
            Map<DiningChoices.Meal, ChoiceLists.MealPick> changed = variant.dining().getOrDefault(d.date(), Map.of());
            JsonNode rows = DiningRows.normalize(d.diningOptions());
            dining.add(PlanCostInputs.dining(slots.get(d.dayIndex()),
                    previewPlace(rows, changed, DiningChoices.Meal.LUNCH, placeById, trip),
                    previewPlace(rows, changed, DiningChoices.Meal.DINNER, placeById, trip)));
        }
        Map<UUID, Price> lodging = new HashMap<>();
        for (JsonNode o : view.lodgingOptions()) {
            UUID destination = UUID.fromString(o.path("destinationId").asText());
            List<UUID> changed = variant.lodging().get(destination);
            lodging.put(destination, PlanCostInputs.lodgingPrice(changed == null
                    ? topChoice(o.path("choices"), placeById, trip)
                    : changed.isEmpty() ? null : placeById.get(changed.get(0))));
        }
        return estimate(trip, profiles.get(new AccountRef(trip.accountId())), costDays, lodging, dining,
                hasUnpricedIntercityLeg(view.days()));
    }

    /**
     * Địa điểm của lựa chọn hạng 1 đã lưu (TASK-028 FR-T028-5), tra theo dữ liệu hiện tại. Không còn trong dữ liệu ⇒
     * {@code null} (giá thiếu), không ném lỗi.
     */
    private static Place topChoice(JsonNode choices, Map<UUID, Place> placeById, Trip trip) {
        for (JsonNode c : choices) {
            if (c.path("rank").asInt() != 1) {
                continue;
            }
            String id = c.path("place").path("id").asText(null);
            Place place = id == null ? null : placeById.get(UUID.fromString(id));
            if (place == null) {
                log.warn("itinerary choice place missing tripId={} placeId={}", trip.id(), id);
            }
            return place;
        }
        return null;
    }

    /**
     * Quán đang chọn của bữa {@code meal} trong danh sách đã chuẩn hoá (TASK-080), tra theo dữ liệu hiện tại. Không có ⇒
     * {@code null} (giá thiếu); không còn trong dữ liệu ⇒ {@code null}, không ném lỗi.
     */
    private static Place selectedPlace(JsonNode rows, DiningChoices.Meal meal, Map<UUID, Place> placeById, Trip trip) {
        UUID id = DiningRows.selected(rows, meal);
        Place place = id == null ? null : placeById.get(id);
        if (id != null && place == null) {
            log.warn("itinerary choice place missing tripId={} placeId={}", trip.id(), id);
        }
        return place;
    }

    /** Quán đang chọn của bữa sau khi đổi: bữa có đổi lấy quán đầu của danh sách mới, không có thì như đã lưu. */
    private static Place previewPlace(JsonNode rows, Map<DiningChoices.Meal, ChoiceLists.MealPick> changed,
                                      DiningChoices.Meal meal, Map<UUID, Place> placeById, Trip trip) {
        ChoiceLists.MealPick pick = changed.get(meal);
        if (pick == null) {
            return selectedPlace(rows, meal, placeById, trip);
        }
        return pick.selected().isEmpty() ? null : placeById.get(pick.selected().get(0));
    }

    /**
     * Bữa có trong từng ngày của lịch đã lưu, theo {@code dayIndex}; cùng luật với chi phí của lịch (TASK-163 FR-T163-3).
     *
     * @param wideDay khung ngày 07:00–22:00 (TASK-162); {@code false} ⇒ luật cũ, không đọc giờ tạo
     */
    public Map<Integer, MealSlots> mealSlots(Trip trip, ItineraryView view, boolean wideDay) {
        SavedDays saved = new SavedDays(trip, view.days().stream().filter(d -> d.dayIndex() == 1)
                .map(ItineraryView.Day::date).findFirst().orElse(null), view.days().size(), ZoneId.of(view.timezone()),
                view.selectedAt());
        LocalTime firstDayStart = firstDayStarts(List.of(saved), wideDay).get(trip.id());
        Map<Integer, MealSlots> out = new HashMap<>();
        view.days().forEach(d -> out.put(d.dayIndex(), mealSlots(trip, d.dayIndex(), view.days().size(), wideDay,
                firstDayStart)));
        return out;
    }

    /** Bữa có trong ngày theo giờ đi, giờ về của chuyến (TASK-080 §6) và giờ bắt đầu ngày 1 nếu biết (TASK-163). */
    private static MealSlots mealSlots(Trip trip, int dayIndex, int calendarDays, boolean wideDay,
                                       LocalTime firstDayStart) {
        return MealSlots.of(dayIndex, calendarDays, trip.departureTime(), trip.returnTime(), wideDay, firstDayStart);
    }

    /** @param firstDate ngày 1 đã lưu của lịch, không phải ngày đi hiện tại của chuyến; {@code null} khi lịch không có ngày */
    private record SavedDays(Trip trip, LocalDate firstDate, int calendarDays, ZoneId zone, Instant selectedAt) {

        /** Chọn trước ngày 1 thì chắc chắn đã tạo trước ngày 1. */
        boolean isSelectedFromFirstDay() {
            return firstDate != null && !selectedAt.atZone(zone).toLocalDate().isBefore(firstDate);
        }

        LocalTime firstDayStart(Instant generatedAt) {
            return new TripFrame(firstDate, calendarDays, trip.destinations().stream().map(Trip.Stop::destinationId)
                    .toList(), trip.departureTime(), trip.returnTime(), LocalDateTime.ofInstant(generatedAt, zone), true)
                    .firstDayStartToday();
        }
    }

    /**
     * Giờ bắt đầu ngày 1 theo giờ tạo lịch, theo id chuyến (TASK-163 §6.1). Không có khoá khi lịch không tạo vào ngày 1
     * hoặc không tìm được lần tạo. Tối đa một truy vấn cho cả lô; tắt cờ thì không đọc.
     */
    private Map<UUID, LocalTime> firstDayStarts(List<SavedDays> saved, boolean wideDay) {
        Map<UUID, Instant> selected = new HashMap<>();
        if (wideDay) {
            saved.stream().filter(SavedDays::isSelectedFromFirstDay)
                    .forEach(s -> selected.put(s.trip().id(), s.selectedAt()));
        }
        if (selected.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Instant> generated = planOptions.generationStartedAt(selected);
        Map<UUID, LocalTime> out = new HashMap<>();
        for (SavedDays s : saved) {
            Instant at = generated.get(s.trip().id());
            LocalTime start = at == null ? null : s.firstDayStart(at);
            if (start != null) {
                out.put(s.trip().id(), start);
            }
        }
        return out;
    }

    /** Có chặng {@code intercity} chưa có tiền ⇒ tổng chưa gồm chi phí liên tỉnh (TASK-038 FR-T038-3). */
    private static boolean hasUnpricedIntercityLeg(List<ItineraryView.Day> days) {
        return days.stream().flatMap(d -> d.legs().stream())
                .anyMatch(l -> l.costVnd() == null && com.aitravelplanner.itinerary.domain.LegScope.parse(l.scope())
                        .filter(sc -> sc == com.aitravelplanner.itinerary.domain.LegScope.INTERCITY).isPresent());
    }

    /** Chặng {@code intercity} trước, rồi theo giờ bắt đầu của hoạt động đầu chặng, rồi id (TASK-016 §6). */
    private static Comparator<ItineraryLegEntity.Values> legOrder(Map<UUID, ItineraryActivityEntity> acts) {
        return Comparator.<ItineraryLegEntity.Values>comparingInt(l -> com.aitravelplanner.itinerary.domain.LegScope.parse(l.scope())
                        .filter(sc -> sc == com.aitravelplanner.itinerary.domain.LegScope.INTERCITY).isPresent() ? 0 : 1)
                .thenComparing(l -> l.fromActivityId() == null || acts.get(l.fromActivityId()) == null ? null
                        : acts.get(l.fromActivityId()).getStartTime(), Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(ItineraryLegEntity.Values::id);
    }

    private SelectedOption parse(String snapshot) {
        try {
            return json.readValue(snapshot, SelectedOption.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("corrupt plan option snapshot", e);
        }
    }

    private String write(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "[]";
        }
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize itinerary json", e);
        }
    }

    /** Ảnh hiện tại của địa điểm; JSON đã lưu không giữ URL ảnh (TASK-115 FR-T115-2). */
    private static JsonNode withCovers(JsonNode stored, Map<UUID, Place> placeById) {
        CoverPhotos.fill(stored, placeById);
        return stored;
    }

    private JsonNode read(String value) {
        try {
            return json.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("corrupt itinerary json", e);
        }
    }

    private static <T> List<T> nullSafe(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static Integer intOf(Long value) {
        return value == null ? null : Math.toIntExact(value);
    }
}
