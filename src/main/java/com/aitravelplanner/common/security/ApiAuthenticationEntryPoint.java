package com.aitravelplanner.common.security;

import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.ErrorResponseWriter;
import com.aitravelplanner.integrations.identity.IdentityVerificationException.Reason;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Endpoint cần đăng nhập mà không có principal ⇒ trả envelope lỗi đúng mã {@code account-api.md} §4.1.
 */
@Component
public class ApiAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ErrorResponseWriter writer;

    public ApiAuthenticationEntryPoint(ErrorResponseWriter writer) {
        this.writer = writer;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        Object failure = request.getAttribute(BearerTokenAuthenticationFilter.FAILURE_ATTRIBUTE);
        writer.write(response, codeFor(failure instanceof Reason reason ? reason : null));
    }

    static ErrorCode codeFor(Reason reason) {
        if (reason == null) {
            return ErrorCode.AUTH_TOKEN_MISSING;
        }
        return switch (reason) {
            case EXPIRED -> ErrorCode.AUTH_TOKEN_EXPIRED;
            case UNAVAILABLE -> ErrorCode.COMMON_SERVICE_UNAVAILABLE;
            case INVALID -> ErrorCode.AUTH_TOKEN_INVALID;
            case REVOKED -> ErrorCode.AUTH_SESSION_REVOKED;
        };
    }
}
