package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.itinerary.domain.CustomPlaceInput;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryDayRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryLegRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.place.api.dto.PlaceResponse;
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
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Thêm một nơi có sẵn, tự gõ tên hoặc ghim trên bản đồ vào lịch và bỏ một dòng "Chưa xếp giờ" ({@code itinerary-api.md}
 * §2.11, §2.12 — TASK-169, TASK-172). Mỗi lần ghi là một giao dịch: khoá chuyến → lịch → {@code version} → kiểm → ghi.
 */
@Service
public class ItineraryAddService {

    private static final Logger log = LoggerFactory.getLogger(ItineraryAddService.class);
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final int MIN_DURATION_MINUTES = 5;
    private static final int MAX_DURATION_MINUTES = 1_440;
    private static final int LAST_MINUTE_OF_DAY = 23 * 60 + 59;

    private final TripService trips;
    private final PlaceService places;
    private final ItineraryService itineraryViews;
    private final ItineraryRepository itineraries;
    private final ItineraryDayRepository days;
    private final ItineraryActivityRepository activities;
    private final ItineraryLegRepository legs;
    private final ItineraryLegRecalculator legRecalculator;
    private final CustomPlaces customPlaces;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;

    public ItineraryAddService(TripService trips, PlaceService places, ItineraryService itineraryViews,
                               ItineraryRepository itineraries, ItineraryDayRepository days,
                               ItineraryActivityRepository activities, ItineraryLegRepository legs,
                               ItineraryLegRecalculator legRecalculator, CustomPlaces customPlaces,
                               TransactionTemplate tx, ObjectMapper json, Clock clock) {
        this.customPlaces = customPlaces;
        this.trips = trips;
        this.places = places;
        this.itineraryViews = itineraryViews;
        this.itineraries = itineraries;
        this.days = days;
        this.activities = activities;
        this.legs = legs;
        this.legRecalculator = legRecalculator;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Nơi muốn thêm: {@code placeId} của nơi có sẵn, hoặc {@code custom}, bên kia {@code null}. {@code date}, {@code startTime}
     * giữ dạng chuỗi để báo đúng mã lỗi.
     */
    public record NewPlace(int version, UUID placeId, CustomPlaceInput custom, String date, String startTime,
                           Integer durationMinutes) {
    }

    /**
     * Đúng một trong hai: {@code activityId} khi nơi đã có giờ, {@code suggestionId} khi vào "Chưa xếp giờ".
     *
     * @param dayId ngày cần tính lại chặng, {@code null} khi vào "Chưa xếp giờ"
     */
    public record Added(ItineraryView itinerary, UUID activityId, UUID suggestionId, UUID dayId) {
    }

    /** Tham gia giao dịch idempotency của người gọi. Chặng của ngày vừa thêm chưa có, xem {@link #withLegs}. */
    public Added add(AccountRef account, String tripId, NewPlace request) {
        return tx.execute(s -> {
            Trip trip = trips.lockForPlanning(account, tripId);
            ItineraryEntity itinerary = current(trip, request.version());
            Map<UUID, Place> active = places.activePlacesById(trip.destinations().stream()
                    .map(Trip.Stop::destinationId).toList());
            Target target = validate(request, active, days.findByItineraryIdOrderByDayIndexAsc(itinerary.getId()));
            JsonNode suggestions = UnscheduledSuggestions.read(json, itinerary.getUnscheduledSuggestions());
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            UUID placeId = target.place() != null ? target.place().id()
                    : customPlaces.create(trip.id(), target.day().getDestinationId(), request.custom(), now);
            UUID activityId = null;
            if (target.start() == null) {
                // Nơi tự thêm chỉ lưu id: tên, địa chỉ, toạ độ đọc lại từ bảng riêng (TASK-170 §5b)
                JsonNode stored = target.place() == null ? json.createObjectNode().put("id", placeId.toString())
                        : json.valueToTree(PlaceResponse.forStorage(target.place()));
                suggestions = UnscheduledSuggestions.withUserAdded(suggestions, placeId, stored,
                        target.day().getDayDate());
            } else {
                suggestions = UnscheduledSuggestions.without(suggestions, Set.of(placeId));
                activityId = UuidV7.next();
                legs.deleteIntracityByDayIdIn(Set.of(target.day().getId()));
                activities.saveAndFlush(ItineraryActivityEntity.of(activityId, target.day().getId(), placeId,
                        target.start(), target.end(), false, true, now));
            }
            save(trip, itinerary, suggestions, now, activityId == null ? "added unscheduled" : "added activity");
            return new Added(itineraryViews.view(trip, itinerary, account), activityId,
                    activityId == null ? placeId : null, activityId == null ? null : target.day().getId());
        });
    }

    /**
     * Tính chặng của ngày vừa thêm rồi đọc lại lịch. Gọi <b>sau</b> khi giao dịch của {@link #add} đã commit: không giữ khoá
     * trong lúc gọi nguồn tuyến. Lỗi ở đây không làm hỏng lần thêm, ngày đó chỉ thiếu chặng.
     */
    public Added withLegs(AccountRef account, String tripId, Added added) {
        if (added.dayId() == null) {
            return added;
        }
        try {
            legRecalculator.recalculate(account, tripId, added.itinerary().version(), Set.of(added.dayId()));
            return new Added(itineraryViews.get(account, tripId), added.activityId(), null, added.dayId());
        } catch (RuntimeException e) {
            log.warn("itinerary legs not recalculated tripId={} version={}: {}", added.itinerary().tripId(),
                    added.itinerary().version(), e.toString());
            return added;
        }
    }

    /** Dòng không còn, hoặc {@code suggestionId} sai định dạng ⇒ {@code ITINERARY_SUGGESTION_NOT_FOUND}. */
    public ItineraryView removeSuggestion(AccountRef account, String tripId, String suggestionId, int version) {
        return tx.execute(s -> {
            Trip trip = trips.lockForPlanning(account, tripId);
            ItineraryEntity itinerary = current(trip, version);
            JsonNode suggestions = UnscheduledSuggestions.read(json, itinerary.getUnscheduledSuggestions());
            UUID placeId = UnscheduledSuggestions.placeIds(suggestions).stream()
                    .filter(id -> id.toString().equals(suggestionId)).findFirst()
                    .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_SUGGESTION_NOT_FOUND));
            save(trip, itinerary, UnscheduledSuggestions.without(suggestions, Set.of(placeId)),
                    clock.instant().truncatedTo(ChronoUnit.MILLIS), "removed unscheduled");
            return itineraryViews.view(trip, itinerary, account);
        });
    }

    private ItineraryEntity current(Trip trip, int version) {
        ItineraryEntity itinerary = itineraries.findByTripId(trip.id())
                .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_NOT_FOUND));
        if (itinerary.getVersion() != version) {
            throw new ApiException(ErrorCode.ITINERARY_VERSION_CONFLICT,
                    Map.of(ItineraryEditService.DETAIL_CURRENT_VERSION, itinerary.getVersion()));
        }
        return itinerary;
    }

    private void save(Trip trip, ItineraryEntity itinerary, JsonNode suggestions, Instant now, String what) {
        itinerary.replaceUnscheduledSuggestions(UnscheduledSuggestions.write(json, suggestions));
        itinerary.markEdited(now);
        itineraries.saveAndFlush(itinerary);
        log.info("itinerary {} tripId={} version={} unscheduled={}", what, trip.id(), itinerary.getVersion(),
                suggestions.size());
    }

    /**
     * Dữ liệu đã kiểm; {@code place = null} khi là nơi tự thêm; {@code start}, {@code end} cùng {@code null} khi thiếu giờ
     * hoặc không biết thời lượng.
     */
    private record Target(Place place, ItineraryDayEntity day, LocalTime start, LocalTime end) {
    }

    /** Gom mọi lỗi của §7; có lỗi ⇒ {@code ITINERARY_VALIDATION_FAILED}. */
    private static Target validate(NewPlace request, Map<UUID, Place> active, List<ItineraryDayEntity> dayRows) {
        List<FieldErrorItem> errors = new ArrayList<>();
        Place place = request.custom() == null ? active.get(request.placeId()) : null;
        if (request.custom() != null) {
            errors.addAll(request.custom().errors());
        } else if (place == null) {
            errors.add(error("placeId", ErrorCode.ITINERARY_PLACE_NOT_ALLOWED));
        }
        ItineraryDayEntity day = dayRows.stream().filter(d -> d.getDayDate().toString().equals(request.date()))
                .findFirst().orElse(null);
        if (day == null) {
            errors.add(error("date", ErrorCode.ITINERARY_DAYS_MISMATCH));
        }
        LocalTime start = null;
        if (request.startTime() != null) {
            try {
                start = LocalTime.parse(request.startTime(), HH_MM);
            } catch (DateTimeParseException e) {
                errors.add(error("startTime", ErrorCode.ITINERARY_TIME_FORMAT_INVALID));
            }
        }
        Integer minutes = request.durationMinutes();
        if (minutes != null && (minutes < MIN_DURATION_MINUTES || minutes > MAX_DURATION_MINUTES)) {
            errors.add(error("durationMinutes", ErrorCode.ITINERARY_DURATION_OUT_OF_RANGE));
        } else {
            minutes = minutes == null ? knownDuration(place) : minutes;
            if (start != null && minutes != null
                    && start.getHour() * 60 + start.getMinute() + minutes > LAST_MINUTE_OF_DAY) {
                errors.add(error("durationMinutes", ErrorCode.ITINERARY_ACTIVITY_CROSSES_MIDNIGHT));
            }
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.ITINERARY_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        return start == null || minutes == null ? new Target(place, day, null, null)
                : new Target(place, day, start, start.plusMinutes(minutes));
    }

    /** {@code null} khi nơi chưa biết thời lượng: không điền giá trị mặc định (R-BE-01). */
    private static Integer knownDuration(Place place) {
        Place.VisitDuration d = place == null ? null : place.visitDuration();
        return d != null && d.status() == Place.DataStatus.KNOWN ? d.minutes() : null;
    }

    private static FieldErrorItem error(String field, ErrorCode code) {
        return new FieldErrorItem(field, code.name(), code.messageVi());
    }
}
