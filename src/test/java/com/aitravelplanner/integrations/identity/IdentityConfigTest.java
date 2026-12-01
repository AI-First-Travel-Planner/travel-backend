package com.aitravelplanner.integrations.identity;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BUG-006 · Prod dùng Firebase thật thì không được khởi động khi có biến Firebase Auth Emulator. Kiểm tra chạy trước
 * khi tạo {@code FirebaseApp} nên không phụ thuộc app Firebase đã đăng ký trong JVM bởi test khác.
 */
class IdentityConfigTest {

    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(IdentityConfig.class);

    @Test
    void realIdentityWithEmulatorHostAndProdProfile_failsToStart() {
        runner.withPropertyValues("app.integration.identity.mode=real",
                        "app.integration.firebase.project-id=demo-travel",
                        IdentityConfig.EMULATOR_ENV + "=localhost:9099")
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining(IdentityConfig.EMULATOR_ENV)
                            .hasMessageContaining("prod");
                });
    }
}
