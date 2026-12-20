package com.aitravelplanner.integrations.media;

import java.time.Instant;

/**
 * Ảnh đã nằm ở kho, như kho báo lại (ADR-E11 mục 3). Không có nội dung ảnh, không có toạ độ: chỉ cờ "còn trường GPS".
 *
 * @param format     định dạng bản lưu ({@code jpg} khi kho đã đổi theo tham số ký)
 * @param bytes      dung lượng bản lưu
 * @param width      {@code null} khi kho không đọc được cỡ ảnh
 * @param height     như {@code width}
 * @param createdAt  lúc kho nhận tệp
 * @param hasGps     metadata bản lưu còn trường GPS
 * @param moderation kết quả kiểm nội dung của kho; {@link Moderation#NONE} khi không yêu cầu
 */
public record StoredImage(String format, long bytes, Integer width, Integer height, Instant createdAt, boolean hasGps,
                          Moderation moderation) {

    public enum Moderation { NONE, PENDING, APPROVED, REJECTED }
}
