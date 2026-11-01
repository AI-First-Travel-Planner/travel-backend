package com.aitravelplanner.account.domain;

import com.fasterxml.jackson.annotation.JsonValue;

/** {@code Account.emailVerification} ({@code account-api.md} §3.1). {@code not_required}: chỉ có Google (BRULE-ATP-41). */
public enum EmailVerification {
    VERIFIED("verified"),
    UNVERIFIED("unverified"),
    NOT_REQUIRED("not_required");

    private final String value;

    EmailVerification(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public static EmailVerification fromValue(String value) {
        for (EmailVerification v : values()) {
            if (v.value.equals(value)) {
                return v;
            }
        }
        throw new IllegalArgumentException("Unknown email verification: " + value);
    }
}
