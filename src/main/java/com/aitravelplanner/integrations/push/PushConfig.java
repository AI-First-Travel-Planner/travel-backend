package com.aitravelplanner.integrations.push;

import com.aitravelplanner.integrations.identity.IdentityConfig;
import com.aitravelplanner.integrations.identity.IdentityProperties;
import com.google.firebase.messaging.FirebaseMessaging;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.ResourceLoader;

import java.io.IOException;

/**
 * {@code INTEGRATION_PUSH=mock|fcm} (ADR-E12 mục 8, TASK-069). {@code fcm} dùng chung khoá dịch vụ Firebase của đăng
 * nhập ({@code FIREBASE_CONFIG_PATH}). Prod không chạy với {@code mock}.
 */
@Configuration
public class PushConfig {

    private static final Logger log = LoggerFactory.getLogger(PushConfig.class);

    @Bean
    public PushSender pushSender(@Value("${app.integration.push.mode:mock}") String mode,
                                 IdentityProperties identity, ResourceLoader resourceLoader, Environment environment)
            throws IOException {
        if ("fcm".equalsIgnoreCase(mode)) {
            log.info("Push sender: FCM");
            return new FcmPushSender(FirebaseMessaging.getInstance(
                    IdentityConfig.firebaseApp(identity.firebase(), resourceLoader)));
        }
        if (!"mock".equalsIgnoreCase(mode)) {
            throw new IllegalStateException("INTEGRATION_PUSH must be mock or fcm");
        }
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("INTEGRATION_PUSH=mock is not allowed with profile 'prod'");
        }
        log.warn("Push sender: MOCK (no push is sent)");
        return new MockPushSender();
    }
}
