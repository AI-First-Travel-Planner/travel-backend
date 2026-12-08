package com.aitravelplanner.integrations.routes;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-030 §10 TC-13, TASK-031 §10 TC-09 — chọn adapter tuyến theo {@code INTEGRATION_ROUTES} (ADR-E07). */
class RouteIntegrationConfigTest {

    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(RouteIntegrationConfig.class);

    @Test
    void defaultIsMock() {
        runner.run(ctx -> assertThat(ctx.getBean(RouteProvider.class)).isInstanceOf(MockRouteProvider.class));
    }

    @Test
    void mockWithProdProfile_failsToStart() {
        runner.withPropertyValues("app.integration.routes.mode=mock")
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void realWithoutUrl_failsToStart() {
        runner.withPropertyValues("app.integration.routes.mode=real",
                        "app.integration.routes.valhalla.data-version=3.9.3+osm-2026-12-01")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("VALHALLA_URL");
                });
    }

    @Test
    void realWithoutDataVersion_failsToStart() {
        runner.withPropertyValues("app.integration.routes.mode=real",
                        "app.integration.routes.valhalla.url=http://localhost:8002")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void realWithBadUpdatedAt_failsToStart() {
        runner.withPropertyValues("app.integration.routes.mode=real",
                        "app.integration.routes.valhalla.url=http://localhost:8002",
                        "app.integration.routes.valhalla.data-version=v",
                        "app.integration.routes.valhalla.source-updated-at=01/12/2026")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void realConfigured_usesValhalla() {
        runner.withPropertyValues("app.integration.routes.mode=real",
                        "app.integration.routes.valhalla.url=http://localhost:8002",
                        "app.integration.routes.valhalla.data-version=3.9.3+osm-2026-12-01",
                        "app.integration.routes.valhalla.source-updated-at=2026-12-01T20:58:13Z")
                .run(ctx -> {
                    RouteProvider p = ctx.getBean(RouteProvider.class);
                    assertThat(p).isInstanceOf(ValhallaRouteProvider.class);
                    assertThat(p.dataVersion()).isEqualTo("3.9.3+osm-2026-12-01");
                    assertThat(p.sourceUpdatedAt()).hasToString("2026-12-01T20:58:13Z");
                });
    }

    @Test
    void tc09_vietmapWithoutKey_failsToStart() {
        runner.withPropertyValues("app.integration.routes.mode=vietmap")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("VIETMAP_API_KEY");
                });
    }

    @Test
    void tc09_vietmapWithoutValhalla_walkingIsEstimated() {
        runner.withPropertyValues("app.integration.routes.mode=vietmap",
                        "app.integration.routes.vietmap.api-key=k")
                .run(ctx -> {
                    RouteProvider p = ctx.getBean(RouteProvider.class);
                    assertThat(p).isInstanceOf(ModalRouteProvider.class);
                    ModalRouteProvider m = (ModalRouteProvider) p;
                    assertThat(m.vehicle()).isInstanceOf(VietmapRouteProvider.class);
                    assertThat(m.walking()).isInstanceOf(EstimatedWalkingProvider.class);
                    assertThat(p.dataVersion(RouteProfile.AUTO)).isEqualTo("vietmap-route-v4");
                    assertThat(((VietmapRouteProvider) m.vehicle()).dailyLimit()).isEqualTo(450);
                });
    }

    @Test
    void tc09_vietmapWithValhalla_walkingIsValhalla() {
        runner.withPropertyValues("app.integration.routes.mode=vietmap",
                        "app.integration.routes.vietmap.api-key=k",
                        "app.integration.routes.vietmap.data-version=vm-x",
                        "app.integration.routes.vietmap.daily-limit=100",
                        "app.integration.routes.valhalla.url=http://localhost:8002",
                        "app.integration.routes.valhalla.data-version=3.9.3+osm-2026-12-01")
                .run(ctx -> {
                    ModalRouteProvider m = (ModalRouteProvider) ctx.getBean(RouteProvider.class);
                    assertThat(m.walking()).isInstanceOf(ValhallaRouteProvider.class);
                    assertThat(m.dataVersion(RouteProfile.PEDESTRIAN)).isEqualTo("3.9.3+osm-2026-12-01");
                    assertThat(m.dataVersion(RouteProfile.MOTOR_SCOOTER)).isEqualTo("vm-x");
                    assertThat(((VietmapRouteProvider) m.vehicle()).dailyLimit()).isEqualTo(100);
                });
    }

    @Test
    void tc09_vietmapDailyLimitZero_failsToStart() {
        runner.withPropertyValues("app.integration.routes.mode=vietmap",
                        "app.integration.routes.vietmap.api-key=k",
                        "app.integration.routes.vietmap.daily-limit=0")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void tc09_vietmapWithProdProfile_starts() {
        runner.withPropertyValues("app.integration.routes.mode=vietmap",
                        "app.integration.routes.vietmap.api-key=k")
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }
}
