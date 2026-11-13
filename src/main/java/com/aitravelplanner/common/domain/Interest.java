package com.aitravelplanner.common.domain;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Optional;

/** Enum {@code Interest} dùng chung GĐ1 ({@code account-api.md} §3.3, AC-F07.6 / OQ-24). */
public enum Interest {
    FOOD("food"),
    NATURE("nature"),
    BEACH("beach"),
    CULTURE_HISTORY("culture_history"),
    SHOPPING("shopping"),
    ENTERTAINMENT("entertainment"),
    PHOTOGRAPHY("photography"),
    RELAXATION("relaxation");

    private final String value;

    Interest(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public static Optional<Interest> parse(String value) {
        for (Interest i : values()) {
            if (i.value.equals(value)) {
                return Optional.of(i);
            }
        }
        return Optional.empty();
    }
}
