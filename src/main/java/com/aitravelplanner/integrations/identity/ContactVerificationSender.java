package com.aitravelplanner.integrations.identity;

/**
 * Gửi thư xác minh email liên hệ ngay sau khi đổi email ({@code account-api.md} v1.3 §2.14, TASK-185). IdP huỷ mọi phiên
 * khi email đổi, nên thư phải gửi bằng phiên mở từ {@code customToken} cấp sau khi đổi, không bằng ID token của request.
 * Bản thật: {@link FirebaseContactVerificationSender}. Bản mock: {@link MockContactVerificationSender}.
 */
public interface ContactVerificationSender {

    /**
     * @throws IdentityUnavailableException    không đổi được {@code customToken} lấy ID token
     * @throws EmailRateLimitedException       IdP báo vượt hạn mức gửi
     * @throws EmailSendFailedException        không gửi được, hoặc quá hạn chờ
     * @throws EmailRecipientNotFoundException IdP không còn danh tính
     */
    void send(String customToken);
}
