package com.aitravelplanner.collab.domain;

import com.aitravelplanner.trip.domain.MemberRole;

import java.time.Instant;
import java.util.UUID;

/** Lời mời vào chuyến; {@code expired} suy ra từ {@code expiresAt}, không lưu ({@code collab-api.md} §3.3). */
public record TripInvitation(UUID id, UUID tripId, UUID inviteeId, UUID inviterId, MemberRole role, Status status,
                             Instant createdAt, Instant expiresAt) {

    public enum Status {
        PENDING("pending"),
        DECLINED("declined"),
        ACCEPTED("accepted");

        private final String value;

        Status(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static Status fromValue(String value) {
            for (Status s : values()) {
                if (s.value.equals(value)) {
                    return s;
                }
            }
            throw new IllegalArgumentException("unknown invitation status");
        }
    }

    public boolean isOpen(Instant now) {
        return status == Status.PENDING && now.isBefore(expiresAt);
    }

    /** {@code pending} · {@code declined} · {@code expired}. */
    public String shownStatus(Instant now) {
        return status == Status.PENDING && !isOpen(now) ? "expired" : status.value();
    }
}
