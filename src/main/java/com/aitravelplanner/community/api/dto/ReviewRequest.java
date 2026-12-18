package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.common.api.json.StrictString;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

/**
 * Body {@code PUT …/reviews/me} ({@code community-api.md} §2.11). {@code stars} nhận nguyên nút JSON để mọi giá trị sai
 * (số thực, chuỗi, ngoài 1–5, thiếu) ra {@code 422} có {@code fieldErrors.stars}, không {@code 400}.
 */
public record ReviewRequest(JsonNode stars, @JsonDeserialize(using = StrictString.class) String content) {
}
