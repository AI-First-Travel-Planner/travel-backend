package com.aitravelplanner.integrations.identity;

import com.fasterxml.jackson.annotation.JsonValue;

/** Enum {@code SignInMethod} của {@code account-api.md} §3.3 — giá trị snake_case. */
public enum SignInMethod {
    EMAIL_PASSWORD("email_password"),
    GOOGLE("google"),
    /** Tài khoản số điện thoại + mật khẩu ({@code account-api.md} v1.0, ADR-E06 P2); token {@code phone} hoặc {@code custom}. */
    PHONE_PASSWORD("phone_password");

    private final String value;

    SignInMethod(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public static SignInMethod fromValue(String value) {
        for (SignInMethod m : values()) {
            if (m.value.equals(value)) {
                return m;
            }
        }
        throw new IllegalArgumentException("Unknown sign-in method: " + value);
    }
}
