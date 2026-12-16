package com.aitravelplanner.account.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code app.account.phone-sign-in.hmac-key} ({@code PHONE_SIGN_IN_HMAC_KEY}): khoá HMAC cho bộ đếm sai mật khẩu
 * (TASK-044 FR-T044-7). Bắt buộc khi {@code INTEGRATION_IDENTITY=real}; mock dùng khoá dev cố định.
 */
@ConfigurationProperties(prefix = "app.account.phone-sign-in")
public record PhoneSignInProperties(String hmacKey) {
}
