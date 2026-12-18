package com.aitravelplanner.community.domain;

import java.util.Arrays;
import java.util.Optional;

/** {@code FeedTab} ({@code community-api.md} §3.7): tab của bảng tin Khám phá. */
public enum FeedTab {
    FOR_YOU("for_you"),
    FOLLOWING("following");

    private final String value;

    FeedTab(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static Optional<FeedTab> parse(String value) {
        return Arrays.stream(values()).filter(v -> v.value.equals(value)).findFirst();
    }
}
