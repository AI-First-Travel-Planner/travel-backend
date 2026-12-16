package com.aitravelplanner.integrations.identity;

/**
 * Kiểm mật khẩu của danh tính email/mật khẩu ở IdP (TASK-044 FR-T044-9, ADR-E06 P2). Không trả token của IdP.
 * Bản thật: {@link FirebasePasswordChecker}. Bản mock: {@link MockPasswordChecker}.
 */
public interface PasswordChecker {

    /**
     * @return {@code true} khi đúng mật khẩu; {@code false} khi sai mật khẩu, không có email, danh tính bị khoá vĩnh viễn
     * @throws PasswordCheckLockedException IdP tạm khoá vì sai nhiều lần
     * @throws IdentityUnavailableException không kiểm được (mạng, lỗi IdP)
     */
    boolean check(String email, String password);
}
