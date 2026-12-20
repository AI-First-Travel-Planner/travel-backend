package com.aitravelplanner.media.domain;

import java.util.Arrays;

/** {@code media-api.md} v0.1.1 §3.3 {@code RejectionReason}. */
public enum RejectionReason {
    TOO_LARGE("too_large"),
    UNSUPPORTED_TYPE("unsupported_type"),
    UNREADABLE_IMAGE("unreadable_image"),
    MODERATION_FAILED("moderation_failed");

    private final String value;

    RejectionReason(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static RejectionReason fromValue(String value) {
        return Arrays.stream(values()).filter(v -> v.value.equals(value)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown RejectionReason"));
    }
}
