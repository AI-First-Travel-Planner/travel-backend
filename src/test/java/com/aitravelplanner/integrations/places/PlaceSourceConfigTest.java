package com.aitravelplanner.integrations.places;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-008 · FR-T008-6 · R-BE-09 · ADR-E07 — chọn adapter dữ liệu địa điểm theo {@code INTEGRATION_PLACES}. */
class PlaceSourceConfigTest {

    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PlaceSourceConfig.class);

    @Test
    void mockWithoutProd_usesMockPlaceSource() {
        runner.withPropertyValues("app.integration.places.mode=mock")
                .run(ctx -> assertThat(ctx).hasSingleBean(PlaceSource.class)
                        .getBean(PlaceSource.class).isInstanceOf(MockPlaceSource.class));
    }

    @Test
    void defaultIsMock() {
        runner.run(ctx -> assertThat(ctx.getBean(PlaceSource.class)).isInstanceOf(MockPlaceSource.class));
    }

    @Test
    void mockWithProdProfile_failsToStart() {
        runner.withPropertyValues("app.integration.places.mode=mock")
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void real_failsToStart_noRealSourceYet() {
        runner.withPropertyValues("app.integration.places.mode=real")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("ADR-E04");
                });
    }
}
