package com.aitravelplanner.community.domain;

import java.util.Arrays;
import java.util.Optional;

/** Mức chia sẻ chuyến ({@code community-api.md} §2.5, §3.3). */
public enum ShareLevel {
    PRIVATE("private"),
    LINK("link"),
    PUBLIC("public");

    private final String value;

    ShareLevel(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static Optional<ShareLevel> parse(String value) {
        return Arrays.stream(values()).filter(v -> v.value.equals(value)).findFirst();
    }
}
