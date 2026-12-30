package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryDayRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryLegRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.place.application.PlaceService;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Đổi hoạt động sang nơi dự phòng, nơi cũ lui về làm dự phòng ({@code itinerary-api.md} §2.13, TASK-191). */
@Service
public class ItineraryBackupService {

    private static final Logger log = LoggerFactory.getLogger(ItineraryBackupService.class);

    private final ItineraryPinService pins;
    private final ItineraryService itineraryViews;
    private final ItineraryRepository itineraries;
    private final ItineraryDayRepository days;
    private final ItineraryActivityRepository activities;
    private final ItineraryLegRepository legs;
    private final ItineraryLegRecalculator legRecalculator;
    private final CustomPlaces customPlaces;
    private final PlaceService places;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;

    public ItineraryBackupService(ItineraryPinService pins, ItineraryService itineraryViews,
                                  ItineraryRepository itineraries, ItineraryDayRepository days,
                                  ItineraryActivityRepository activities, ItineraryLegRepository legs,
                                  ItineraryLegRecalculator legRecalculator, CustomPlaces customPlaces,
                                  PlaceService places, TransactionTemplate tx, ObjectMapper json, Clock clock) {
        this.pins = pins;
        this.itineraryViews = itineraryViews;
        this.itineraries = itineraries;
        this.days = days;
        this.activities = activities;
        this.legs = legs;
        this.legRecalculator = legRecalculator;
        this.customPlaces = customPlaces;
        this.places = places;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
    }

    private record Swapped(ItineraryView view, UUID dayId) {
    }

    /** Chặng của ngày tính lại sau khi commit; tính lỗi thì lần đổi vẫn thành công, ngày đó không có chặng. */
    public ItineraryView swap(AccountRef account, String tripId, String activityId, int version) {
        Swapped swapped = tx.execute(s -> write(account, tripId, activityId, version));
        try {
            legRecalculator.recalculate(account, tripId, swapped.view().version(), Set.of(swapped.dayId()));
            return itineraryViews.get(account, tripId);
        } catch (RuntimeException e) {
            log.warn("itinerary legs not recalculated tripId={} version={}: {}", swapped.view().tripId(),
                    swapped.view().version(), e.toString());
            return swapped.view();
        }
    }

    private Swapped write(AccountRef account, String tripId, String activityId, int version) {
        ItineraryPinService.Target target = pins.locate(account, tripId, activityId, version);
        ItineraryActivityEntity activity = target.activity();
        ItineraryEntity itinerary = target.itinerary();
        UUID incoming = activity.extras().backupPlaceId();
        if (incoming == null) {
            throw new ApiException(ErrorCode.ITINERARY_NO_BACKUP);
        }
        // Nơi không đọc được qua các điểm đến của lịch mà thành nơi chính thì cả lịch không mở được nữa
        if (!pins.readablePlaces(target).containsKey(incoming)) {
            throw new ApiException(places.placesIncludingRetired(List.of(incoming)).containsKey(incoming)
                    ? ErrorCode.ITINERARY_BACKUP_OUTSIDE_TRIP : ErrorCode.ITINERARY_NO_BACKUP);
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        legs.deleteIntracityByDayIdIn(Set.of(activity.getDayId()));
        activity.swapWithBackup(now);
        activities.saveAndFlush(activity);
        saveCustomDestination(target, incoming);
        JsonNode suggestions = UnscheduledSuggestions.read(json, itinerary.getUnscheduledSuggestions());
        itinerary.replaceUnscheduledSuggestions(UnscheduledSuggestions.write(json,
                UnscheduledSuggestions.without(suggestions, Set.of(incoming))));
        itinerary.markEdited(now);
        itineraries.saveAndFlush(itinerary);
        log.info("itinerary backup swapped tripId={} version={}", target.trip().id(), itinerary.getVersion());
        return new Swapped(itineraryViews.view(target.trip(), itinerary, account), activity.getDayId());
    }

    /** Nơi tự thêm trở lại lịch thì theo điểm đến của ngày muộn nhất có nó, như sửa tay. */
    private void saveCustomDestination(ItineraryPinService.Target target, UUID placeId) {
        List<ItineraryDayEntity> dayRows = days.findByItineraryIdOrderByDayIndexAsc(target.itinerary().getId());
        Map<UUID, LocalDate> dateOfDay = dayRows.stream().collect(Collectors.toMap(ItineraryDayEntity::getId,
                ItineraryDayEntity::getDayDate));
        LocalDate latest = activities.findByDayIdInOrderByStartTimeAscEndTimeAsc(dateOfDay.keySet()).stream()
                .filter(a -> a.getPlaceId().equals(placeId)).map(a -> dateOfDay.get(a.getDayId()))
                .max(LocalDate::compareTo).orElseThrow();
        customPlaces.saveDestinations(target.trip().id(), Map.of(placeId, latest), dayRows.stream().collect(
                Collectors.toMap(ItineraryDayEntity::getDayDate, ItineraryDayEntity::getDestinationId)));
    }
}
