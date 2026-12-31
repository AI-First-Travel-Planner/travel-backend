package com.aitravelplanner.collab.api.dto;

import java.util.UUID;

/** Response ngắn của {@code collab-api.md} §2. */
public final class CollabResponses {

    private CollabResponses() {
    }

    public record Id(UUID id) {
    }

    public record Left(UUID tripId) {
    }
}
