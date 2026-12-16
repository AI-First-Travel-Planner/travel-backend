package com.aitravelplanner.integrations.identity;

/** IdP báo email đã gắn với người dùng khác ({@code EMAIL_ALREADY_EXISTS}, TASK-045). Thông điệp không chứa email. */
public class EmailAlreadyInUseException extends RuntimeException {

    public EmailAlreadyInUseException(String message) {
        super(message);
    }
}
