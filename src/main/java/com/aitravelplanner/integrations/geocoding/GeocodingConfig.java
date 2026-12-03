package com.aitravelplanner.integrations.geocoding;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Locale;

/**
 * Chọn adapter tìm điểm đến theo {@code app.integration.maps.mode} ({@code INTEGRATION_MAPS}, ADR-E07):
 * <ul>
 *   <li>{@code mock}: bản mock nội bộ (danh mục chính đọc từ Database). Prod không chạy mock.</li>
 *   <li>{@code real}: Mapbox Geocoding v6 — bắt buộc có {@code MAPBOX_ACCESS_TOKEN} (ADR-E05).</li>
 * </ul>
 */
@Configuration
public class GeocodingConfig {

    private static final Logger log = LoggerFactory.getLogger(GeocodingConfig.class);

    @Bean
    public GeocodingClient geocodingClient(
            @Value("${app.integration.maps.mode:${INTEGRATION_MAPS:mock}}") String mode,
            @Value("${app.integration.maps.mapbox.access-token:${MAPBOX_ACCESS_TOKEN:}}") String accessToken,
            @Value("${app.integration.maps.mapbox.base-url:https://api.mapbox.com}") String baseUrl,
            @Value("${app.integration.maps.mapbox.country:vn}") String country,
            @Value("${app.integration.maps.mapbox.language:vi}") String language,
            @Value("${app.integration.maps.mapbox.types:place,locality,district,region}") String types,
            @Value("${app.integration.maps.mapbox.timeout:PT5S}") String timeoutRaw,
            Environment environment) {
        String normalizedMode = mode == null ? "" : mode.trim().toLowerCase(Locale.ROOT);
        Duration timeout = (timeoutRaw == null || timeoutRaw.isBlank())
                ? Duration.ofSeconds(5)
                : DurationStyle.detectAndParse(timeoutRaw.trim());
        switch (normalizedMode) {
            case "mock" -> {
                if (environment.acceptsProfiles(Profiles.of("prod"))) {
                    throw new IllegalStateException("INTEGRATION_MAPS=mock is not allowed with profile 'prod'");
                }
                log.info("Geocoding adapter: MOCK");
                return new MockGeocodingClient();
            }
            case "real" -> {
                if (accessToken == null || accessToken.isBlank()) {
                    throw new IllegalStateException("INTEGRATION_MAPS=real requires MAPBOX_ACCESS_TOKEN (ADR-E05)");
                }
                log.info("Geocoding adapter: Mapbox Geocoding v6, country={}", country);
                return new MapboxGeocodingClient(restClient(baseUrl, timeout),
                        new MapboxGeocodingClient.Settings(accessToken.trim(), country, language, types));
            }
            default -> throw new IllegalStateException("INTEGRATION_MAPS must be 'mock' or 'real'");
        }
    }

    private static RestClient restClient(String baseUrl, Duration timeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }
}
