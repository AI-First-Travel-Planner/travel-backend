package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.itinerary.domain.ActivityEdits;
import com.aitravelplanner.itinerary.domain.ChoiceLists.MealPick;
import com.aitravelplanner.planner.domain.DiningChoices.Meal;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryDayRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryLegRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Lưu chỉnh sửa thủ công lịch trình ({@code itinerary-api.md} §2.8, FR-BE-38, 39 — TASK-025, TASK-026). Một giao dịch: khoá
 * chuyến đi → lịch trình → {@code version} → kiểm nội dung → ghi. Lỗi ở bất kỳ bước nào ⇒ rollback cả.
 */
@Service
public class ItineraryEditService {

    private static final Logger log = LoggerFactory.getLogger(ItineraryEditService.class);
    static final String DETAIL_CURRENT_VERSION = "currentVersion";

    private final TripService trips;
    private final PlaceService places;
    private final ItineraryService itineraryViews;
    private final ItineraryRepository itineraries;
    private final ItineraryDayRepository days;
    private final ItineraryActivityRepository activities;
    private final ItineraryLegRepository legs;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;
    private final ItineraryLegRecalculator legRecalculator;
    private final ItineraryChoiceWriter choices;
    private final CustomPlaces customPlaces;

    /**
     * Một lần lưu.
     *
     * @param dining     quán mới theo bữa của từng ngày, ngày vắng mặt ⇒ giữ nguyên (TASK-081)
     * @param lodging    danh sách nơi ở mới theo điểm đến
     * @param validUntil hạn của đề xuất đang áp dụng, {@code null} khi sửa tay
     */
    public record Edits(List<ActivityEdits.InDay> days, Map<String, Map<Meal, MealPick>> dining,
                        Map<UUID, List<UUID>> lodging, Instant validUntil) {
    }

    /** Kết quả giao dịch lưu: lịch trình sau khi lưu và các ngày phải tính lại chặng. */
    private record Saved(ItineraryView view, Set<UUID> touchedDays) {
    }

    public ItineraryEditService(TripService trips, PlaceService places, ItineraryService itineraryViews,
                                ItineraryRepository itineraries, ItineraryDayRepository days,
                                ItineraryActivityRepository activities, ItineraryLegRepository legs,
                                TransactionTemplate tx, ObjectMapper json, Clock clock,
                                ItineraryLegRecalculator legRecalculator, ItineraryChoiceWriter choices,
                                CustomPlaces customPlaces) {
        this.customPlaces = customPlaces;
        this.choices = choices;
        this.legRecalculator = legRecalculator;
        this.trips = trips;
        this.places = places;
        this.itineraryViews = itineraryViews;
        this.itineraries = itineraries;
        this.days = days;
        this.activities = activities;
        this.legs = legs;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Lưu trong một giao dịch, rồi tính lại chặng nội thành của ngày bị sửa ngoài giao dịch (TASK-033). Tính chặng lỗi
     * ⇒ lần sửa vẫn thành công, ngày đó không có chặng.
     */
    public ItineraryView saveActivities(AccountRef account, String tripId, int version,
                                        Edits request) {
        Saved saved = save(account, tripId, version, request);
        if (saved.touchedDays().isEmpty()) {
            return saved.view();
        }
        try {
            legRecalculator.recalculate(account, tripId, saved.view().version(), saved.touchedDays());
        } catch (RuntimeException e) {
            log.warn("itinerary legs not recalculated tripId={} version={}: {}", saved.view().tripId(),
                    saved.view().version(), e.toString());
            return saved.view();
        }
        return itineraryViews.get(account, tripId);
    }

    /**
     * Nơi dự phòng gửi lại khi hoàn tác xoá: nhận mọi nơi mà lịch đang đọc được, kể cả nơi đã ẩn, nơi tự thêm và nơi thuộc
     * điểm đến chỉ còn trong lịch (TASK-191 §6.1). Không có hoạt động nào gửi dự phòng ⇒ không đọc gì.
     */
    private Set<UUID> allowedBackups(Trip trip, List<ItineraryDayEntity> dayRows,
                                     List<ActivityEdits.InDay> requested) {
        if (requested.stream().flatMap(d -> d.activities().stream())
                .allMatch(a -> a.extras().backupPlaceId() == null)) {
            return Set.of();
        }
        Set<UUID> destinations = new HashSet<>();
        trip.destinations().forEach(s -> destinations.add(s.destinationId()));
        dayRows.forEach(d -> destinations.add(d.getDestinationId()));
        Set<UUID> out = new HashSet<>(places.placesById(destinations).keySet());
        out.addAll(customPlaces.idsOfTrip(trip.id()));
        return out;
    }

    private Saved save(AccountRef account, String tripId, int version, Edits request) {
        return tx.execute(s -> {
            Trip trip = trips.lockForPlanning(account, tripId);
            ItineraryEntity itinerary = itineraries.findByTripId(trip.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_NOT_FOUND));
            if (itinerary.getVersion() != version) {
                throw new ApiException(ErrorCode.ITINERARY_VERSION_CONFLICT,
                        Map.of(DETAIL_CURRENT_VERSION, itinerary.getVersion()));
            }
            // Kiểm sau khi giữ khoá: chờ khoá cũng có thể làm đề xuất quá giờ (TASK-075 FR-T075-3)
            if (request.validUntil() != null && !clock.instant().isBefore(request.validUntil())) {
                throw new ApiException(ErrorCode.ITINERARY_PROPOSAL_EXPIRED);
            }

            List<ItineraryDayEntity> dayRows = days.findByItineraryIdOrderByDayIndexAsc(itinerary.getId());
            Map<UUID, LocalDate> dateOfDay = new HashMap<>();
            Map<LocalDate, UUID> dayOfDate = new HashMap<>();
            for (ItineraryDayEntity d : dayRows) {
                dateOfDay.put(d.getId(), d.getDayDate());
                dayOfDate.put(d.getDayDate(), d.getId());
            }
            Map<UUID, ItineraryActivityEntity> rows = new HashMap<>();
            List<ActivityEdits.Current> current = new ArrayList<>();
            if (!dayRows.isEmpty()) {
                for (ItineraryActivityEntity a : activities.findByDayIdInOrderByStartTimeAscEndTimeAsc(
                        dateOfDay.keySet())) {
                    rows.put(a.getId(), a);
                    current.add(new ActivityEdits.Current(a.getId(), dateOfDay.get(a.getDayId()), a.getPlaceId(),
                            a.getStartTime(), a.getEndTime(), a.isPinned(), a.isManuallyEdited()));
                }
            }
            JsonNode suggestions = UnscheduledSuggestions.read(json, itinerary.getUnscheduledSuggestions());
            // Hoạt động mới hoặc đổi địa điểm chỉ nhận địa điểm chưa ẩn (TASK-029 FR-T029-5).
            Map<UUID, Place> active = places.activePlacesById(trip.destinations().stream()
                    .map(Trip.Stop::destinationId).toList());
            Set<UUID> allowed = new HashSet<>(active.keySet());
            // Gợi ý chỉ được nhận khi địa điểm còn đọc được qua điểm đến của ngày hoặc của chuyến đi — cùng phạm vi
            // view() dùng để dựng response (review TASK-026).
            Set<UUID> readable = new HashSet<>(allowed);
            readable.addAll(places.activePlacesById(dayRows.stream().map(ItineraryDayEntity::getDestinationId)
                    .toList()).keySet());
            UnscheduledSuggestions.placeIds(suggestions).stream().filter(readable::contains).forEach(allowed::add);
            // Nơi tự thêm của chính chuyến, kể cả đã bỏ khỏi lịch, để hoàn tác được (TASK-172 §6.3)
            allowed.addAll(customPlaces.idsOfTrip(trip.id()));

            ActivityEdits.Result result = ActivityEdits.evaluate(current,
                    dayRows.stream().map(ItineraryDayEntity::getDayDate).toList(), allowed,
                    allowedBackups(trip, dayRows, request.days()), request.days());
            if (result instanceof ActivityEdits.Invalid invalid) {
                throw new ApiException(ErrorCode.ITINERARY_VALIDATION_FAILED,
                        Map.of(ApiError.DETAIL_FIELD_ERRORS, invalid.fieldErrors()));
            }
            ActivityEdits.Plan plan = (ActivityEdits.Plan) result;
            // Ngày đã qua kiểm định dạng ở trên
            Map<LocalDate, Map<Meal, MealPick>> dining = new HashMap<>();
            request.dining().forEach((date, picks) -> dining.put(LocalDate.parse(date), picks));
            choices.apply(dining, request.lodging(), itinerary, dayRows, active);
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);

            // Ngày có hoạt động thêm, xoá, đổi giờ hoặc đổi địa điểm ⇒ bỏ chặng nội thành (TASK-030 FR-T030-10), tính
            // lại sau khi commit (TASK-033).
            Set<UUID> touchedDays = new HashSet<>();
            plan.deletes().forEach(id -> touchedDays.add(rows.get(id).getDayId()));
            plan.creates().forEach(c -> touchedDays.add(dayOfDate.get(c.date())));
            for (ActivityEdits.Update u : plan.updates()) {
                ItineraryActivityEntity row = rows.get(u.id());
                UUID newDay = dayOfDate.get(u.date());
                if (!row.getDayId().equals(newDay) || !row.getPlaceId().equals(u.placeId())
                        || !row.getStartTime().equals(u.start()) || !row.getEndTime().equals(u.end())) {
                    touchedDays.add(row.getDayId());
                    touchedDays.add(newDay);
                }
            }
            if (!touchedDays.isEmpty()) {
                legs.deleteIntracityByDayIdIn(touchedDays);
            }
            if (!plan.deletes().isEmpty()) {
                activities.deleteAllByIdInBatch(plan.deletes());
            }
            List<ItineraryActivityEntity> changed = new ArrayList<>();
            for (ActivityEdits.Update u : plan.updates()) {
                ItineraryActivityEntity row = rows.get(u.id());
                row.edit(dayOfDate.get(u.date()), u.placeId(), u.start(), u.end(), u.manuallyEdited(), now);
                row.pin(u.pinned(), now);
                if (u.placeId().equals(row.extras().backupPlaceId())) {
                    row.attach(row.extras().withBackupPlaceId(null), now);
                }
                changed.add(row);
            }
            for (ActivityEdits.Create c : plan.creates()) {
                ItineraryActivityEntity row = ItineraryActivityEntity.of(UuidV7.next(), dayOfDate.get(c.date()),
                        c.placeId(), c.start(), c.end(), c.pinned(), true, now);
                row.attach(c.extras(), now);
                changed.add(row);
            }
            activities.saveAllAndFlush(changed);
            if (!touchedDays.isEmpty()) {
                plan.deletes().forEach(rows::remove);
                Map<UUID, LocalDate> dateByPlace = new HashMap<>();
                Stream.concat(rows.values().stream(), changed.stream()).forEach(a -> dateByPlace.merge(a.getPlaceId(),
                        dateOfDay.get(a.getDayId()), (x, y) -> x.isAfter(y) ? x : y));
                customPlaces.saveDestinations(trip.id(), dateByPlace, dayRows.stream().collect(Collectors.toMap(
                        ItineraryDayEntity::getDayDate, ItineraryDayEntity::getDestinationId)));
            }
            if (!dining.isEmpty()) {
                days.saveAllAndFlush(dayRows);
            }
            if (!plan.introducedPlaceIds().isEmpty()) {
                itinerary.replaceUnscheduledSuggestions(UnscheduledSuggestions.write(json,
                        UnscheduledSuggestions.without(suggestions, plan.introducedPlaceIds())));
            }
            itinerary.markEdited(now);
            itineraries.saveAndFlush(itinerary);
            log.info("itinerary edited tripId={} version={} updated={} created={} deleted={}", trip.id(),
                    itinerary.getVersion(), plan.updates().size(), plan.creates().size(), plan.deletes().size());
            return new Saved(itineraryViews.view(trip, itinerary, account), touchedDays);
        });
    }
}
