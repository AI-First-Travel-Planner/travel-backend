package com.aitravelplanner.community.domain;

import java.util.Arrays;
import java.util.Optional;

/** Mức xem bài check-in ({@code community-api.md} v0.3 §3.12); {@code followers}: người đang theo dõi tác giả. */
public enum CheckInVisibility {
    PUBLIC("public"),
    FOLLOWERS("followers"),
    PRIVATE("private");

    private final String value;

    CheckInVisibility(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static Optional<CheckInVisibility> parse(String raw) {
        return Arrays.stream(values()).filter(v -> v.value.equals(raw)).findFirst();
    }
}
