package com.aitravelplanner.integrations.places;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.util.Locale;

/**
 * Chọn bản thật/mock của {@link PlaceSource} theo {@code app.integration.places.mode} ({@code INTEGRATION_PLACES},
 * ADR-E07). Bản thật chưa có — chờ ADR-E04. Prod không chạy mock (R-BE-09).
 */
@Configuration
public class PlaceSourceConfig {

    private static final Logger log = LoggerFactory.getLogger(PlaceSourceConfig.class);

    @Bean
    public PlaceSource placeSource(@Value("${app.integration.places.mode:mock}") String mode, Environment environment) {
        switch (mode.trim().toLowerCase(Locale.ROOT)) {
            case "mock" -> {
                if (environment.acceptsProfiles(Profiles.of("prod"))) {
                    throw new IllegalStateException(
                            "INTEGRATION_PLACES=mock is not allowed with profile 'prod' (R-BE-09)");
                }
                log.warn("Place source: MOCK (fixed sample places). Never use in prod.");
                return new MockPlaceSource();
            }
            case "real" -> throw new IllegalStateException(
                    "INTEGRATION_PLACES=real: no real place source yet - waiting for ADR-E04");
            default -> throw new IllegalStateException("INTEGRATION_PLACES must be 'mock' or 'real'");
        }
    }
}
