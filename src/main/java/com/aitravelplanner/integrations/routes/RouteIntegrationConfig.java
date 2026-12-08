package com.aitravelplanner.integrations.routes;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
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
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * Chọn bản thật/mock của {@link RouteProvider} theo {@code app.integration.routes.mode} ({@code INTEGRATION_ROUTES},
 * ADR-E07): {@code mock} · {@code real} — Valhalla tự dựng mọi profile (ADR-E05 sửa 08/12/2026) · {@code vietmap} —
 * Vietmap cho xe, đi bộ Valhalla nếu có cấu hình, không thì ước lượng (sửa 09/12/2026, TASK-031). Prod không chạy mock.
 */
@Configuration
public class RouteIntegrationConfig {

    private static final Logger log = LoggerFactory.getLogger(RouteIntegrationConfig.class);
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    @Bean
    public RouteProvider routeProvider(@Value("${app.integration.routes.mode:mock}") String mode,
                                       @Value("${app.integration.routes.valhalla.url:}") String url,
                                       @Value("${app.integration.routes.valhalla.data-version:}") String dataVersion,
                                       @Value("${app.integration.routes.valhalla.source-updated-at:}")
                                       String sourceUpdatedAt,
                                       @Value("${app.integration.routes.vietmap.url:https://maps.vietmap.vn}")
                                       String vietmapUrl,
                                       @Value("${app.integration.routes.vietmap.api-key:}") String vietmapKey,
                                       @Value("${app.integration.routes.vietmap.data-version:"
                                               + VietmapRouteProvider.DEFAULT_DATA_VERSION + "}")
                                       String vietmapDataVersion,
                                       @Value("${app.integration.routes.vietmap.daily-limit:450}") int vietmapDailyLimit,
                                       ObjectProvider<Clock> clock,
                                       Environment environment) {
        switch (mode.trim().toLowerCase(Locale.ROOT)) {
            case "mock" -> {
                if (environment.acceptsProfiles(Profiles.of("prod"))) {
                    throw new IllegalStateException("INTEGRATION_ROUTES=mock is not allowed with profile 'prod'");
                }
                log.warn("Routes: MOCK (straight-line estimates). Never use in prod.");
                return new MockRouteProvider();
            }
            case "real" -> {
                return valhalla(url.trim(), dataVersion.trim(), sourceUpdatedAt.trim());
            }
            case "vietmap" -> {
                if (vietmapKey.isBlank()) {
                    throw new IllegalStateException("INTEGRATION_ROUTES=vietmap requires VIETMAP_API_KEY (ADR-E05)");
                }
                if (vietmapDailyLimit <= 0) {
                    throw new IllegalStateException("VIETMAP_DAILY_LIMIT must be > 0");
                }
                RouteProvider vehicle = new VietmapRouteProvider(httpClient(vietmapUrl.trim()), vietmapKey.trim(),
                        vietmapDataVersion.trim(), vietmapDailyLimit, clock.getIfAvailable(Clock::systemUTC));
                RouteProvider walking = url.isBlank() || dataVersion.isBlank()
                        ? new EstimatedWalkingProvider()
                        : valhalla(url.trim(), dataVersion.trim(), sourceUpdatedAt.trim());
                log.info("Routes: Vietmap dataVersion={} dailyLimit={}; walking={}", vietmapDataVersion.trim(),
                        vietmapDailyLimit, walking.dataVersion());
                return new ModalRouteProvider(vehicle, walking);
            }
            default -> throw new IllegalStateException("INTEGRATION_ROUTES must be 'mock', 'real' or 'vietmap'");
        }
    }

    private static RouteProvider valhalla(String url, String dataVersion, String sourceUpdatedAt) {
        if (url.isEmpty() || dataVersion.isEmpty()) {
            throw new IllegalStateException(
                    "INTEGRATION_ROUTES=real requires VALHALLA_URL and VALHALLA_DATA_VERSION (ADR-E05)");
        }
        Instant updatedAt = null;
        if (!sourceUpdatedAt.isEmpty()) {
            try {
                updatedAt = Instant.parse(sourceUpdatedAt);
            } catch (DateTimeParseException e) {
                throw new IllegalStateException("VALHALLA_SOURCE_UPDATED_AT must be ISO-8601 instant", e);
            }
        }
        log.info("Routes: Valhalla dataVersion={}", dataVersion);
        return new ValhallaRouteProvider(httpClient(url), dataVersion, updatedAt);
    }

    static RestClient.Builder httpClient(String baseUrl) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        factory.setReadTimeout(READ_TIMEOUT);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory);
    }
}
