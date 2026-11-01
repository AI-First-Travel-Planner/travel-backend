package com.aitravelplanner.account.api;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** Cấp {@link AccountRef} do {@link RegisteredAccountInterceptor} tra sẵn cho tham số {@link CurrentAccount}. */
public class CurrentAccountArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentAccount.class)
                && AccountRef.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Object account = webRequest.getAttribute(RegisteredAccountInterceptor.ACCOUNT_ATTRIBUTE,
                RequestAttributes.SCOPE_REQUEST);
        if (account instanceof AccountRef ref) {
            return ref;
        }
        throw new ApiException(ErrorCode.ACCOUNT_NOT_REGISTERED);
    }
}
