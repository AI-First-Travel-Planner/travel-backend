package com.aitravelplanner.account.api.dto;

import java.time.Instant;

/** {@code account-api.md} v0.3 §2.4 (TASK-034). */
public record EmailVerificationSentResponse(Instant sentAt) {
}
