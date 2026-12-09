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
}
