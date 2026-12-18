package com.aitravelplanner.account.domain;

import com.aitravelplanner.integrations.identity.SignInMethod;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Trạng thái tài khoản trả ra khỏi service; controller map sang {@code AccountResponse}. */
public record AccountSnapshot(UUID id, String displayName, String email, String phoneNumber, List<SignInMethod> signInMethods,
                              EmailVerification emailVerification, String termsVersion, Instant acceptedAt,
                              String contactEmail, EmailVerification contactEmailVerification, Instant createdAt) {

    @Override
    public String toString() {
        return "AccountSnapshot[id=" + id + "]";
    }
}
