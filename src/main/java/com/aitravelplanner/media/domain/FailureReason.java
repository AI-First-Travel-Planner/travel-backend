package com.aitravelplanner.media.domain;

import java.util.Arrays;

/** {@code media-api.md} v0.1.1 §3.3 {@code FailureReason}. */
public enum FailureReason {
    GPS_STRIP_FAILED("gps_strip_failed"),
    MODERATION_TIMEOUT("moderation_timeout");

    private final String value;

    FailureReason(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static FailureReason fromValue(String value) {
        return Arrays.stream(values()).filter(v -> v.value.equals(value)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown FailureReason"));
    }
}
