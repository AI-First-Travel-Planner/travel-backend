package com.aitravelplanner.account.api.dto;

/** {@code account-api.md} v0.3 §2.5 — email kiểm ở service để trả đúng ACCOUNT_EMAIL_INVALID (TASK-034). */
public record PasswordResetRequest(String email) {
}
