package com.aitravelplanner.integrations.placedata;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Chọn nguồn dữ liệu địa điểm theo {@code app.integration.places.mode} (mock | real — ADR-E07). */
@Configuration
public class PlaceDataConfig {

    private static final Logger log = LoggerFactory.getLogger(PlaceDataConfig.class);

    @Bean
    public PlaceDataClient placeDataClient(
            @Value("${app.experimental.placedata.mode:mock}") String mode,
            @Value("${app.experimental.placedata.overpass.urls:https://overpass-api.de/api/interpreter}") String urls,
            @Value("${app.experimental.placedata.overpass.timeout:PT90S}") Duration timeout,
            @Value("${app.experimental.placedata.overpass.radius-meters:8000}") int radiusMeters,
            @Value("${app.experimental.placedata.overpass.fetch-limit:300}") int fetchLimit,
            @Value("${app.experimental.placedata.max-sights:60}") int maxSights,
            @Value("${app.experimental.placedata.max-food:30}") int maxFood) {
        if (!"real".equalsIgnoreCase(mode == null ? "" : mode.trim())) {
            log.warn("Place data adapter: MOCK — places are fake \"(mock)\" samples. "
                    + "Unset INTEGRATION_PLACES or set INTEGRATION_PLACES=real for OpenStreetMap data");
            return new MockPlaceDataClient();
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(timeout);
        RestClient restClient = RestClient.builder()
                .requestFactory(factory)
                // Overpass yêu cầu User-Agent nhận diện được; không ghi email hay thông tin người dùng
                .defaultHeader(HttpHeaders.USER_AGENT, "ai-travel-planner-backend/0.1")
                .build();
        // Giới hạn phía Overpass ngắn hơn read timeout của client (thời gian xếp hàng ở máy chủ công cộng tính vào
        // read timeout) để nhận được remark lỗi thay vì đứt kết nối. Nạp chạy nền nên chờ lâu không chặn người dùng.
        int serverTimeout = (int) Math.min(60, Math.max(10, timeout.toSeconds() - 20));
        List<String> servers = Arrays.stream(urls.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        log.info("Place data adapter: OpenStreetMap Overpass ({} server(s)), radius={}m", servers.size(), radiusMeters);
        return new OverpassPlaceDataClient(restClient, servers,
                new OverpassPlaceDataClient.Settings(radiusMeters, serverTimeout, fetchLimit, maxSights, maxFood));
    }
}
