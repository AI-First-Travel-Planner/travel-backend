package com.aitravelplanner.tour.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.text.SearchText;
import com.aitravelplanner.place.application.PlacePhotoQueries;
import com.aitravelplanner.place.domain.Place.Photo;
import com.aitravelplanner.tour.domain.Tour;
import com.aitravelplanner.tour.persistence.TourStore;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.application.TripService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Tour quanh điểm đến ({@code tour-api.md} v0.1, TASK-218). Chỉ đọc. */
@Service
public class TourService {

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 50;
    static final int Q_MAX = 100;
    static final int MAX_PHOTOS = 5;

    private final TourStore tours;
    private final PlacePhotoQueries photos;
    private final DestinationService destinations;
    private final TripService trips;

    public TourService(TourStore tours, PlacePhotoQueries photos, DestinationService destinations, TripService trips) {
        this.tours = tours;
        this.photos = photos;
        this.destinations = destinations;
        this.trips = trips;
    }

    /** @param photos ảnh đầu của từng nơi trong tour, tối đa {@value #MAX_PHOTOS} */
    public record Listed(Tour tour, List<Photo> photos) {
    }

    /** @param inItinerary {@code null} khi không hỏi theo chuyến */
    public record Detail(Listed listed, Boolean inItinerary) {
    }

    public record Page(List<Listed> items, int limit, int offset, long total) {
    }

    /** Tham số nhận dạng chuỗi để mọi giá trị sai ra {@code 422 TOUR_QUERY_INVALID} (§2.1). */
    public Page list(String destinationId, String q, String limit, String offset) {
        List<FieldErrorItem> errors = new ArrayList<>();
        UUID destination = uuid(destinationId);
        if (destination == null) {
            errors.add(error("destinationId", "Thiếu hoặc sai định dạng."));
        }
        if (q != null && (q.isBlank() || q.codePointCount(0, q.length()) > Q_MAX)) {
            errors.add(error("q", "Từ khoá tìm kiếm từ 1 đến 100 ký tự."));
        }
        Integer limitValue = integer(limit, DEFAULT_LIMIT);
        if (limitValue == null || limitValue < 1 || limitValue > MAX_LIMIT) {
            errors.add(error("limit", "limit phải là số nguyên từ 1 đến " + MAX_LIMIT + "."));
        }
        Integer offsetValue = integer(offset, 0);
        if (offsetValue == null || offsetValue < 0) {
            errors.add(error("offset", "offset phải là số nguyên không âm."));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.TOUR_QUERY_INVALID, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        if (destinations.all().stream().noneMatch(d -> d.id().equals(destination))) {
            throw new ApiException(ErrorCode.TRIP_DESTINATION_NOT_FOUND);
        }
        String needle = q == null ? "" : SearchText.normalize(q.strip());
        List<Tour> matched = tours.ofDestination(destination).stream()
                .filter(t -> SearchText.normalize(t.name()).contains(needle)).toList();
        int from = Math.min(offsetValue, matched.size());
        int to = Math.min(from + limitValue, matched.size());
        return new Page(withPhotos(matched.subList(from, to)), limitValue, offsetValue, matched.size());
    }

    /** §2.2. Chưa có cách thêm tour vào lịch, nên {@code inItinerary} luôn {@code false} khi có {@code tripId}. */
    public Detail detail(AccountRef account, String tourId, String tripId) {
        UUID id = uuid(tourId);
        Tour tour = (id == null ? java.util.Optional.<Tour>empty() : tours.find(id))
                .orElseThrow(() -> new ApiException(ErrorCode.TOUR_NOT_FOUND));
        if (tripId != null) {
            trips.get(account, tripId);
        }
        return new Detail(withPhotos(List.of(tour)).getFirst(), tripId == null ? null : false);
    }

    private List<Listed> withPhotos(List<Tour> page) {
        Map<String, List<Photo>> found = photos.bySourceRef(
                page.stream().flatMap(t -> t.photoPlaceRefs().stream()).distinct().toList());
        return page.stream().map(t -> new Listed(t, t.photoPlaceRefs().stream().filter(found::containsKey)
                .map(ref -> found.get(ref).getFirst()).limit(MAX_PHOTOS).toList())).toList();
    }

    private static UUID uuid(String raw) {
        try {
            return raw != null && raw.length() == 36 ? UUID.fromString(raw) : null;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private static Integer integer(String raw, int defaultValue) {
        try {
            return raw == null ? defaultValue : Integer.valueOf(raw);
        } catch (NumberFormatException malformed) {
            return null;
        }
    }

    private static FieldErrorItem error(String field, String messageVi) {
        return new FieldErrorItem(field, ErrorCode.TOUR_QUERY_INVALID.name(), messageVi);
    }
}
