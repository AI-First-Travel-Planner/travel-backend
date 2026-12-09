package com.aitravelplanner.integrations.identity;

/** IdP báo vượt hạn mức gửi thư. (TASK-034 FR-T034-2) */
public class EmailRateLimitedException extends RuntimeException {

    public EmailRateLimitedException(String message) {
        super(message);
    }
}
