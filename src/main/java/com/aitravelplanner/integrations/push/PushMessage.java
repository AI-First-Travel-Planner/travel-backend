package com.aitravelplanner.integrations.push;

import java.util.UUID;

/**
 * Một thông điệp đẩy ({@code notification-api.md} §3.6, ADR-E12 mục 7): câu cố định theo loại, {@code data} chỉ có
 * {@code type}, {@code notificationId}. Không mang tên người, tên chuyến. {@code token} nhạy cảm: không ghi log.
 */
public record PushMessage(String token, String text, String type, UUID notificationId) {

    @Override
    public String toString() {
        return "PushMessage[type=" + type + ", notificationId=" + notificationId + "]";
    }
}
