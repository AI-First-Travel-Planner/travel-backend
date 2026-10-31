package com.aitravelplanner.account.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Điều khoản hiện hành ({@code account-api.md} §2.1): {@code APP_LEGAL_TERMS_VERSION}, {@code APP_LEGAL_TERMS_URL},
 * {@code APP_LEGAL_PRIVACY_URL}. URL thật phụ thuộc tên miền (OQ-BE-01).
 */
@ConfigurationProperties(prefix = "app.legal")
public record LegalProperties(String termsVersion, String termsUrl, String privacyPolicyUrl) {
}
