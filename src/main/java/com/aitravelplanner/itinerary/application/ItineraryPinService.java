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
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Cố định, ghi chú, ngân sách riêng, nơi dự phòng của một hoạt động đã lưu (TASK-027, TASK-189, TASK-191). */
@Service
public class ItineraryPinService {

    private final TripService trips;
    private final ItineraryService itineraryViews;
    private final ItineraryRepository itineraries;
    private final ItineraryDayRepository days;
    private final ItineraryActivityRepository activities;
    private final PlaceService places;
    private final CustomPlaces customPlaces;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ItineraryPinService(TripService trips, ItineraryService itineraryViews, ItineraryRepository itineraries,
                               ItineraryDayRepository days, ItineraryActivityRepository activities,
                               PlaceService places, CustomPlaces customPlaces, TransactionTemplate tx,
                               Clock clock) {
        this.places = places;
        this.customPlaces = customPlaces;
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
    public record Patch(int version, Boolean pinned, Change<String> note, Change<Long> budgetVnd,
                        Change<UUID> backupPlaceId) {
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
            if (patch.backupPlaceId() != null) {
                UUID backup = patch.backupPlaceId().value();
                extras = extras.withBackupPlaceId(backup);
                if (backup != null && !canBeBackup(target, backup)) {
                    errors.add(new FieldErrorItem("backupPlaceId", ErrorCode.ITINERARY_BACKUP_NOT_ALLOWED.name(),
                            ErrorCode.ITINERARY_BACKUP_NOT_ALLOWED.messageVi()));
                }
            }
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

    /** Nơi có sẵn, chưa ẩn, của điểm đến của ngày, cùng loại và khác nơi đang dùng (TASK-191 §6.1). */
    private boolean canBeBackup(Target target, UUID placeId) {
        Place backup = places.activePlacesById(List.of(target.day().getDestinationId())).get(placeId);
        Place current = backup == null ? null : readablePlaces(target).get(target.activity().getPlaceId());
        return current != null && backup.type() == current.type() && !backup.id().equals(current.id());
    }

    /** Mọi nơi mà lịch đọc được làm nơi chính: của các điểm đến, kể cả đã ẩn, và nơi tự thêm của chuyến. */
    Map<UUID, Place> readablePlaces(Target target) {
        Set<UUID> destinations = new HashSet<>();
        target.trip().destinations().forEach(s -> destinations.add(s.destinationId()));
        days.findByItineraryIdOrderByDayIndexAsc(target.itinerary().getId())
                .forEach(d -> destinations.add(d.getDestinationId()));
        Map<UUID, Place> out = new HashMap<>(customPlaces.ofTrip(target.trip().id()));
        out.putAll(places.placesById(destinations));
        return out;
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
