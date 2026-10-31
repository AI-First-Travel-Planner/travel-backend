package com.aitravelplanner.common.security;

import com.aitravelplanner.integrations.identity.IdentityConfig;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-002 · R-BE-09: prod không được chạy identity mock. */
class MockIdentityGuardTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(IdentityConfig.class);

    @Test
    void mockModeWithProdProfile_failsStartup() {
        runner.withPropertyValues("app.integration.identity.mode=mock", "spring.profiles.active=prod")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("R-BE-09");
                });
    }

    @Test
    void mockModeWithoutProdProfile_usesMockProvider() {
        runner.withPropertyValues("app.integration.identity.mode=mock")
                .run(context -> assertThat(context).getBean(IdentityProvider.class)
                        .isInstanceOf(MockIdentityProvider.class));
    }

    @Test
    void modeDefaultsToMock() {
        runner.run(context -> assertThat(context).getBean(IdentityProvider.class)
                .isInstanceOf(MockIdentityProvider.class));
    }
}
