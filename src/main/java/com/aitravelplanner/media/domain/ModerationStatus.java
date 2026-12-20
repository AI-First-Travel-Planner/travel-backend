package com.aitravelplanner.media.domain;

import java.util.Arrays;

/** {@code media-api.md} v0.1.1 §3.3 {@code ModerationStatus}. */
public enum ModerationStatus {
    NOT_REQUIRED("not_required"),
    PENDING("pending"),
    PASSED("passed"),
    FAILED("failed");

    private final String value;

    ModerationStatus(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static ModerationStatus fromValue(String value) {
        return Arrays.stream(values()).filter(v -> v.value.equals(value)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown ModerationStatus"));
    }
}
