package com.aitravelplanner.routing.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.itinerary.application.ItineraryService;
import com.aitravelplanner.itinerary.application.ItineraryView;
import com.aitravelplanner.itinerary.domain.LegScope;
import com.aitravelplanner.itinerary.persistence.ItineraryLegEntity;
import com.aitravelplanner.place.domain.Place;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Dữ liệu bản đồ của lịch trình đã lưu ({@code route-api.md} v0.1 §2.1, TASK-032 FR-T032-4, FR-T032-5). Chỉ đọc lịch
 * trình qua {@link ItineraryService}; không gọi dịch vụ tuyến, không đọc {@code route_cache} (AC-BE-42.5, AC-BE-29.5).
 */
@Service
public class ItineraryMapService {

    private static final String ROUTE_AVAILABLE = "available";
    private static final String ROUTE_UNAVAILABLE = "unavailable";

    private final ItineraryService itineraries;

    public ItineraryMapService(ItineraryService itineraries) {
        this.itineraries = itineraries;
    }

    /** {@code date} {@code null} ⇒ mọi ngày; sai định dạng hoặc không thuộc lịch trình ⇒ {@code 422}. */
    public ItineraryMap map(AccountRef account, String tripId, String date) {
        ItineraryView view = itineraries.get(account, tripId);
        LocalDate only = date == null ? null : parseDate(date);
        List<ItineraryView.Day> days = view.days().stream()
                .filter(d -> only == null || d.date().equals(only))
                .sorted(Comparator.comparing(ItineraryView.Day::date))
                .toList();
        if (only != null && days.isEmpty()) {
            throw dateError();
        }
        return new ItineraryMap(view.tripId(), view.version(), ItineraryMap.POLYLINE5,
                days.stream().map(ItineraryMapService::day).toList());
    }

    private static ItineraryMap.Day day(ItineraryView.Day d) {
        List<ItineraryView.Activity> acts = d.activities().stream()
                .sorted(Comparator.comparing(ItineraryView.Activity::startTime)
                        .thenComparing(ItineraryView.Activity::endTime))
                .toList();
        List<ItineraryMap.Point> points = new ArrayList<>();
        List<ItineraryMap.Unlocatable> unlocatable = new ArrayList<>();
        int order = 0;
        for (ItineraryView.Activity a : acts) {
            order++;
            Place p = a.place();
            String type = p.type().value();
            if (p.coordinates() == null || p.coordinates().lat() == null || p.coordinates().lng() == null) {
                unlocatable.add(new ItineraryMap.Unlocatable(order, a.id(), p.id(), p.name(), type));
            } else {
                points.add(new ItineraryMap.Point(order, a.id(), p.id(), p.name(), type, p.coordinates().lat(),
                        p.coordinates().lng()));
            }
        }
        Map<java.util.UUID, Integer> position = new java.util.HashMap<>();
        for (int i = 0; i < acts.size(); i++) {
            position.put(acts.get(i).id(), i);
        }
        List<ItineraryMap.Segment> segments = d.legs().stream()
                .filter(l -> LegScope.INTRACITY.value().equals(l.scope()))
                .sorted(Comparator.comparing((ItineraryLegEntity.Values l) ->
                        position.getOrDefault(l.fromActivityId(), Integer.MAX_VALUE)))
                .map(ItineraryMapService::segment)
                .toList();
        return new ItineraryMap.Day(d.date(), points, unlocatable, segments);
    }

    /** {@code available} chỉ khi chặng có tuyến và có đường vẽ đã lưu; còn lại không vẽ tuyến giả (AC-F32.2). */
    private static ItineraryMap.Segment segment(ItineraryLegEntity.Values l) {
        boolean drawn = ROUTE_AVAILABLE.equals(l.routeStatus()) && l.encodedPolyline() != null
                && !l.encodedPolyline().isBlank();
        return new ItineraryMap.Segment(l.id(), l.fromActivityId(), l.toActivityId(),
                drawn ? ROUTE_AVAILABLE : ROUTE_UNAVAILABLE, drawn ? l.encodedPolyline() : null);
    }

    private static LocalDate parseDate(String date) {
        try {
            return LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            throw dateError();
        }
    }

    private static ApiException dateError() {
        ErrorCode code = ErrorCode.ROUTING_DATE_NOT_IN_ITINERARY;
        return new ApiException(code, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                List.of(new FieldErrorItem("date", code.name(), code.messageVi()))));
    }
}
