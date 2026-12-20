package com.aitravelplanner.integrations.media;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

/**
 * {@code INTEGRATION_MEDIA=mock|cloudinary} và {@code INTEGRATION_MEDIA_MODERATION=mock|cloudinary} (ADR-E11 mục 4, 7;
 * TASK-070). Prod không khởi động với kho giả hoặc kiểm giả. Không log {@code CLOUDINARY_URL}.
 */
@Configuration
public class MediaIntegrationConfig {

    private static final Logger log = LoggerFactory.getLogger(MediaIntegrationConfig.class);

    @Bean
    public MediaStorage mediaStorage(@Value("${app.integration.media.mode:mock}") String mode,
                                     @Value("${app.integration.media.cloudinary-url:}") String cloudinaryUrl,
                                     @Value("${app.media.mock.base-url:}") String mockBaseUrl,
                                     Clock clock, Environment environment) {
        if ("cloudinary".equalsIgnoreCase(mode)) {
            CloudinaryCredentials credentials = CloudinaryCredentials.parse(
                    cloudinaryUrl == null || cloudinaryUrl.isBlank() ? null : cloudinaryUrl);
            JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
            factory.setReadTimeout(Duration.ofSeconds(10));
            log.info("Media storage: Cloudinary cloud={}", credentials.cloudName());
            return new CloudinaryMediaStorage(RestClient.builder().requestFactory(factory).build(), credentials,
                    clock);
        }
        if (!"mock".equalsIgnoreCase(mode)) {
            throw new IllegalStateException("INTEGRATION_MEDIA must be mock or cloudinary");
        }
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("INTEGRATION_MEDIA=mock is not allowed with profile 'prod'");
        }
        log.warn("Media storage: MOCK (in-memory, lost on restart)");
        return new MockMediaStorage(clock, mockBaseUrl);
    }

    @Bean
    public MediaModeration mediaModeration(@Value("${app.integration.media.moderation:mock}") String mode,
                                           MediaStorage storage, Environment environment) {
        if ("cloudinary".equalsIgnoreCase(mode)) {
            if (!(storage instanceof CloudinaryMediaStorage)) {
                throw new IllegalStateException("INTEGRATION_MEDIA_MODERATION=cloudinary needs INTEGRATION_MEDIA=cloudinary");
            }
            log.info("Media moderation: Cloudinary add-on");
            return new CloudinaryMediaModeration(storage);
        }
        if (!"mock".equalsIgnoreCase(mode)) {
            throw new IllegalStateException("INTEGRATION_MEDIA_MODERATION must be mock or cloudinary");
        }
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("INTEGRATION_MEDIA_MODERATION=mock is not allowed with profile 'prod'");
        }
        log.warn("Media moderation: MOCK (no real content check)");
        return new MockMediaModeration();
    }
}
