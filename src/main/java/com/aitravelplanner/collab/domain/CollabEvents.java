package com.aitravelplanner.collab.domain;

import java.time.Instant;
import java.util.UUID;

/** Việc cần báo ({@code notification-api.md} v0.3 §1.1). Chỉ id; nghe sau khi giao dịch gốc commit. */
public final class CollabEvents {

    private CollabEvents() {
    }

    public record Invited(UUID tripId, UUID inviterId, UUID inviteeId, Instant at) {
    }

    public record JoinRequested(UUID tripId, UUID applicantId, UUID ownerId, Instant at) {
    }

    public record JoinApproved(UUID tripId, UUID ownerId, UUID applicantId, Instant at) {
    }
}
