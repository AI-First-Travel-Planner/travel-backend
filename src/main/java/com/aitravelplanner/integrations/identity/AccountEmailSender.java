package com.aitravelplanner.integrations.identity;

/**
 * Nhờ IdP gửi thư xác minh email, đặt lại mật khẩu (ADR-E06 sửa 09/12/2026 S1, TASK-034 FR-T034-1).
 * Bản thật: {@link FirebaseAccountEmailSender}. Bản mock: {@link MockAccountEmailSender}.
 */
public interface AccountEmailSender {

    /**
     * @throws EmailRecipientNotFoundException IdP không có danh tính cho email này
     * @throws EmailRateLimitedException       IdP báo vượt hạn mức gửi
     * @throws EmailSendFailedException        không gửi được (mạng, lỗi IdP)
     */
    void sendPasswordReset(String email);

    /**
     * Gửi thư xác minh cho danh tính của ID token đang trình.
     *
     * @throws EmailRateLimitedException IdP báo vượt hạn mức gửi
     * @throws EmailSendFailedException  không gửi được
     */
    void sendEmailVerification(String idToken);
}
