package com.aitravelplanner.community.api.dto;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Body {@code PATCH /community/posts/{postId}} ({@code community-api.md} v0.3 §2.12): trường không gửi là {@code null}
 * (giữ nguyên), gửi {@code null} là nút JSON {@code null} (xoá giá trị).
 */
public record CheckInEditRequest(JsonNode version, JsonNode story, JsonNode ratings, JsonNode costVnd,
                                 JsonNode visibility, JsonNode mediaIds) {

    /** Lời kể không vào nhật ký. */
    @Override
    public String toString() {
        return "CheckInEditRequest[]";
    }
}
