package com.aitravelplanner.account.api.dto;

import java.time.Instant;

/** {@code account-api.md} §2.6. */
public record SignOutResponse(Instant signedOutAt) {
}
