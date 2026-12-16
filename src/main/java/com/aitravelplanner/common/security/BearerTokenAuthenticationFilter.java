package com.aitravelplanner.common.security;

import com.aitravelplanner.common.api.ApiPaths;
import org.springframework.http.HttpMethod;

import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.IdentityVerificationException;
import com.aitravelplanner.integrations.identity.VerifiedIdentity;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Đọc {@code Authorization: Bearer <idToken>}, kiểm qua {@link IdentityProvider}, đặt principal vào SecurityContext.
 * Không tự trả lỗi: ghi lý do vào request attribute để {@link ApiAuthenticationEntryPoint} chọn mã lỗi —
 * nhờ vậy đường dẫn công khai vẫn đi qua được dù client gửi token hỏng.
 * Không phải Spring bean (tránh Boot tự đăng ký thành servlet filter thứ hai); tạo trong {@link SecurityConfig}.
 * Không log header hay token (rule 04).
 */
public class BearerTokenAuthenticationFilter extends OncePerRequestFilter {

    public static final String FAILURE_ATTRIBUTE = BearerTokenAuthenticationFilter.class.getName() + ".FAILURE";
    private static final String BEARER_PREFIX = "Bearer ";

    private final IdentityProvider identityProvider;
    private final SessionGuard sessions;

    public BearerTokenAuthenticationFilter(IdentityProvider identityProvider) {
        this(identityProvider, SessionGuard.NONE);
    }

    public BearerTokenAuthenticationFilter(IdentityProvider identityProvider, SessionGuard sessions) {
        this.identityProvider = identityProvider;
        this.sessions = sessions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = bearerToken(request.getHeader(HttpHeaders.AUTHORIZATION));
        if (token != null) {
            try {
                VerifiedIdentity identity = identityProvider.verify(token);
                // Token vừa OTP chỉ dùng để đăng ký và đặt lại mật khẩu (account-api.md v1.0 §1.1, TASK-044 FR-T044-2)
                if (identity.otp() && !isOtpPath(request)) {
                    throw new IdentityVerificationException(IdentityVerificationException.Reason.INVALID);
                }
                SessionGuard.Status status;
                try {
                    status = sessions.statusOf(token, identity);
                } catch (RuntimeException e) {
                    // CSDL không kiểm được phiên ⇒ 503 có envelope, đường dẫn công khai vẫn qua (review TASK-017).
                    throw new IdentityVerificationException(IdentityVerificationException.Reason.UNAVAILABLE, e);
                }
                // Token đã đăng xuất ⇒ 401 mọi nơi; danh tính đã xoá ⇒ chỉ còn gọi lại DELETE /account/me (TASK-017).
                if (status == SessionGuard.Status.TOKEN_REVOKED
                        || (status == SessionGuard.Status.IDENTITY_DELETED && !isAccountDeletion(request))) {
                    throw new IdentityVerificationException(IdentityVerificationException.Reason.REVOKED);
                }
                if (status == SessionGuard.Status.SIGN_IN_METHOD_NOT_ALLOWED) {
                    throw new IdentityVerificationException(IdentityVerificationException.Reason.INVALID);
                }
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                        AuthenticatedIdentity.from(identity), null, List.of()));
                SecurityContextHolder.setContext(context);
            } catch (IdentityVerificationException e) {
                request.setAttribute(FAILURE_ATTRIBUTE, e.reason());
            }
        }
        chain.doFilter(request, response);
    }

    private static boolean isAccountDeletion(HttpServletRequest request) {
        return HttpMethod.DELETE.matches(request.getMethod())
                && ApiPaths.ACCOUNT_ME.equals(request.getRequestURI().substring(request.getContextPath().length()));
    }

    private static boolean isOtpPath(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return HttpMethod.POST.matches(request.getMethod())
                && (ApiPaths.ACCOUNT_PHONE_REGISTRATIONS.equals(path) || ApiPaths.ACCOUNT_PHONE_PASSWORD_RESETS.equals(path));
    }

    /** {@code null} khi thiếu header, không phải Bearer, hoặc Bearer rỗng ⇒ coi là thiếu token. */
    public static String bearerToken(String header) {
        if (header == null || header.length() <= BEARER_PREFIX.length()
                || !header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return null;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        return token.isEmpty() ? null : token;
    }
}
