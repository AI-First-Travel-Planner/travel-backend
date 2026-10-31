package com.aitravelplanner.integrations.identity;

/**
 * Danh tính rút ra từ một ID token đã kiểm.
 * {@code subject} là {@code sub} của IdP (Firebase uid). {@code email} là PII — {@link #toString()} không in ra.
 */
public record VerifiedIdentity(String subject, String email, boolean emailVerified, SignInMethod signInMethod) {

    @Override
    public String toString() {
        return "VerifiedIdentity[signInMethod=" + signInMethod + ", emailVerified=" + emailVerified + "]";
    }
}
