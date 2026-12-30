package com.aitravelplanner.community.domain;

/** Loại bài ({@code FeedItemKind}, {@code community-api.md} v0.3 §3.12): {@code postId} là id của loại này. */
public enum PostKind {
    SHARED_TRIP("shared_trip"),
    CHECK_IN("check_in");

    private final String value;

    PostKind(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static PostKind fromValue(String value) {
        for (PostKind k : values()) {
            if (k.value.equals(value)) {
                return k;
            }
        }
        throw new IllegalArgumentException("post kind " + value);
    }
}
