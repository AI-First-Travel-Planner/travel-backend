package com.aitravelplanner.account.application;

import com.aitravelplanner.account.persistence.AccountSessionStore;
import com.aitravelplanner.common.security.Sha256;
import com.aitravelplanner.common.security.SessionGuard;
import com.aitravelplanner.integrations.identity.SignInMethod;
import com.aitravelplanner.integrations.identity.VerifiedIdentity;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * {@code account} implement {@link SessionGuard} (TASK-017, TASK-044): một truy vấn mỗi request — token đã đăng xuất,
 * danh tính đã xoá tài khoản, phiên bị thu hồi, phiên mật khẩu bị thu hồi khi gộp Google (TASK-066), tài khoản số trình
 * sai loại token.
 */
@Component
public class AccountSessionGuard implements SessionGuard {

    private final AccountSessionStore store;
    private final Clock clock;

    public AccountSessionGuard(AccountSessionStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Override
    public Status statusOf(String token, VerifiedIdentity identity) {
        AccountSessionStore.SessionFlags f = store.flags(Sha256.hex(token), Sha256.hex(identity.subject()),
                identity.subject(), clock.instant());
        if (f.tokenRevoked()) {
            return Status.TOKEN_REVOKED;
        }
        if (f.identityDeleted()) {
            return Status.IDENTITY_DELETED;
        }
        // Đặt lại mật khẩu (§2.13) thu hồi mọi token phát trước mốc (TASK-044 FR-T044-4)
        if (f.sessionsValidAfter() != null && identity.issuedAt() != null
                && identity.issuedAt().isBefore(f.sessionsValidAfter())) {
            return Status.TOKEN_REVOKED;
        }
        // Phiên mở bằng custom token cấp trước mốc cũng bị thu hồi dù token được đổi, làm mới sau đó (TASK-185 FR-T185-6)
        if (f.sessionsValidAfter() != null && identity.customTokenIssuedAt() != null
                && identity.customTokenIssuedAt().isBefore(f.sessionsValidAfter())) {
            return Status.TOKEN_REVOKED;
        }
        // Google gộp vào email chưa xác minh (TASK-066 FR-T066-3): phiên mật khẩu đăng nhập không sau mốc bị thu hồi.
        // So auth_time, không so iat: token làm mới từ phiên cũ có iat mới nhưng giữ auth_time.
        if (identity.signInMethod() == SignInMethod.EMAIL_PASSWORD && identity.authTime() != null
                && f.passwordSessionsValidAfter() != null
                && !identity.authTime().isAfter(f.passwordSessionsValidAfter())) {
            return Status.TOKEN_REVOKED;
        }
        // Tài khoản số chỉ nhận token phone/custom — chặn đăng nhập thẳng IdP né bộ đếm (TASK-044 FR-T044-3)
        if (f.phoneAccount() && identity.signInMethod() != SignInMethod.PHONE_PASSWORD) {
            return Status.SIGN_IN_METHOD_NOT_ALLOWED;
        }
        return Status.ACTIVE;
    }
}
