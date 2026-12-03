package com.aitravelplanner.trip.api.dto;

/**
 * Ảnh kèm thông tin ghi nguồn — client phải hiện {@code author} + {@code license} (+ liên kết {@code sourceUrl})
 * cạnh ảnh theo giấy phép của Wikimedia Commons (journal 2026-11-04-images-wikimedia-mock-replace).
 */
public record ImageResponse(String url, String author, String license, String licenseUrl, String sourceUrl) {

    /** {@code url = null} ⇒ không có ảnh ({@code null}, client hiện hình minh hoạ). */
    public static ImageResponse of(String url, String author, String license, String licenseUrl, String sourceUrl) {
        return url == null ? null : new ImageResponse(url, author, license, licenseUrl, sourceUrl);
    }
}
