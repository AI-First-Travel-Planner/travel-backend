package com.aitravelplanner.account.api.dto;

import com.aitravelplanner.account.domain.AccountSnapshot;
import com.aitravelplanner.account.domain.EmailVerification;
import com.aitravelplanner.integrations.identity.SignInMethod;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code Account} của {@code account-api.md} §3.1. */
public record AccountResponse(UUID id, String email, List<SignInMethod> signInMethods,
                              EmailVerification emailVerification, ConsentView consent, Instant createdAt) {

    public record ConsentView(String termsVersion, Instant acceptedAt) {
    }

    public static AccountResponse from(AccountSnapshot a) {
        return new AccountResponse(a.id(), a.email(), a.signInMethods(), a.emailVerification(),
                new ConsentView(a.termsVersion(), a.acceptedAt()), a.createdAt());
    }

    @Override
    public String toString() {
        return "AccountResponse[id=" + id + "]";
    }
}
