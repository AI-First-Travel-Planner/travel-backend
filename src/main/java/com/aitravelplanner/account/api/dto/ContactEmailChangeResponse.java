package com.aitravelplanner.account.api.dto;

import com.aitravelplanner.account.application.ContactEmailService;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * {@code { customToken, verificationEmailSent, account }} của {@code account-api.md} v1.3 §2.14.
 * {@code verificationEmailSent} null khi không cần gửi thư, khoá vẫn có trong JSON. Không in token.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ContactEmailChangeResponse(String customToken, Boolean verificationEmailSent, AccountResponse account) {

    public static ContactEmailChangeResponse from(ContactEmailService.Changed changed) {
        return new ContactEmailChangeResponse(changed.customToken(), changed.verificationEmailSent(),
                AccountResponse.from(changed.account()));
    }

    @Override
    public String toString() {
        return "ContactEmailChangeResponse[account=" + account.id() + "]";
    }
}
