package com.aitravelplanner.account.api.dto;

import com.aitravelplanner.account.application.PhoneAccountService;

/** {@code { customToken, account }} của {@code account-api.md} v1.0 §2.11–2.13. Không in token. */
public record SignedInAccountResponse(String customToken, AccountResponse account) {

    public static SignedInAccountResponse from(PhoneAccountService.SignedIn signedIn) {
        return new SignedInAccountResponse(signedIn.customToken(), AccountResponse.from(signedIn.account()));
    }

    @Override
    public String toString() {
        return "SignedInAccountResponse[account=" + account.id() + "]";
    }
}
