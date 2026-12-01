package com.aitravelplanner.integrations.ai;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-011 · FR-T011-2 · AC-AI-01.2 · ADR-E07 — chọn adapter AI theo {@code INTEGRATION_AI}. */
class AiIntegrationConfigTest {

    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(AiIntegrationConfig.class);

    @Test
    void defaultIsMock() {
        runner.run(ctx -> assertThat(ctx.getBean(PlannerModel.class)).isInstanceOf(MockPlannerModel.class));
    }

    @Test
    void mockWithoutProd_usesMock() {
        runner.withPropertyValues("app.integration.ai.mode=mock")
                .run(ctx -> assertThat(ctx).hasSingleBean(PlannerModel.class)
                        .getBean(PlannerModel.class).isInstanceOf(MockPlannerModel.class));
    }

    @Test
    void mockWithProdProfile_failsToStart() {
        runner.withPropertyValues("app.integration.ai.mode=mock")
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void real_failsToStart_noRealModelYet() {
        runner.withPropertyValues("app.integration.ai.mode=real")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("ADR-E03");
                });
    }
}
