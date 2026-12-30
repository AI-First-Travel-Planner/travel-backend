package com.aitravelplanner.integrations.identity;

import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseOptions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Date;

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

    /** TASK-184 AC-T184-8: thư viện mặc định không giới hạn, một lời gọi treo sẽ chặn mọi việc định kỳ. */
    @Test
    void firebaseOptions_haveConnectAndReadTimeouts() {
        FirebaseOptions options = IdentityConfig.firebaseOptions("demo-travel")
                .setCredentials(GoogleCredentials.create(new AccessToken("test", new Date(Long.MAX_VALUE))))
                .build();

        assertThat(options.getProjectId()).isEqualTo("demo-travel");
        assertThat(options.getConnectTimeout()).isEqualTo(5_000);
        assertThat(options.getReadTimeout()).isEqualTo(10_000);
    }
}
