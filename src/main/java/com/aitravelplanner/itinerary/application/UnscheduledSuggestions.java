package com.aitravelplanner.itinerary.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Mục "Chưa xếp giờ" của lịch ({@code itinerary-api.md} §3.5) dưới dạng mảng JSON đã lưu. Mỗi nơi chỉ có một dòng nên
 * {@code id} của dòng là {@code place.id}: không lưu, điền lúc đọc (TASK-169 §6.2). Hàm thuần, không sửa mảng nhận vào trừ
 * {@link #fillIds}.
 */
final class UnscheduledSuggestions {

    private static final String USER_ADDED = "user_added";
    private static final String PLACE = "place";
    private static final String REASON = "reason";
    private static final String DATE = "date";
    private static final String ID = "id";

    private UnscheduledSuggestions() {
    }

    /** Một ngày của lịch và điểm đến của ngày đó. */
    record PlanDay(LocalDate date, UUID destinationId) {
    }

    static JsonNode read(ObjectMapper json, String stored) {
        try {
            JsonNode node = json.readTree(stored);
            if (node == null || !node.isArray()) {
                throw new IllegalStateException("corrupt itinerary json: unscheduled_suggestions is not an array");
            }
            return node;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("corrupt itinerary json", e);
        }
    }

    static String write(ObjectMapper json, JsonNode rows) {
        try {
            return json.writeValueAsString(rows);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize unscheduled suggestions", e);
        }
    }

    static Set<UUID> placeIds(JsonNode rows) {
        Set<UUID> ids = new HashSet<>();
        for (JsonNode row : rows) {
            placeId(row).ifPresent(ids::add);
        }
        return ids;
    }

    /** Bỏ mọi dòng của {@code placeIds}; phần còn lại giữ nguyên thứ tự và nội dung. */
    static ArrayNode without(JsonNode rows, Set<UUID> placeIds) {
        ArrayNode kept = JsonNodeFactory.instance.arrayNode();
        for (JsonNode row : rows) {
            if (placeId(row).filter(placeIds::contains).isEmpty()) {
                kept.add(row);
            }
        }
        return kept;
    }

    /** Thêm nơi do người dùng chọn; nơi đã có dòng thì thay dòng đó tại chỗ, dù lý do cũ là gì (CQ-IT-09). */
    static ArrayNode withUserAdded(JsonNode rows, UUID placeId, JsonNode place, LocalDate date) {
        ObjectNode added = JsonNodeFactory.instance.objectNode();
        added.set(PLACE, place);
        added.put(REASON, USER_ADDED);
        added.put(DATE, date.toString());
        ArrayNode out = JsonNodeFactory.instance.arrayNode();
        boolean placed = false;
        for (JsonNode row : rows) {
            if (placeId(row).filter(placeId::equals).isEmpty()) {
                out.add(row);
            } else if (!placed) {
                out.add(added);
                placed = true;
            }
        }
        return placed ? out : out.add(added);
    }

    /**
     * Danh sách sau khi chọn phương án mới (§6.4): dòng của phương án, rồi các dòng {@code user_added} của lịch cũ còn dùng
     * được. Nơi có ở cả hai bên thì giữ dòng của người dùng.
     *
     * @param scheduled        nơi phương án đã xếp giờ
     * @param destinationOf    điểm đến của từng nơi; nơi vắng mặt coi như không còn trong chuyến
     * @param tripDestinations điểm đến hiện tại của chuyến
     * @param days             ngày của phương án, theo thứ tự
     */
    static ArrayNode merge(JsonNode current, JsonNode option, Set<UUID> scheduled, Map<UUID, UUID> destinationOf,
                           Set<UUID> tripDestinations, List<PlanDay> days) {
        ArrayNode kept = JsonNodeFactory.instance.arrayNode();
        for (JsonNode row : current) {
            UUID place = placeId(row).orElse(null);
            UUID destination = place == null ? null : destinationOf.get(place);
            if (!USER_ADDED.equals(row.path(REASON).asText()) || scheduled.contains(place) || destination == null
                    || !tripDestinations.contains(destination)) {
                continue;
            }
            ObjectNode moved = row.deepCopy();
            moved.put(DATE, dateIn(days, destination, row.path(DATE).asText()));
            kept.add(moved);
        }
        return without(option, placeIds(kept)).addAll(kept);
    }

    /** Ngày cũ nếu vẫn ở điểm đến đó; không thì ngày đầu của điểm đến; điểm đến không có ngày nào thì ngày đầu của lịch. */
    private static String dateIn(List<PlanDay> days, UUID destination, String oldDate) {
        List<String> ofDestination = days.stream().filter(d -> destination.equals(d.destinationId()))
                .map(d -> d.date().toString()).toList();
        if (ofDestination.contains(oldDate)) {
            return oldDate;
        }
        return ofDestination.isEmpty() ? days.get(0).date().toString() : ofDestination.get(0);
    }

    /** Điền {@code id} vào từng dòng của {@code rows}, kể cả dữ liệu lưu trước khi có trường này. */
    static JsonNode fillIds(JsonNode rows) {
        for (JsonNode row : rows) {
            placeId(row).ifPresent(id -> ((ObjectNode) row).put(ID, id.toString()));
        }
        return rows;
    }

    private static Optional<UUID> placeId(JsonNode row) {
        JsonNode id = row.path(PLACE).path(ID);
        if (!id.isTextual()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(id.asText()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
