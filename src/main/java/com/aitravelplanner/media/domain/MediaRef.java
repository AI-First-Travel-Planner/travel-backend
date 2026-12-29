package com.aitravelplanner.media.domain;

import java.util.UUID;

/**
 * {@code MediaRef} ({@code media-api.md} §3.1): ảnh trả trong contract khác. {@code url}, {@code thumbUrl} là URL ký,
 * sinh mỗi lần trả; không lưu, không ghi log nên {@link #toString()} bỏ hai trường này.
 */
public record MediaRef(UUID mediaId, String url, String thumbUrl, Integer width, Integer height) {

    @Override
    public String toString() {
        return "MediaRef[mediaId=" + mediaId + "]";
    }
}
