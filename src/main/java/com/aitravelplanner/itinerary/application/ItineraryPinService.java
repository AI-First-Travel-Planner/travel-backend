package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

/** Đánh dấu hoạt động cố định trong lịch trình đã lưu (TASK-027). */
@Service
public class ItineraryPinService {

    private final TripService trips;
    private final ItineraryService itineraryViews;
    private final ItineraryRepository itineraries;
    private final ItineraryDayRepository days;
    private final ItineraryActivityRepository activities;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ItineraryPinService(TripService trips, ItineraryService itineraryViews, ItineraryRepository itineraries,
                               ItineraryDayRepository days, ItineraryActivityRepository activities,
                               TransactionTemplate tx, Clock clock) {
        this.trips = trips;
        this.itineraryViews = itineraryViews;
        this.itineraries = itineraries;
        this.days = days;
        this.activities = activities;
        this.tx = tx;
        this.clock = clock;
    }

    public ItineraryView setPinned(AccountRef account, String tripId, String activityId, int version, boolean pinned) {
        return tx.execute(status -> {
            Trip trip = trips.lockForPlanning(account, tripId);
            ItineraryEntity itinerary = itineraries.findByTripId(trip.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_NOT_FOUND));
            ItineraryActivityEntity activity = activities.findById(parseActivityId(activityId))
                    .filter(row -> days.findByItineraryIdOrderByDayIndexAsc(itinerary.getId()).stream()
                            .anyMatch(day -> day.getId().equals(row.getDayId())))
                    .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_ACTIVITY_NOT_FOUND));
            if (itinerary.getVersion() != version) {
                throw new ApiException(ErrorCode.ITINERARY_VERSION_CONFLICT,
                        Map.of(ItineraryEditService.DETAIL_CURRENT_VERSION, itinerary.getVersion()));
            }

            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            activity.pin(pinned, now);
            itinerary.markEdited(now);
            itineraries.flush();
            return itineraryViews.view(trip, itinerary, account);
        });
    }

    private static UUID parseActivityId(String activityId) {
        UUID id;
        try {
            id = UUID.fromString(activityId);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.ITINERARY_ACTIVITY_NOT_FOUND);
        }
        // UUID.fromString cũng nhận một số chuỗi rút gọn không đúng định dạng UUID.
        if (!id.toString().equalsIgnoreCase(activityId)) {
            throw new ApiException(ErrorCode.ITINERARY_ACTIVITY_NOT_FOUND);
        }
        return id;
    }
}
