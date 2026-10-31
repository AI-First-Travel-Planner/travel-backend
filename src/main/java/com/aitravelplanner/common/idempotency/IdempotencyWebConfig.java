package com.aitravelplanner.common.idempotency;

import com.aitravelplanner.common.api.ApiPaths;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Chạy sau guard {@code ACCOUNT_NOT_REGISTERED} (order 0) để người chưa có tài khoản không tiêu khoá. */
@Configuration
public class IdempotencyWebConfig implements WebMvcConfigurer {

    public static final int INTERCEPTOR_ORDER = 10;

    private final IdempotencyInterceptor interceptor;

    public IdempotencyWebConfig(IdempotencyInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns(ApiPaths.APP_V1 + "/**").order(INTERCEPTOR_ORDER);
    }
}
