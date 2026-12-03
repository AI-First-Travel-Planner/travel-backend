package com.aitravelplanner.integrations.geocoding;

import java.time.Duration;
import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Chọn adapter tìm điểm đến theo {@code app.integration.maps.mode} (journal 2026-11-04-no-mock-criteria-planner):
 * <ul>
 *   <li>{@code real} (mặc định): có {@code MAPBOX_ACCESS_TOKEN} ⇒ Mapbox Geocoding v6 (ADR-E05); không có ⇒ Photon
 *       (OpenStreetMap, không cần khoá) — không còn danh sách thành phố mock khi chạy.</li>
 *   <li>{@code mock}: danh sách cố định — chỉ dùng cho test (ADR-E07).</li>
 * </ul>
 */
@Configuration
public class GeocodingConfig {

    private static final Logger log = LoggerFactory.getLogger(GeocodingConfig.class);

    @Bean
    public GeocodingClient geocodingClient(
            @Value("${app.experimental.maps.mode:mock}") String mode,
            @Value("${app.experimental.maps.mapbox.access-token:}") String accessToken,
            @Value("${app.experimental.maps.mapbox.base-url:https://api.mapbox.com}") String baseUrl,
            @Value("${app.experimental.maps.mapbox.country:vn}") String country,
            @Value("${app.experimental.maps.mapbox.language:vi}") String language,
            @Value("${app.experimental.maps.mapbox.types:place,locality,district,region}") String types,
            @Value("${app.experimental.maps.mapbox.timeout:PT5S}") Duration timeout,
            @Value("${app.experimental.maps.photon.base-url:https://photon.komoot.io}") String photonUrl,
            @Value("${app.experimental.maps.photon.layers:city,district,locality,state}") String photonLayers,
            @Value("${app.experimental.maps.photon.timeout:PT10S}") Duration photonTimeout,
            @Value("${app.experimental.images.user-agent:ai-travel-planner-backend/0.1}") String userAgent) {
        if (!"real".equalsIgnoreCase(mode == null ? "" : mode.trim())) {
            log.info("Geocoding adapter: MOCK (default off until ADR-E05 integration approved)");
            return new MockGeocodingClient();
        }
        if (accessToken != null && !accessToken.isBlank()) {
            log.info("Geocoding adapter: Mapbox Geocoding v6, country={}", country);
            return new MapboxGeocodingClient(restClient(baseUrl, timeout, null),
                    new MapboxGeocodingClient.Settings(accessToken.trim(), country, language, types));
        }
        log.info("Geocoding adapter: Photon (OpenStreetMap) — no MAPBOX_ACCESS_TOKEN, country={}", country);
        return new PhotonGeocodingClient(restClient(photonUrl, photonTimeout, userAgent),
                new PhotonGeocodingClient.Settings(country.toUpperCase(java.util.Locale.ROOT),
                        Arrays.stream(photonLayers.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList()));
    }

    private static RestClient restClient(String baseUrl, Duration timeout, String userAgent) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        RestClient.Builder builder = RestClient.builder().baseUrl(baseUrl).requestFactory(factory);
        if (userAgent != null) {
            // Máy chủ công cộng của komoot yêu cầu User-Agent nhận diện được; không ghi email/thông tin người dùng
            builder.defaultHeader(HttpHeaders.USER_AGENT, userAgent);
        }
        return builder.build();
    }
}
