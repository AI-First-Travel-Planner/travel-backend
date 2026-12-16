package com.aitravelplanner.account.api.dto;

/** Request {@code POST /account/sessions} ({@code account-api.md} v1.0 §2.12). {@link #toString()} không in dữ liệu. */
public record PhoneSignInRequest(String phoneNumber, String password) {

    @Override
    public String toString() {
        return "PhoneSignInRequest[]";
    }
}
