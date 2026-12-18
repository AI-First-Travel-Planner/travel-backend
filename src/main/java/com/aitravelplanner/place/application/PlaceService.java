package com.aitravelplanner.place.application;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.integrations.places.PlaceSource;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.domain.Destination;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Dữ liệu địa điểm của 6 điểm đến (FR-BE-40, FR-BE-44 phần mock). Module khác lấy địa điểm qua {@link #placesOf}
 * (rule 03 luật 4); danh mục điểm đến kiểm qua {@link DestinationService}.
 */
@Service
public class PlaceService {

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 50;
    static final int Q_MIN = 2;
    static final int Q_MAX = 100;

    private static final Logger log = LoggerFactory.getLogger(PlaceService.class);

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    /** CQ-PL-01 ⏳: đánh giá giảm dần → số lượt giảm dần → thiếu đánh giá cuối → id tăng dần. */
    private static final Comparator<Place> ORDER = Comparator
            .comparing(Place::rating, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Place::ratingCount, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Place::id);

    private final PlaceSource source;
    private final DestinationService destinations;

    public PlaceService(PlaceSource source, DestinationService destinations) {
        this.source = source;
        this.destinations = destinations;
    }

    public record Page(List<Place> items, int limit, int offset, long total) {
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
        Optional<PlaceType> placeType = Optional.empty();
        if (type != null) {
            placeType = PlaceType.parse(type);
            if (placeType.isEmpty()) {
                errors.add(error("type", "Loại địa điểm phải là attraction, lodging hoặc dining."));
            }
        }
        if (q != null) {
            int length = q.codePointCount(0, q.length());
            if (length < Q_MIN || length > Q_MAX) {
                errors.add(error("q", "Từ khoá tìm kiếm từ 2 đến 100 ký tự."));
            }
        }
        Integer limitValue = parseInt(limit, DEFAULT_LIMIT);
        if (limitValue == null || limitValue < 1 || limitValue > MAX_LIMIT) {
            errors.add(error("limit", "limit phải là số nguyên từ 1 đến 50."));
        }
        Integer offsetValue = parseInt(offset, 0);
        if (offsetValue == null || offsetValue < 0) {
            errors.add(error("offset", "offset phải là số nguyên không âm."));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.PLACE_QUERY_INVALID, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }

        Optional<PlaceType> typeFilter = placeType;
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

    /** Chữ thường → bỏ dấu tiếng Việt → {@code đ} thành {@code d} (⏳ AC-BE-40.6). */
    static String normalize(String text) {
        String lower = text.toLowerCase(Locale.ROOT).replace('đ', 'd');
        return MARKS.matcher(Normalizer.normalize(lower, Normalizer.Form.NFD)).replaceAll("");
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
