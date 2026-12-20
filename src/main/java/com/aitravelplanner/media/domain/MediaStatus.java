package com.aitravelplanner.media.domain;

import java.util.Arrays;

/** {@code media-api.md} v0.1.1 §3.3 {@code MediaStatus}. */
public enum MediaStatus {
    AWAITING_UPLOAD("awaiting_upload"),
    PROCESSING("processing"),
    READY("ready"),
    REJECTED("rejected"),
    FAILED("failed");

    private final String value;

    MediaStatus(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static MediaStatus fromValue(String value) {
        return Arrays.stream(values()).filter(v -> v.value.equals(value)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown MediaStatus"));
    }
}
