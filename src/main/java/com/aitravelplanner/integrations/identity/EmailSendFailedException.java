package com.aitravelplanner.integrations.identity;

/** Không gửi được thư (mạng, hết thời gian, lỗi IdP). Thông điệp không chứa email, token, khoá. (TASK-034 FR-T034-2) */
public class EmailSendFailedException extends RuntimeException {

    public EmailSendFailedException(String message) {
        super(message);
    }
}
