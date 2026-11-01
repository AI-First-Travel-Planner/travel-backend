package com.aitravelplanner.account.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request {@code POST /account/me} ({@code account-api.md} §2.2).
 * {@code accepted} khác {@code true} không phải lỗi validation mà là {@code ACCOUNT_CONSENT_REQUIRED} (kiểm ở service).
 */
public record CreateAccountRequest(@NotNull @Valid Consent consent) {

    public record Consent(Boolean accepted, @NotBlank @Size(max = 32) String termsVersion) {
    }
}
