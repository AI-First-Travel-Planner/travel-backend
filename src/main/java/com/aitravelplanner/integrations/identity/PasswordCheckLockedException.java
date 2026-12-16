package com.aitravelplanner.integrations.identity;

/** IdP tạm khoá kiểm mật khẩu vì sai nhiều lần ({@code TOO_MANY_ATTEMPTS_TRY_LATER}, TASK-044 FR-T044-9). */
public class PasswordCheckLockedException extends RuntimeException {

    public PasswordCheckLockedException(String message) {
        super(message);
    }
}
