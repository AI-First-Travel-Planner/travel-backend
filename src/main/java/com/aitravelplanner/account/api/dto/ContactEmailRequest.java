package com.aitravelplanner.account.api.dto;

/** Body {@code PUT /account/me/contact-email} ({@code account-api.md} v1.0 §2.14). {@link #toString()} không in email. */
public record ContactEmailRequest(String email) {

    @Override
    public String toString() {
        return "ContactEmailRequest[]";
    }
}
