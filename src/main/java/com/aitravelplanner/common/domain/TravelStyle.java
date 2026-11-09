package com.aitravelplanner.common.domain;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Optional;

/** Enum {@code TravelStyle} dùng chung GĐ1 ({@code account-api.md} §3.3). */
public enum TravelStyle {
    BUDGET("budget"),
    BALANCED("balanced"),
    COMFORT("comfort");

    private final String value;

    TravelStyle(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public static Optional<TravelStyle> parse(String value) {
        for (TravelStyle t : values()) {
            if (t.value.equals(value)) {
                return Optional.of(t);
            }
        }
        return Optional.empty();
    }
}
