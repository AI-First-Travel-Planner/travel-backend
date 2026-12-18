package com.aitravelplanner.account.api.dto;

/**
 * Request {@code POST /account/phone-registrations} ({@code account-api.md} v1.0 §2.11). Kiểm ở service để trả đúng
 * {@code ACCOUNT_REGISTRATION_INVALID} kèm {@code fieldErrors}. {@link #toString()} không in mật khẩu.
 */
public record PhoneRegistrationRequest(String password, Consent consent,
                                       com.fasterxml.jackson.databind.JsonNode displayName) {

    /** v1.2 (TASK-067). */
    public com.aitravelplanner.account.domain.DisplayNames.Input displayNameInput() {
        return UpdateAccountRequest.input(displayName);
    }

    public record Consent(Boolean accepted, String termsVersion) {
    }

    public Boolean accepted() {
        return consent == null ? null : consent.accepted();
    }

    public String termsVersion() {
        return consent == null ? null : consent.termsVersion();
    }

    @Override
    public String toString() {
        return "PhoneRegistrationRequest[]";
    }
}
