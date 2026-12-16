package com.aitravelplanner.account.api.dto;

/** Request {@code POST /account/phone-password-resets} ({@code account-api.md} v1.0 §2.13). Không in mật khẩu. */
public record PhonePasswordResetRequest(String newPassword) {

    @Override
    public String toString() {
        return "PhonePasswordResetRequest[]";
    }
}
