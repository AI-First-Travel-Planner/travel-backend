package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.EmailVerification;

import java.util.UUID;

/**
 * Phát sau khi tạo tài khoản ATP. Chỗ móc cho FR-BE-04 (gửi email xác minh khi {@code unverified}) —
 * chưa có listener ở TASK-003. Không chứa email (PII).
 */
public record AccountCreatedEvent(UUID accountId, EmailVerification emailVerification) {
}
