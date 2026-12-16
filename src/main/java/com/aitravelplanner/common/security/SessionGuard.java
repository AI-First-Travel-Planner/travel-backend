package com.aitravelplanner.common.security;

import com.aitravelplanner.integrations.identity.VerifiedIdentity;

/**
 * Kiểm phiên sau khi IdP đã nhận token (TASK-017, TASK-044): token đã đăng xuất, danh tính đã xoá tài khoản, phiên bị
 * thu hồi khi đặt lại mật khẩu, tài khoản số điện thoại trình token không phải của số. Module {@code account} implement
 * — {@code common} không đọc bảng của {@code account} (rule 03 luật 4).
 */
public interface SessionGuard {

    enum Status {
        /** Dùng được. */
        ACTIVE,
        /** Token này đã đăng xuất ({@code account-api.md} §2.6), hoặc phát trước lần đặt lại mật khẩu (§2.13). */
        TOKEN_REVOKED,
        /** Danh tính đã xoá tài khoản — chỉ còn gọi lại {@code DELETE /account/me} (§2.9). */
        IDENTITY_DELETED,
        /** Tài khoản số điện thoại trình token {@code password}/{@code google.com} (TASK-044 FR-T044-3). */
        SIGN_IN_METHOD_NOT_ALLOWED
    }

    Status statusOf(String token, VerifiedIdentity identity);

    /** Không kiểm gì — dùng khi chưa có module {@code account} (test lớp web). */
    SessionGuard NONE = (token, identity) -> Status.ACTIVE;
}
