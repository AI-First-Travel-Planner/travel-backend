package com.aitravelplanner.account.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request {@code POST /account/me} ({@code account-api.md} §2.2).
 * {@code accepted} khác {@code true} không phải lỗi validation mà là {@code ACCOUNT_CONSENT_REQUIRED} (kiểm ở service).
 * {@code displayName} (v1.2) kiểm ở service vì bắt buộc tuỳ phương thức đăng nhập (TASK-067).
 */
public record CreateAccountRequest(@NotNull @Valid Consent consent, com.fasterxml.jackson.databind.JsonNode displayName) {

    public com.aitravelplanner.account.domain.DisplayNames.Input displayNameInput() {
        return UpdateAccountRequest.input(displayName);
    }

    @Override
    public String toString() {
        return "CreateAccountRequest[]";
    }

    public record Consent(Boolean accepted, @NotBlank @Size(max = 32) String termsVersion) {
    }
}
