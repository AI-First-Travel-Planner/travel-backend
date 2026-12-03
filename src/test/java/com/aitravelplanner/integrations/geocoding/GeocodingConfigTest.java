package com.aitravelplanner.integrations.geocoding;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** Chọn adapter địa điểm theo {@code INTEGRATION_MAPS} ({@code mock} | {@code real}). */
class GeocodingConfigTest {

    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(GeocodingConfig.class);

    @Test
    void defaultIsMock() {
        runner.run(ctx -> assertThat(ctx.getBean(GeocodingClient.class)).isInstanceOf(MockGeocodingClient.class));
    }

    @Test
    void mockWithoutProd_usesMock() {
        runner.withPropertyValues("app.integration.maps.mode=mock")
                .run(ctx -> assertThat(ctx).hasSingleBean(GeocodingClient.class)
                        .getBean(GeocodingClient.class).isInstanceOf(MockGeocodingClient.class));
    }

    @Test
    void mockWithProdProfile_failsToStart() {
        runner.withPropertyValues("app.integration.maps.mode=mock")
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void realWithoutToken_failsToStart() {
        runner.withPropertyValues("app.integration.maps.mode=real")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("MAPBOX_ACCESS_TOKEN");
                });
    }

    @Test
    void realWithToken_usesMapboxGeocodingV6() {
        runner.withPropertyValues("app.integration.maps.mode=real",
                        "app.integration.maps.mapbox.access-token=pk.test-token")
                .run(ctx -> assertThat(ctx).hasSingleBean(GeocodingClient.class)
                        .getBean(GeocodingClient.class).isInstanceOf(MapboxGeocodingClient.class));
    }

    @Test
    void invalidMode_failsToStart() {
        runner.withPropertyValues("app.integration.maps.mode=invalid")
                .run(ctx -> assertThat(ctx).hasFailed());
    }
}
