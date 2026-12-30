package com.aitravelplanner.place.domain;

import java.util.Optional;

/** Nguồn gốc của một {@link Place} ({@code place-api.md} v0.7 §3.1, §3.8). */
public enum PlaceOrigin {
    CATALOG("catalog"), USER_MANUAL("user_manual"), USER_PINNED("user_pinned");

    private final String value;

    PlaceOrigin(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    /** Nơi người dùng tự thêm, chỉ có trong lịch của chính chuyến đó. */
    public boolean isCustom() {
        return this != CATALOG;
    }

    public static Optional<PlaceOrigin> parse(String value) {
        for (PlaceOrigin o : values()) {
            if (o.value.equals(value)) {
                return Optional.of(o);
            }
        }
        return Optional.empty();
    }
}
