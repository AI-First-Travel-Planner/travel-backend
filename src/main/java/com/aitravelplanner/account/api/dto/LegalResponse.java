package com.aitravelplanner.account.api.dto;

/** Response {@code GET /account/legal} ({@code account-api.md} §2.1). */
public record LegalResponse(String termsVersion, String termsUrl, String privacyPolicyUrl) {
}
