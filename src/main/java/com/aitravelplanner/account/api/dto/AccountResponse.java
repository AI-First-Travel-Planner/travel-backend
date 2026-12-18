package com.aitravelplanner.account.api.dto;

import com.aitravelplanner.account.domain.AccountSnapshot;
import com.aitravelplanner.account.domain.EmailVerification;
import com.aitravelplanner.integrations.identity.SignInMethod;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * {@code Account} của {@code account-api.md} v1.2 §3.1. Field null vẫn có trong JSON.
 */
@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS)
public record AccountResponse(UUID id, String displayName, String email, String phoneNumber, List<SignInMethod> signInMethods,
                              EmailVerification emailVerification, ConsentView consent, String contactEmail,
                              EmailVerification contactEmailVerification, Instant createdAt) {

    public record ConsentView(String termsVersion, Instant acceptedAt) {
    }

    public static AccountResponse from(AccountSnapshot a) {
        return new AccountResponse(a.id(), a.displayName(), a.email(), a.phoneNumber(), a.signInMethods(), a.emailVerification(),
                new ConsentView(a.termsVersion(), a.acceptedAt()), a.contactEmail(), a.contactEmailVerification(),
                a.createdAt());
    }

    @Override
    public String toString() {
        return "AccountResponse[id=" + id + "]";
    }
}
