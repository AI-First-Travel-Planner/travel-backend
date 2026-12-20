package com.aitravelplanner.media.domain;

import java.util.Arrays;
import java.util.Optional;

/** {@code media-api.md} v0.1.1 §3.3 {@code MediaKind}. Kiểm nội dung mọi loại trừ hoá đơn, đính kèm trợ lý (CQ-M03). */
public enum MediaKind {
    TRIP_COVER("trip_cover", true),
    TRIP_MEMORY("trip_memory", true),
    RECEIPT("receipt", false),
    ASSISTANT_ATTACHMENT("assistant_attachment", false),
    CHECKIN("checkin", true),
    AVATAR("avatar", true),
    CHAT_IMAGE("chat_image", true),
    CONTRIBUTION("contribution", true);

    private final String value;
    private final boolean moderated;

    MediaKind(String value, boolean moderated) {
        this.value = value;
        this.moderated = moderated;
    }

    public String value() {
        return value;
    }

    public boolean moderated() {
        return moderated;
    }

    public static Optional<MediaKind> fromValue(String value) {
        return Arrays.stream(values()).filter(k -> k.value.equals(value)).findFirst();
    }
}
