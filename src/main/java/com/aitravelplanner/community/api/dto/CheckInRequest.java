package com.aitravelplanner.community.api.dto;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Body {@code POST /community/posts} ({@code community-api.md} v0.6 §2.12). Nhận nguyên nút JSON để mọi giá trị sai,
 * kể cả sai kiểu, ra {@code 422} đúng trường.
 */
public record CheckInRequest(JsonNode placeId, JsonNode mediaIds, JsonNode story, JsonNode ratings, JsonNode costVnd,
                             JsonNode visibility, JsonNode visitedOn, JsonNode location, JsonNode tripId) {

    /** Lời kể, vị trí không vào nhật ký. */
    @Override
    public String toString() {
        return "CheckInRequest[]";
    }
}
