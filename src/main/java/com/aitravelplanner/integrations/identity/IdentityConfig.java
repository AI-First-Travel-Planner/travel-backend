package com.aitravelplanner.integrations.identity;

import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import java.io.IOException;
import java.io.InputStream;
import java.util.Date;

/**
 * Chọn bản thật/mock của {@link IdentityProvider} theo {@code INTEGRATION_IDENTITY} (ADR-E07).
 *
 * <p>Bản thật có hai đường, do chính Firebase Admin SDK quyết theo biến môi trường của tiến trình:
 * <ul>
 *   <li>Có {@code FIREBASE_AUTH_EMULATOR_HOST} ⇒ dùng Firebase Auth Emulator, không cần khoá service account.
 *       Biến này phải có trong môi trường tiến trình (SDK đọc {@code System.getenv}); khai trong {@code .env} là chưa đủ.</li>
 *   <li>Không có ⇒ đọc khoá service account ở {@code FIREBASE_CONFIG_PATH}.</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(IdentityProperties.class)
public class IdentityConfig {

    static final String EMULATOR_ENV = "FIREBASE_AUTH_EMULATOR_HOST";
    private static final String FIREBASE_APP_NAME = "travel-backend";
    private static final int FIREBASE_CONNECT_TIMEOUT_MS = 5_000;
    private static final int FIREBASE_READ_TIMEOUT_MS = 10_000;
    private static final Logger log = LoggerFactory.getLogger(IdentityConfig.class);

    @Bean
    public IdentityProvider identityProvider(IdentityProperties properties, Environment environment,
                                             ResourceLoader resourceLoader) throws IOException {
        if (properties.identity().mode() == IdentityProperties.Mode.MOCK) {
            if (environment.acceptsProfiles(Profiles.of("prod"))) {
                throw new IllegalStateException(
                        "INTEGRATION_IDENTITY=mock is not allowed with profile 'prod' (R-BE-09)");
            }
            log.warn("Identity provider: MOCK (magic tokens 'mock:*' accepted). Never use in prod.");
            return new MockIdentityProvider();
        }
        // Emulator nhận token không ký ⇒ ai cũng đăng nhập được. Prod dùng Firebase thật thì từ chối khởi động khi biến
        // emulator có mặt (Environment gồm cả biến môi trường của tiến trình mà SDK đọc).
        // SDK đọc System.getenv; Environment còn gồm thuộc tính cấu hình — lấy cả hai để không lọt (review BUG-006).
        String emulator = System.getenv(EMULATOR_ENV);
        if (emulator == null || emulator.isBlank()) {
            emulator = environment.getProperty(EMULATOR_ENV);
        }
        if (emulator != null && !emulator.isBlank() && environment.acceptsProfiles(Profiles.of("prod", "staging"))) {
            throw new IllegalStateException(EMULATOR_ENV + " is set with a deployed profile (prod/staging): the "
                    + "Firebase Auth Emulator accepts unsigned tokens and must never be used in a deployed environment");
        }
        FirebaseApp app = firebaseApp(properties.firebase(), resourceLoader);
        return new FirebaseIdentityProvider(FirebaseAuth.getInstance(app));
    }

    /**
     * Gửi thư xác minh, đặt lại mật khẩu (TASK-034 FR-T034-1): mock theo {@code INTEGRATION_IDENTITY=mock}; thật cần
     * {@code FIREBASE_WEB_API_KEY}, trừ khi dùng emulator.
     */
    @Bean
    public AccountEmailSender accountEmailSender(IdentityProperties properties, Environment environment) {
        if (properties.identity().mode() == IdentityProperties.Mode.MOCK) {
            log.warn("Account email sender: MOCK (no email is sent)");
            return new MockAccountEmailSender();
        }
        String emulator = System.getenv(EMULATOR_ENV);
        if (emulator == null || emulator.isBlank()) {
            emulator = environment.getProperty(EMULATOR_ENV);
        }
        boolean useEmulator = emulator != null && !emulator.isBlank();
        String key = properties.firebase().webApiKey();
        if (key == null || key.isBlank()) {
            if (!useEmulator) {
                throw new IllegalStateException("INTEGRATION_IDENTITY=real needs FIREBASE_WEB_API_KEY "
                        + "(Firebase web API key, used to send verification and password reset emails)");
            }
            key = "emulator";
        }
        String baseUrl = FirebaseAccountEmailSender.baseUrl(useEmulator ? emulator : null);
        log.info("Account email sender: Firebase{}", useEmulator ? " Auth Emulator" : "");
        return new FirebaseAccountEmailSender(FirebaseAccountEmailSender.httpClient(baseUrl), key);
    }

    /**
     * Kiểm mật khẩu cho đăng nhập bằng số điện thoại (TASK-044 FR-T044-9): mock dùng chung trạng thái với
     * {@link MockIdentityProvider}; thật cần {@code FIREBASE_WEB_API_KEY} như {@link #accountEmailSender}, trừ khi dùng
     * emulator.
     */
    @Bean
    public PasswordChecker passwordChecker(IdentityProperties properties, Environment environment,
                                           IdentityProvider identityProvider) {
        if (identityProvider instanceof MockIdentityProvider mock) {
            return new MockPasswordChecker(mock);
        }
        String emulator = System.getenv(EMULATOR_ENV);
        if (emulator == null || emulator.isBlank()) {
            emulator = environment.getProperty(EMULATOR_ENV);
        }
        boolean useEmulator = emulator != null && !emulator.isBlank();
        String key = properties.firebase().webApiKey();
        if (key == null || key.isBlank()) {
            if (!useEmulator) {
                throw new IllegalStateException("INTEGRATION_IDENTITY=real needs FIREBASE_WEB_API_KEY "
                        + "(Firebase web API key, used to check phone account passwords)");
            }
            key = "emulator";
        }
        String baseUrl = FirebaseAccountEmailSender.baseUrl(useEmulator ? emulator : null);
        return new FirebasePasswordChecker(FirebaseAccountEmailSender.httpClient(baseUrl), key);
    }

    /** Gửi thư xác minh email liên hệ sau khi đổi email (TASK-185): chọn bản mock, thật, emulator như trên. */
    @Bean
    public ContactVerificationSender contactVerificationSender(IdentityProperties properties, Environment environment,
                                                               IdentityProvider identityProvider,
                                                               AccountEmailSender accountEmailSender) {
        if (identityProvider instanceof MockIdentityProvider mock) {
            return new MockContactVerificationSender(mock, accountEmailSender);
        }
        String emulator = System.getenv(EMULATOR_ENV);
        if (emulator == null || emulator.isBlank()) {
            emulator = environment.getProperty(EMULATOR_ENV);
        }
        boolean useEmulator = emulator != null && !emulator.isBlank();
        String key = properties.firebase().webApiKey();
        if (key == null || key.isBlank()) {
            if (!useEmulator) {
                throw new IllegalStateException("INTEGRATION_IDENTITY=real needs FIREBASE_WEB_API_KEY "
                        + "(Firebase web API key, used to send contact email verification)");
            }
            key = "emulator";
        }
        return new FirebaseContactVerificationSender(FirebaseAccountEmailSender.httpClient(
                FirebaseAccountEmailSender.baseUrl(useEmulator ? emulator : null),
                FirebaseContactVerificationSender.CONNECT_TIMEOUT, FirebaseContactVerificationSender.READ_TIMEOUT), key);
    }

    /** App Firebase dùng chung cho đăng nhập và đẩy FCM (TASK-069); tạo một lần. */
    public static synchronized FirebaseApp firebaseApp(IdentityProperties.Firebase firebase,
                                                       ResourceLoader resourceLoader)
            throws IOException {
        for (FirebaseApp existing : FirebaseApp.getApps()) {
            if (FIREBASE_APP_NAME.equals(existing.getName())) {
                return existing;
            }
        }
        FirebaseOptions.Builder options = firebaseOptions(firebase.projectId());
        String emulatorHost = System.getenv(EMULATOR_ENV);
        if (emulatorHost != null && !emulatorHost.isBlank()) {
            log.info("Identity provider: Firebase Auth Emulator, project '{}'", firebase.projectId());
            options.setCredentials(GoogleCredentials.create(new AccessToken("emulator", new Date(Long.MAX_VALUE))));
        } else {
            options.setCredentials(serviceAccount(firebase.configPath(), resourceLoader));
            log.info("Identity provider: Firebase project '{}'", firebase.projectId());
        }
        return FirebaseApp.initializeApp(options.build(), FIREBASE_APP_NAME);
    }

    /**
     * Thư viện mặc định không giới hạn thời gian chờ: một lời gọi treo chặn mọi việc định kỳ (TASK-184 FR-T184-6). Áp cho
     * mọi lời gọi Firebase, gồm FCM.
     */
    static FirebaseOptions.Builder firebaseOptions(String projectId) {
        return FirebaseOptions.builder().setProjectId(projectId)
                .setConnectTimeout(FIREBASE_CONNECT_TIMEOUT_MS)
                .setReadTimeout(FIREBASE_READ_TIMEOUT_MS);
    }

    private static GoogleCredentials serviceAccount(String configPath, ResourceLoader resourceLoader)
            throws IOException {
        if (configPath == null || configPath.isBlank()) {
            throw new IllegalStateException("INTEGRATION_IDENTITY=real needs FIREBASE_CONFIG_PATH "
                    + "or the process env var " + EMULATOR_ENV);
        }
        Resource resource = resourceLoader.getResource(configPath);
        if (!resource.exists()) {
            throw new IllegalStateException("Firebase service account file not found: " + configPath);
        }
        try (InputStream in = resource.getInputStream()) {
            return GoogleCredentials.fromStream(in);
        }
    }
}
