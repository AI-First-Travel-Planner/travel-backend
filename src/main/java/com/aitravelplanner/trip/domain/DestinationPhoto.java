package com.aitravelplanner.trip.domain;

/**
 * Ảnh điểm đến do đội nạp (TASK-174). {@code publicId} là mã ảnh ở kho; URL ký chỉ sinh lúc trả ra API.
 */
public record DestinationPhoto(String publicId, int width, int height, String author, String license,
                               String licenseUrl, String sourceUrl) {

    public static final int MAX_PER_DESTINATION = 4;
    public static final int MIN_WIDTH_PX = 1200;

    /** Ảnh ngang, đủ rộng để App cắt khung dọc ở giữa. */
    public static boolean isLargeLandscape(int width, int height) {
        return width >= MIN_WIDTH_PX && width > height;
    }
}
