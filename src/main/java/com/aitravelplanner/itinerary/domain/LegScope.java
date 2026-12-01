package com.aitravelplanner.itinerary.domain;

import java.util.Optional;

/** {@code Leg.scope} ({@code itinerary-api.md} §3.6). */
public enum LegScope {
    INTRACITY("intracity"),
    INTERCITY("intercity");

    private final String value;

    LegScope(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static Optional<LegScope> parse(String value) {
        for (LegScope s : values()) {
            if (s.value.equals(value)) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }
}
