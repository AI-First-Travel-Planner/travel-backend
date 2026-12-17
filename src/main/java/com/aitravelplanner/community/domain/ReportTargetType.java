package com.aitravelplanner.community.domain;

import java.util.Arrays;
import java.util.Optional;

/** {@code ReportTargetType} ({@code community-api.md} §3.7). */
public enum ReportTargetType {
    ACCOUNT("account"),
    POST("post"),
    COMMENT("comment");

    private final String value;

    ReportTargetType(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static Optional<ReportTargetType> parse(String value) {
        return Arrays.stream(values()).filter(v -> v.value.equals(value)).findFirst();
    }
}
