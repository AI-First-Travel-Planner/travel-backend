package com.aitravelplanner.common.security;

/**
 * Kiểm phiên sau khi IdP đã nhận token (TASK-017): token đã đăng xuất, hoặc danh tính đã xoá tài khoản. Module
 * {@code account} implement — {@code common} không đọc bảng của {@code account} (rule 03 luật 4).
 */
public interface SessionGuard {

    enum Status {
        /** Dùng được. */
        ACTIVE,
        /** Token này đã đăng xuất ({@code account-api.md} §2.6). */
        TOKEN_REVOKED,
        /** Danh tính đã xoá tài khoản — chỉ còn gọi lại {@code DELETE /account/me} (§2.9). */
        IDENTITY_DELETED
    }

    Status statusOf(String token, String subject);

    /** Không kiểm gì — dùng khi chưa có module {@code account} (test lớp web). */
    SessionGuard NONE = (token, subject) -> Status.ACTIVE;
}
