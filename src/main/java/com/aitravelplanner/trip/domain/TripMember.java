package com.aitravelplanner.trip.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Một thành viên. Trưởng nhóm có {@code id} bằng {@code accountId}, vì không có dòng riêng.
 *
 * @param accountId {@code null} với người chỉ có tên
 * @param name      chỉ có với người chỉ có tên
 */
public record TripMember(UUID id, UUID tripId, UUID accountId, String name, MemberRole role, Instant joinedAt) {

    /** Có tên người: không đưa vào log. */
    @Override
    public String toString() {
        return "TripMember[id=" + id + "]";
    }
}
