package com.aitravelplanner.community.domain;

import java.util.Arrays;
import java.util.Optional;

/** {@code ReportReason} ({@code community-api.md} §3.7). */
public enum ReportReason {
    IMPERSONATION("impersonation"),
    OFFENSIVE("offensive"),
    SPAM("spam"),
    WRONG_PLACE_INFO("wrong_place_info");

    private final String value;

    ReportReason(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static Optional<ReportReason> parse(String value) {
        return Arrays.stream(values()).filter(v -> v.value.equals(value)).findFirst();
    }
}
