package com.aitravelplanner.community.domain;

/** {@code FourRatings} ({@code community-api.md} v0.3 §3.15): mỗi mặt 1–5, {@code null} là không chấm. */
public record FourRatings(Integer food, Integer price, Integer space, Integer service) {

    public static final FourRatings NONE = new FourRatings(null, null, null, null);

    public boolean isEmpty() {
        return food == null && price == null && space == null && service == null;
    }
}
