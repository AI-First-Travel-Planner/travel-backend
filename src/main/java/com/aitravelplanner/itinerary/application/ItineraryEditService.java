package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.itinerary.domain.ActivityEdits;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryDayRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lưu chỉnh sửa thủ công lịch trình ({@code itinerary-api.md} §2.8, FR-BE-38, 39 — TASK-025). Một giao dịch: khoá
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
    private final TransactionTemplate tx;
    private final Clock clock;

    public ItineraryEditService(TripService trips, PlaceService places, ItineraryService itineraryViews,
                                ItineraryRepository itineraries, ItineraryDayRepository days,
                                ItineraryActivityRepository activities, TransactionTemplate tx, Clock clock) {
        this.trips = trips;
        this.places = places;
        this.itineraryViews = itineraryViews;
        this.itineraries = itineraries;
        this.days = days;
        this.activities = activities;
        this.tx = tx;
        this.clock = clock;
    }

    public ItineraryView saveActivities(AccountRef account, String tripId, int version,
                                        List<ActivityEdits.InDay> request) {
        return tx.execute(s -> {
            Trip trip = trips.lockForPlanning(account, tripId);
            ItineraryEntity itinerary = itineraries.findByTripId(trip.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_NOT_FOUND));
            if (itinerary.getVersion() != version) {
                throw new ApiException(ErrorCode.ITINERARY_VERSION_CONFLICT,
                        Map.of(DETAIL_CURRENT_VERSION, itinerary.getVersion()));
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
            Set<UUID> allowed = places.placesById(trip.destinations().stream().map(Trip.Stop::destinationId)
                    .toList()).keySet();

            ActivityEdits.Result result = ActivityEdits.evaluate(current,
                    dayRows.stream().map(ItineraryDayEntity::getDayDate).toList(), allowed, request);
            if (result instanceof ActivityEdits.Invalid invalid) {
                throw new ApiException(ErrorCode.ITINERARY_VALIDATION_FAILED,
                        Map.of(ApiError.DETAIL_FIELD_ERRORS, invalid.fieldErrors()));
            }
            ActivityEdits.Plan plan = (ActivityEdits.Plan) result;
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);

            if (!plan.deletes().isEmpty()) {
                activities.deleteAllByIdInBatch(plan.deletes());
            }
            List<ItineraryActivityEntity> changed = new ArrayList<>();
            for (ActivityEdits.Update u : plan.updates()) {
                ItineraryActivityEntity row = rows.get(u.id());
                row.edit(dayOfDate.get(u.date()), u.placeId(), u.start(), u.end(), u.manuallyEdited(), now);
                row.pin(u.pinned(), now);
                changed.add(row);
            }
            for (ActivityEdits.Create c : plan.creates()) {
                changed.add(ItineraryActivityEntity.of(UuidV7.next(), dayOfDate.get(c.date()), c.placeId(),
                        c.start(), c.end(), c.pinned(), true, now));
            }
            activities.saveAllAndFlush(changed);
            itinerary.markEdited(now);
            itineraries.saveAndFlush(itinerary);
            log.info("itinerary edited tripId={} version={} updated={} created={} deleted={}", trip.id(),
                    itinerary.getVersion(), plan.updates().size(), plan.creates().size(), plan.deletes().size());
            return itineraryViews.view(trip, itinerary, account);
        });
    }
}
