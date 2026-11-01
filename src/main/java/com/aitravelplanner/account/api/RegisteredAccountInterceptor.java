package com.aitravelplanner.account.api;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Sau guard token (TASK-002): token hợp lệ nhưng {@code sub} chưa có tài khoản ATP ⇒ {@code 403 ACCOUNT_NOT_REGISTERED}
 * (AC-BE-01.2). Có tài khoản ⇒ gắn {@link AccountRef} cho {@link CurrentAccount}.
 * Endpoint công khai (không có principal) và handler {@link AllowUnregistered} được bỏ qua.
 */
@Component
public class RegisteredAccountInterceptor implements HandlerInterceptor {

    static final String ACCOUNT_ATTRIBUTE = RegisteredAccountInterceptor.class.getName() + ".ACCOUNT";

    private final AccountService accountService;

    public RegisteredAccountInterceptor(AccountService accountService) {
        this.accountService = accountService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method) || allowsUnregistered(method)) {
            return true;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedIdentity identity)) {
            return true;
        }
        AccountRef account = accountService.findRef(identity.subject())
                .orElseThrow(() -> new ApiException(ErrorCode.ACCOUNT_NOT_REGISTERED));
        request.setAttribute(ACCOUNT_ATTRIBUTE, account);
        return true;
    }

    private static boolean allowsUnregistered(HandlerMethod method) {
        return method.hasMethodAnnotation(AllowUnregistered.class)
                || AnnotatedElementUtils.hasAnnotation(method.getBeanType(), AllowUnregistered.class);
    }
}
