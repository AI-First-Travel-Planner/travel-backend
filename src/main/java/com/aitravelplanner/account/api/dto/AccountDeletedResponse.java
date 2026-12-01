package com.aitravelplanner.account.api.dto;

import java.time.Instant;

/** {@code account-api.md} §2.9. */
public record AccountDeletedResponse(Instant deletedAt) {
}
