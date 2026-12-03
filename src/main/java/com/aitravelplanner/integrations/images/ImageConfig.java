package com.aitravelplanner.integrations.images;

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
 * Chọn nguồn ảnh theo {@code app.integration.images.mode} (mock | real — ADR-E07). Mặc định theo
 * {@code INTEGRATION_PLACES}: bật place thật thì ảnh cũng thật, không cần khoá.
 */
@Configuration
public class ImageConfig {

    private static final Logger log = LoggerFactory.getLogger(ImageConfig.class);

    @Bean
    public ImageClient imageClient(
            @Value("${app.experimental.images.mode:mock}") String mode,
            @Value("${app.experimental.images.languages:vi,en}") String languages,
            @Value("${app.experimental.images.thumb-width:800}") int thumbWidth,
            @Value("${app.experimental.images.timeout:PT10S}") Duration timeout,
            @Value("${app.experimental.images.user-agent:ai-travel-planner-backend/0.1}") String userAgent) {
        if (!"real".equalsIgnoreCase(mode == null ? "" : mode.trim())) {
            log.warn("Image adapter: MOCK — images are placeholder SVGs. "
                    + "Set INTEGRATION_IMAGES=real (or INTEGRATION_PLACES=real) for Wikimedia images");
            return new MockImageClient();
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        RestClient restClient = RestClient.builder()
                .requestFactory(factory)
                // Chính sách Wikimedia: User-Agent có thông tin liên hệ, thiếu ⇒ dễ bị 429 (đo thật 04/11).
                // Dùng URL dự án, không ghi email cá nhân hay thông tin người dùng
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .build();
        log.info("Image adapter: Wikimedia (Wikipedia {}, Wikidata, Commons)", languages);
        return new WikimediaImageClient(restClient, new WikimediaImageClient.Settings(
                Arrays.stream(languages.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList(),
                thumbWidth, 20_000));
    }
}
