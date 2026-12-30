package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.itinerary.domain.ActivityExtras;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Cố định, ghi chú, ngân sách riêng của một hoạt động trong lịch trình đã lưu (TASK-027, TASK-189). */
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

    /** Một field có mặt trong {@code PATCH}; {@code value = null} là xoá. */
    public record Change<T>(T value) {

        /** Có thể là ghi chú: không in ra. */
        @Override
        public String toString() {
            return "Change[]";
        }
    }

    /** Field {@code null} là không gửi, giữ giá trị cũ. */
    public record Patch(int version, Boolean pinned, Change<String> note, Change<Long> budgetVnd) {
    }

    /** Hoạt động đang sửa, sau khi giữ khoá chuyến và so {@code version}. */
    record Target(Trip trip, ItineraryEntity itinerary, ItineraryDayEntity day, ItineraryActivityEntity activity) {
    }

    /** Có field sai ⇒ {@code 422 ITINERARY_VALIDATION_FAILED}, không lưu field nào. */
    public ItineraryView patch(AccountRef account, String tripId, String activityId, Patch patch) {
        return tx.execute(status -> {
            Target target = locate(account, tripId, activityId, patch.version());
            ItineraryActivityEntity activity = target.activity();
            ActivityExtras extras = activity.extras();
            if (patch.note() != null) {
                extras = extras.withNote(ActivityExtras.cleanNote(patch.note().value()));
            }
            if (patch.budgetVnd() != null) {
                extras = extras.withBudgetVnd(patch.budgetVnd().value());
            }
            List<FieldErrorItem> errors = extras.errors("");
            if (!errors.isEmpty()) {
                throw new ApiException(ErrorCode.ITINERARY_VALIDATION_FAILED,
                        Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
            }

            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            if (patch.pinned() != null) {
                activity.pin(patch.pinned(), now);
            }
            activity.attach(extras, now);
            target.itinerary().markEdited(now);
            itineraries.flush();
            return itineraryViews.view(target.trip(), target.itinerary(), account);
        });
    }

    /** Khoá chuyến → lịch → hoạt động → {@code version}, đúng thứ tự lỗi của §2.9. Gọi trong giao dịch. */
    Target locate(AccountRef account, String tripId, String activityId, int version) {
        Trip trip = trips.lockForPlanning(account, tripId);
        ItineraryEntity itinerary = itineraries.findByTripId(trip.id())
                .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_NOT_FOUND));
        ItineraryActivityEntity activity = activities.findById(parseActivityId(activityId))
                .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_ACTIVITY_NOT_FOUND));
        ItineraryDayEntity day = days.findByItineraryIdOrderByDayIndexAsc(itinerary.getId()).stream()
                .filter(d -> d.getId().equals(activity.getDayId())).findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_ACTIVITY_NOT_FOUND));
        if (itinerary.getVersion() != version) {
            throw new ApiException(ErrorCode.ITINERARY_VERSION_CONFLICT,
                    Map.of(ItineraryEditService.DETAIL_CURRENT_VERSION, itinerary.getVersion()));
        }
        return new Target(trip, itinerary, day, activity);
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
