package com.aitravelplanner.account.api;

import com.aitravelplanner.account.application.LegalProperties;
import com.aitravelplanner.common.api.ApiPaths;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Đăng ký guard {@code ACCOUNT_NOT_REGISTERED} (chạy trước idempotency) và {@link CurrentAccount}.
 * Profile {@code prod}: URL điều khoản/chính sách bắt buộc HTTPS (AC-BE-02.1), sai ⇒ không khởi động.
 */
@Configuration
@EnableConfigurationProperties({LegalProperties.class, com.aitravelplanner.account.application.PhoneSignInProperties.class})
public class AccountWebConfig implements WebMvcConfigurer {

    public static final int INTERCEPTOR_ORDER = 0;

    private final RegisteredAccountInterceptor registeredAccountInterceptor;

    public AccountWebConfig(RegisteredAccountInterceptor registeredAccountInterceptor, LegalProperties legal,
                            Environment environment) {
        this.registeredAccountInterceptor = registeredAccountInterceptor;
        validate(legal, environment.acceptsProfiles(Profiles.of("prod")));
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(registeredAccountInterceptor)
                .addPathPatterns(ApiPaths.APP_V1 + "/**")
                .excludePathPatterns(ApiPaths.ACCOUNT_LEGAL)
                .order(INTERCEPTOR_ORDER);
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new CurrentAccountArgumentResolver());
    }

    static void validate(LegalProperties legal, boolean prod) {
        if (legal.termsVersion() == null || legal.termsVersion().isBlank() || legal.termsVersion().length() > 32) {
            throw new IllegalStateException("app.legal.terms-version must be 1-32 characters");
        }
        if (prod && (!isHttps(legal.termsUrl()) || !isHttps(legal.privacyPolicyUrl()))) {
            throw new IllegalStateException("app.legal URLs must be https:// in prod");
        }
    }

    private static boolean isHttps(String url) {
        return url != null && url.startsWith("https://");
    }
}
