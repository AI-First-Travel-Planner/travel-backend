package com.aitravelplanner.community.domain;

import java.util.Arrays;
import java.util.Optional;

/** Mức xem hồ sơ ({@code community-api.md} §3.7). Hồ sơ mới là {@link #PRIVATE} (AC-KP-68.4). */
public enum ProfileVisibility {
    PRIVATE("private"),
    PUBLIC("public");

    private final String value;

    ProfileVisibility(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static Optional<ProfileVisibility> parse(String value) {
        return Arrays.stream(values()).filter(v -> v.value.equals(value)).findFirst();
    }
}
