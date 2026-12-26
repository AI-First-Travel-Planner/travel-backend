package com.aitravelplanner.place.api.dto;

import com.aitravelplanner.place.domain.Place;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.UUID;

/**
 * Điền {@code place.coverPhoto} vào JSON đã lưu lúc trả ra (TASK-115 FR-T115-2): bản lưu không giữ URL ký vì URL do
 * Backend sinh mỗi lần trả (ADR-E11 mục 5). Địa điểm không còn hoặc chưa có ảnh ⇒ {@code null}.
 */
public final class CoverPhotos {

    private static final String PLACE = "place";

    private CoverPhotos() {
    }

    /** Sửa tại chỗ mọi {@code place} trong {@code tree}, ở mọi độ sâu. */
    public static void fill(JsonNode tree, Map<UUID, Place> places) {
        if (tree == null || !tree.isContainerNode()) {
            return;
        }
        if (tree.path(PLACE) instanceof ObjectNode place && place.path("id").isTextual()) {
            Place current = places.get(UUID.fromString(place.path("id").asText()));
            PhotoResponse cover = current == null ? null : PhotoResponse.coverOf(current);
            if (cover == null) {
                place.putNull("coverPhoto");
            } else {
                place.set("coverPhoto", cover.toJson(place.objectNode()));
            }
        }
        tree.forEach(child -> fill(child, places));
    }
}
