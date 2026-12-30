package com.aitravelplanner.integrations.identity;

/**
 * Cổng duy nhất để module khác kiểm ID token (rule 03 luật 1, R-BE-07).
 * Bản thật: {@link FirebaseIdentityProvider}. Bản mock: {@link MockIdentityProvider} (ADR-E07, account-api §5).
 */
public interface IdentityProvider {

    /**
     * @param idToken chuỗi token sau {@code Bearer }
     * @return danh tính đã kiểm
     * @throws IdentityVerificationException khi token bị từ chối
     */
    VerifiedIdentity verify(String idToken);

    /**
     * Xoá danh tính ở IdP (xoá tài khoản — {@code account-api.md} §2.9 bước 3, TASK-017). Danh tính không còn ⇒ coi là
     * xong, gọi lại an toàn.
     *
     * @throws IdentityUnavailableException khi IdP không xoá được
     */
    void deleteUser(String subject);

    /**
     * Trạng thái xác minh email hiện tại ở IdP (TASK-034 FR-T034-3) — người dùng có thể vừa xác minh trên trình duyệt.
     *
     * @throws IdentityUnavailableException khi IdP không trả lời
     */
    boolean isEmailVerified(String subject);

    // --- Tài khoản số điện thoại (account-api.md v1.0 §2.11–2.13, ADR-E06 P2, TASK-044) ---

    /**
     * Gắn email nội bộ và mật khẩu cho danh tính (sau OTP).
     *
     * @throws IdentityUnavailableException khi IdP không gắn được
     */
    void attachPassword(String subject, String email, String password);

    /** Gỡ phương thức mật khẩu vừa gắn (bù khi tạo tài khoản lỗi sau khi đã gắn). Lỗi chỉ log, không ném. */
    void detachPassword(String subject);

    /**
     * Gỡ mật khẩu khỏi danh tính khi Google gộp vào email chưa xác minh (TASK-066 FR-T066-4). Gọi lại an toàn.
     *
     * @return {@code true} khi danh tính có mật khẩu và đã gỡ; {@code false} khi không có hoặc danh tính không còn
     * @throws IdentityUnavailableException khi IdP không trả lời hoặc không gỡ được
     */
    boolean unlinkPassword(String subject);

    /**
     * @throws IdentityUnavailableException khi IdP không đặt được
     */
    void updatePassword(String subject, String password);

    /**
     * Thu hồi refresh token: máy khác phải đăng nhập lại.
     *
     * @throws IdentityUnavailableException khi IdP không thu hồi được
     */
    void revokeSessions(String subject);

    /**
     * Email đang gắn với danh tính ở IdP; {@code null} khi không có hoặc danh tính không còn.
     *
     * @throws IdentityUnavailableException khi IdP không trả lời
     */
    String currentEmail(String subject);

    /**
     * Custom token để App gọi {@code signInWithCustomToken}. {@code issuedAt} nằm trong token ở claim {@code ct_iat}, đọc
     * lại ở {@link VerifiedIdentity#customTokenIssuedAt()} (TASK-185 §6.4).
     *
     * @throws IdentityUnavailableException khi IdP không tạo được
     */
    String createCustomToken(String subject, java.time.Instant issuedAt);

    // --- Email liên hệ (account-api.md v1.0 §2.14, ADR-E06 P4, TASK-045) ---

    /**
     * Đổi email của danh tính ở IdP, đặt trạng thái xác minh.
     *
     * @throws EmailAlreadyInUseException khi email đã gắn với danh tính khác
     * @throws IdentityUnavailableException khi IdP không đổi được
     */
    void updateEmail(String subject, String email, boolean emailVerified);
}
