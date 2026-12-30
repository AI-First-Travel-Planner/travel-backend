package com.aitravelplanner.place.application;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.integrations.places.PlaceSource;
import com.aitravelplanner.common.text.SearchText;
import com.aitravelplanner.place.domain.GeoDistance;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.Coordinates;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.domain.Destination;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Dữ liệu địa điểm của 6 điểm đến (FR-BE-40, FR-BE-44 phần mock). Module khác lấy địa điểm qua {@link #placesOf}
 * (rule 03 luật 4); danh mục điểm đến kiểm qua {@link DestinationService}.
 */
@Service
public class PlaceService {

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 50;
    static final int NEARBY_DEFAULT_LIMIT = 10;
    static final int NEARBY_MAX_LIMIT = 30;
    static final int NEARBY_RADIUS_METERS = 15_000;
    static final int Q_MIN = 2;
    static final int Q_MAX = 100;

    private static final Logger log = LoggerFactory.getLogger(PlaceService.class);


    /** Số lượt đánh giá giảm dần → điểm giảm dần → id tăng dần; thiếu thì xếp sau (CQ-PL-01, TASK-186). */
    private static final Comparator<Place> ORDER = Comparator
            .comparing(Place::ratingCount, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Place::rating, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Place::id);

    private final PlaceSource source;
    private final DestinationService destinations;

    public PlaceService(PlaceSource source, DestinationService destinations) {
        this.source = source;
        this.destinations = destinations;
    }

    public record Page(List<Place> items, int limit, int offset, long total) {
    }

    public record Nearby(Place place, int distanceMeters) {
    }

    public record NearbyPage(List<Nearby> items, int limit, int offset, long total) {
    }

    /** Mọi địa điểm của một điểm đến (ứng viên cho planner). */
    public List<Place> placesOf(UUID destinationId) {
        return source.placesOf(destinationId);
    }

    /**
     * Địa điểm của các điểm đến, theo id, kể cả đã ẩn — để đọc lịch trình đã lưu (TASK-016, TASK-029 FR-T029-6).
     */
    public Map<UUID, Place> placesById(java.util.Collection<UUID> destinationIds) {
        Map<UUID, Place> out = new java.util.HashMap<>();
        for (UUID destinationId : new java.util.LinkedHashSet<>(destinationIds)) {
            source.placesIncludingRetiredOf(destinationId).forEach(p -> out.put(p.id(), p));
        }
        return out;
    }

    /** Địa điểm chưa ẩn của các điểm đến, theo id — tập được chọn cho hoạt động mới (TASK-029 FR-T029-5). */
    public Map<UUID, Place> activePlacesById(java.util.Collection<UUID> destinationIds) {
        Map<UUID, Place> out = new java.util.HashMap<>();
        for (UUID destinationId : new java.util.LinkedHashSet<>(destinationIds)) {
            source.placesOf(destinationId).forEach(p -> out.put(p.id(), p));
        }
        return out;
    }

    /** Địa điểm đang dùng theo id, ở mọi điểm đến, theo lô; không có hoặc đã ẩn ⇒ không có khoá (TASK-063). */
    public Map<UUID, Place> activePlaces(java.util.Collection<UUID> placeIds) {
        Map<UUID, Place> out = new java.util.HashMap<>();
        if (placeIds.isEmpty()) {
            return out;
        }
        java.util.Set<UUID> wanted = new java.util.HashSet<>(placeIds);
        for (Destination d : destinations.all()) {
            source.placesOf(d.id()).stream().filter(p -> wanted.contains(p.id())).forEach(p -> out.put(p.id(), p));
        }
        return out;
    }

    /** Như {@link #activePlaces} nhưng kể cả đã ẩn: nơi dự phòng ngoài các điểm đến của lịch (TASK-191 §6.3). */
    public Map<UUID, Place> placesIncludingRetired(java.util.Collection<UUID> placeIds) {
        Map<UUID, Place> out = new java.util.HashMap<>();
        java.util.Set<UUID> wanted = new java.util.HashSet<>(placeIds);
        for (Destination d : wanted.isEmpty() ? List.<Destination>of() : destinations.all()) {
            source.placesIncludingRetiredOf(d.id()).stream().filter(p -> wanted.contains(p.id()))
                    .forEach(p -> out.put(p.id(), p));
        }
        return out;
    }

    /** Địa điểm đang dùng theo id, ở mọi điểm đến; không có hoặc đã ẩn ⇒ rỗng (TASK-061, TASK-064). */
    public Optional<Place> activePlace(UUID placeId) {
        for (Destination d : destinations.all()) {
            Optional<Place> found = source.placesOf(d.id()).stream().filter(p -> p.id().equals(placeId)).findFirst();
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    /**
     * {@code GET /place/destinations/{destinationId}/places} ({@code place-api.md} §2.1). Tham số nhận dạng chuỗi để
     * mọi giá trị sai ra {@code 422 PLACE_QUERY_INVALID}, kể cả không phải số. Điểm đến kiểm trước tham số.
     */
    public Page search(String destinationId, String type, String q, String limit, String offset) {
        UUID destination = resolveDestination(destinationId);

        List<FieldErrorItem> errors = new ArrayList<>();
        Optional<PlaceType> typeFilter = parseType(type, errors);
        if (q != null) {
            int length = q.codePointCount(0, q.length());
            if (length < Q_MIN || length > Q_MAX) {
                errors.add(error("q", "Từ khoá tìm kiếm từ 2 đến 100 ký tự."));
            }
        }
        Integer limitValue = parseLimit(limit, DEFAULT_LIMIT, MAX_LIMIT, errors);
        Integer offsetValue = parseOffset(offset, errors);
        rejectIfAny(errors);

        String needle = q == null ? null : normalize(q);
        List<Place> matched = source.placesOf(destination).stream()
                .filter(p -> typeFilter.isEmpty() || p.type() == typeFilter.get())
                .filter(p -> needle == null || normalize(p.name()).contains(needle))
                .sorted(ORDER)
                .toList();
        // Không log q (chữ người dùng gõ) — phiếu §6
        log.debug("Place search destinationId={} total={}", destination, matched.size());
        int from = Math.min(offsetValue, matched.size());
        int to = Math.min(from + limitValue, matched.size());
        return new Page(matched.subList(from, to), limitValue, offsetValue, matched.size());
    }

    /** {@code GET /place/places/{placeId}} (§2.2). Không có, sai dạng hoặc đã ẩn ⇒ {@code 404 PLACE_NOT_FOUND}. */
    public Place detail(String placeId) {
        UUID id;
        try {
            id = UUID.fromString(placeId);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.PLACE_NOT_FOUND);
        }
        return activePlace(id).orElseThrow(() -> new ApiException(ErrorCode.PLACE_NOT_FOUND));
    }

    /**
     * {@code GET /place/places/{placeId}/nearby} (§2.3): nơi đang dùng trong 15 km đường chim bay, mọi điểm đến, gần
     * trước rồi theo id. Nơi đang mở thiếu toạ độ ⇒ rỗng. Địa điểm kiểm trước tham số.
     */
    public NearbyPage nearby(String placeId, String type, String limit, String offset) {
        Place center = detail(placeId);

        List<FieldErrorItem> errors = new ArrayList<>();
        Optional<PlaceType> typeFilter = parseType(type, errors);
        Integer limitValue = parseLimit(limit, NEARBY_DEFAULT_LIMIT, NEARBY_MAX_LIMIT, errors);
        Integer offsetValue = parseOffset(offset, errors);
        rejectIfAny(errors);

        List<Nearby> found = new ArrayList<>();
        if (center.coordinates() != null) {
            for (Destination d : destinations.all()) {
                for (Place p : source.placesOf(d.id())) {
                    if (p.id().equals(center.id()) || p.coordinates() == null
                            || (typeFilter.isPresent() && p.type() != typeFilter.get())) {
                        continue;
                    }
                    double meters = GeoDistance.meters(center.coordinates(), p.coordinates());
                    if (meters <= NEARBY_RADIUS_METERS) {
                        found.add(new Nearby(p, (int) Math.round(meters)));
                    }
                }
            }
        }
        found.sort(Comparator.comparingInt(Nearby::distanceMeters).thenComparing(n -> n.place().id()));
        int from = Math.min(offsetValue, found.size());
        int to = Math.min(from + limitValue, found.size());
        return new NearbyPage(List.copyOf(found.subList(from, to)), limitValue, offsetValue, found.size());
    }

    /** Nơi đang dùng trong {@code radiusMeters} quanh {@code center}, mọi điểm đến, gần trước rồi theo id (TASK-187). */
    public List<Nearby> within(Coordinates center, int radiusMeters, int limit) {
        List<Map.Entry<Place, Double>> found = new ArrayList<>();
        for (Destination d : destinations.all()) {
            for (Place p : source.placesOf(d.id())) {
                if (p.coordinates() != null) {
                    double meters = GeoDistance.meters(center, p.coordinates());
                    if (meters <= radiusMeters) {
                        found.add(Map.entry(p, meters));
                    }
                }
            }
        }
        return found.stream()
                .sorted(Map.Entry.<Place, Double>comparingByValue().thenComparing(e -> e.getKey().id()))
                .limit(limit).map(e -> new Nearby(e.getKey(), (int) Math.round(e.getValue()))).toList();
    }

    /**
     * Nơi đang dùng có tên chứa {@code q}, không phân biệt hoa thường và dấu, mọi điểm đến: tên bắt đầu bằng {@code q}
     * trước, rồi theo thứ tự danh sách địa điểm (TASK-187).
     */
    public List<Place> searchByName(String q, int limit) {
        String needle = normalize(q);
        return destinations.all().stream().flatMap(d -> source.placesOf(d.id()).stream())
                .filter(p -> normalize(p.name()).contains(needle))
                .sorted(Comparator.comparing((Place p) -> !normalize(p.name()).startsWith(needle)).thenComparing(ORDER))
                .limit(limit).toList();
    }

    /** Chữ thường → bỏ dấu tiếng Việt → {@code đ} thành {@code d} (⏳ AC-BE-40.6). */
    static String normalize(String text) {
        return SearchText.normalize(text);
    }

    private UUID resolveDestination(String destinationId) {
        UUID id;
        try {
            id = UUID.fromString(destinationId);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.PLACE_DESTINATION_NOT_FOUND);
        }
        boolean known = destinations.all().stream().anyMatch(d -> d.id().equals(id));
        if (!known) {
            throw new ApiException(ErrorCode.PLACE_DESTINATION_NOT_FOUND);
        }
        return id;
    }

    private static Optional<PlaceType> parseType(String type, List<FieldErrorItem> errors) {
        if (type == null) {
            return Optional.empty();
        }
        Optional<PlaceType> parsed = PlaceType.parse(type);
        if (parsed.isEmpty()) {
            errors.add(error("type", "Loại địa điểm phải là attraction, lodging hoặc dining."));
        }
        return parsed;
    }

    private static Integer parseLimit(String raw, int defaultValue, int max, List<FieldErrorItem> errors) {
        Integer value = parseInt(raw, defaultValue);
        if (value == null || value < 1 || value > max) {
            errors.add(error("limit", "limit phải là số nguyên từ 1 đến " + max + "."));
        }
        return value;
    }

    private static Integer parseOffset(String raw, List<FieldErrorItem> errors) {
        Integer value = parseInt(raw, 0);
        if (value == null || value < 0) {
            errors.add(error("offset", "offset phải là số nguyên không âm."));
        }
        return value;
    }

    private static void rejectIfAny(List<FieldErrorItem> errors) {
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.PLACE_QUERY_INVALID, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
    }

    private static Integer parseInt(String raw, int defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        try {
            return Integer.valueOf(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static FieldErrorItem error(String field, String messageVi) {
        return new FieldErrorItem(field, ErrorCode.PLACE_QUERY_INVALID.name(), messageVi);
    }
}
