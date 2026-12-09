package com.aitravelplanner.integrations.identity;

/** IdP không có danh tính cho email được yêu cầu. (TASK-034 FR-T034-2) */
public class EmailRecipientNotFoundException extends RuntimeException {

    public EmailRecipientNotFoundException(String message) {
        super(message);
    }
}
