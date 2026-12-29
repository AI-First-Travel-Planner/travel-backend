package com.aitravelplanner.routing.application;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.routing.domain.DestinationOrderPlanner;
import com.aitravelplanner.routing.domain.DestinationOrderPlanner.Leg;
import com.aitravelplanner.routing.domain.DestinationOrderPlanner.Pair;
import com.aitravelplanner.routing.persistence.IntercityLegStore;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.domain.Destination;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * {@code GET /routing/destination-order} ({@code route-api.md} v0.3 §2.2, TASK-035 FR-T035-5, TASK-173). Chỉ đọc bảng
 * {@code intercity_leg}: không gọi AI, không gọi dịch vụ tuyến, không đổi chuyến đi (BRULE-ATP-01).
 */
@Service
public class DestinationOrderService {

    public static final String SOURCE_NAME = "Bảng chặng liên tỉnh";
    static final int MAX_DESTINATIONS = 5;

    /** Kết quả cho DTO; khi {@code insufficient_data} chỉ còn thứ tự nhập và các chặng của nó. */
    public record Suggestion(boolean sufficient, TransportMode intercityTransport, List<UUID> inputOrder,
                             List<UUID> suggestedOrder, Integer inputTotalTravelMinutes,
                             Integer suggestedTotalTravelMinutes, List<Leg> inputLegs, List<Leg> suggestedLegs,
                             Instant sourceUpdatedAt) {
    }

    private final DestinationService destinations;
    private final IntercityLegStore legs;

    public DestinationOrderService(DestinationService destinations, IntercityLegStore legs) {
        this.destinations = destinations;
        this.legs = legs;
    }

    public Suggestion suggest(String destinationIds, String intercityTransport) {
        List<FieldErrorItem> errors = new ArrayList<>();
        TransportMode mode = parseMode(intercityTransport, errors);
        List<UUID> ids = parseIds(destinationIds, errors);
        if (!errors.isEmpty()) {
            ErrorCode code = ErrorCode.ROUTING_QUERY_INVALID;
            throw new ApiException(code, Map.of(ApiError.DETAIL_FIELD_ERRORS, List.copyOf(errors)));
        }
        if (ids.size() < 2) {
            throw new ApiException(ErrorCode.ROUTING_ORDER_NOT_APPLICABLE);
        }

        List<IntercityLegStore.Row> rows = legs.find(mode, ids);
        Map<Pair, IntercityLegStore.Row> byPair = new HashMap<>();
        Map<Pair, Integer> minutes = new HashMap<>();
        for (IntercityLegStore.Row r : rows) {
            Pair p = new Pair(r.fromDestinationId(), r.toDestinationId());
            byPair.put(p, r);
            minutes.put(p, r.durationMinutes());
        }
        DestinationOrderPlanner.Result result = DestinationOrderPlanner.plan(ids, minutes);
        if (!result.sufficient()) {
            return new Suggestion(false, mode, ids, null, null, null, result.inputLegs(), null, null);
        }
        Instant updatedAt = null;
        for (Pair p : result.usedPairs()) {
            Instant u = byPair.get(p).updatedAt();
            if (updatedAt == null || u.isAfter(updatedAt)) {
                updatedAt = u;
            }
        }
        return new Suggestion(true, mode, ids, result.suggestedOrder(), result.inputTotalMinutes(),
                result.suggestedTotalMinutes(), result.inputLegs(), result.suggestedLegs(), updatedAt);
    }

    private static TransportMode parseMode(String value, List<FieldErrorItem> errors) {
        Optional<TransportMode> mode = value == null ? Optional.empty()
                : TransportMode.parse(value.trim()).filter(IntercityLegLoadService.INTERCITY_MODES::contains);
        if (mode.isEmpty()) {
            errors.add(error("intercityTransport"));
            return null;
        }
        return mode.get();
    }

    private List<UUID> parseIds(String value, List<FieldErrorItem> errors) {
        if (value == null || value.isBlank()) {
            errors.add(error("destinationIds"));
            return List.of();
        }
        Set<UUID> catalog = new HashSet<>();
        for (Destination d : destinations.all()) {
            catalog.add(d.id());
        }
        String[] parts = value.split(",", -1);
        Set<UUID> ids = new LinkedHashSet<>();
        boolean invalid = parts.length > MAX_DESTINATIONS;
        for (String part : parts) {
            UUID id;
            try {
                id = UUID.fromString(part.trim());
            } catch (IllegalArgumentException e) {
                invalid = true;
                continue;
            }
            if (!catalog.contains(id) || !ids.add(id)) {
                invalid = true;
            }
        }
        if (invalid) {
            errors.add(error("destinationIds"));
            return List.of();
        }
        return List.copyOf(ids);
    }

    private static FieldErrorItem error(String field) {
        ErrorCode code = ErrorCode.ROUTING_QUERY_INVALID;
        return new FieldErrorItem(field, code.name(), code.messageVi());
    }
}
