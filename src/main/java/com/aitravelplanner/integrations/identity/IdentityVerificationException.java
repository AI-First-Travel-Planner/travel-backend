package com.aitravelplanner.integrations.identity;

/** Token không qua được bước kiểm. Message không chứa token hay dữ liệu người dùng. */
public class IdentityVerificationException extends RuntimeException {

    public enum Reason {
        /** Sai chữ ký, sai {@code iss}/{@code aud}, sai định dạng, phương thức đăng nhập không hỗ trợ. */
        INVALID,
        /** {@code exp} đã qua. */
        EXPIRED,
        /** Không kiểm được vì IdP không trả khoá công khai (lỗi mạng). */
        UNAVAILABLE,
        /** Token đã đăng xuất, hoặc danh tính đã xoá tài khoản (TASK-017) — {@code AUTH_SESSION_REVOKED}. */
        REVOKED
    }

    private final Reason reason;

    public IdentityVerificationException(Reason reason) {
        this(reason, null);
    }

    public IdentityVerificationException(Reason reason, Throwable cause) {
        super("Identity token rejected: " + reason, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
