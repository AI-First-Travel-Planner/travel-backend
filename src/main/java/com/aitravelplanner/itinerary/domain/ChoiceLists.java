package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

/** Danh sách quán của ngày và nơi ở của điểm đến ({@code itinerary-api.md} §3.7, TASK-078) — hàm thuần. */
public final class ChoiceLists {

    public static final int MAX_CHOICES = 3;
    /** Mỗi bữa tối đa một quán dự phòng ({@code itinerary-api.md} §2.8 v0.13). */
    public static final int MAX_ALTERNATIVES = 1;

    /** Quán mới của một bữa ({@code days[].meals[]}, TASK-081): đang chọn theo thứ tự, rồi dự phòng. */
    public record MealPick(List<UUID> selected, List<UUID> alternatives) {

        public MealPick {
            selected = List.copyOf(selected);
            alternatives = List.copyOf(alternatives);
        }
    }

    private ChoiceLists() {
    }

    /** ID theo hạng của danh sách đang lưu. */
    public static List<UUID> ids(JsonNode choices) {
        return StreamSupport.stream(choices.spliterator(), false)
                .map(c -> UUID.fromString(c.path("place").path("id").asText())).toList();
    }

    /**
     * Tối đa 3 nơi, không trùng; mỗi nơi đang nằm trong danh sách cũ, hoặc còn trong dữ liệu, đúng loại, đúng điểm đến.
     *
     * @param active địa điểm chưa ẩn, theo id
     */
    public static boolean isAllowed(List<UUID> wanted, List<UUID> current, Map<UUID, Place> active, PlaceType type,
                                    UUID destinationId) {
        return wanted.size() <= MAX_CHOICES && new HashSet<>(wanted).size() == wanted.size()
                && wanted.stream().allMatch(id -> current.contains(id) || isOfType(active.get(id), type, destinationId));
    }

    /** Một nơi: đang nằm trong danh sách cũ, hoặc còn trong dữ liệu, đúng loại, đúng điểm đến. */
    public static boolean isAllowed(UUID id, List<UUID> current, Map<UUID, Place> active, PlaceType type,
                                    UUID destinationId) {
        return current.contains(id) || isOfType(active.get(id), type, destinationId);
    }

    private static boolean isOfType(Place place, PlaceType type, UUID destinationId) {
        return place != null && place.type() == type && destinationId.equals(place.destinationId());
    }
}
