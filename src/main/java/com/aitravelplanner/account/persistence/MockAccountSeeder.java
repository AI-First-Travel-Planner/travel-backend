package com.aitravelplanner.account.persistence;

import com.aitravelplanner.account.application.LegalProperties;
import com.aitravelplanner.account.domain.EmailVerification;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.integrations.identity.VerifiedIdentity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Chỉ khi {@code INTEGRATION_IDENTITY=mock}: tạo sẵn tài khoản ATP cho các magic token đã đăng ký
 * ({@code account-api.md} §5), id cố định để app thử được ngay. {@code mock:google-new} cố ý không có tài khoản.
 * Chạy lại nhiều lần không tạo trùng.
 */
@Component
@ConditionalOnProperty(name = "app.integration.identity.mode", havingValue = "mock", matchIfMissing = true)
public class MockAccountSeeder implements ApplicationRunner {

    public static final UUID USER_A_ID = UUID.fromString("01900000-0000-7000-8000-0000000a0001");
    public static final UUID USER_B_ID = UUID.fromString("01900000-0000-7000-8000-0000000a0002");
    /** Tên mẫu của {@code mock:user-b} (account-api §5 v1.2). */
    public static final String USER_B_NAME = "Mock User 2";
    public static final UUID USER_UNVERIFIED_ID = UUID.fromString("01900000-0000-7000-8000-0000000a0003");
    public static final UUID MAIL_DOWN_ID = UUID.fromString("01900000-0000-7000-8000-0000000a0004");
    /** {@code mock:phone-user} ({@code account-api.md} v1.0.1 §5, TASK-044). */
    public static final UUID PHONE_USER_ID = UUID.fromString("01900000-0000-7000-8000-0000000a0005");
    /** Số mock luôn bị khoá đăng nhập (§5). */
    public static final String LOCKED_PHONE = "+84900000009";

    private static final Logger log = LoggerFactory.getLogger(MockAccountSeeder.class);

    private final AccountRepository accounts;
    private final ConsentRepository consents;
    private final LegalProperties legal;
    private final com.aitravelplanner.account.application.SignInAttempts attempts;

    public MockAccountSeeder(AccountRepository accounts, ConsentRepository consents, LegalProperties legal,
                             com.aitravelplanner.account.application.SignInAttempts attempts) {
        this.attempts = attempts;
        this.accounts = accounts;
        this.consents = consents;
        this.legal = legal;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        MockIdentityProvider mock = new MockIdentityProvider();
        int created = seed(USER_A_ID, mock.verify(MockIdentityProvider.TOKEN_USER_A))
                + seed(USER_B_ID, mock.verify(MockIdentityProvider.TOKEN_USER_B))
                + seed(USER_UNVERIFIED_ID, mock.verify(MockIdentityProvider.TOKEN_USER_UNVERIFIED))
                + seed(MAIL_DOWN_ID, mock.verify(MockIdentityProvider.TOKEN_MAIL_DOWN))
                + seedPhoneUser();
        attempts.seedLock(LOCKED_PHONE, Instant.parse("2100-01-01T00:00:00Z"));
        if (created > 0) {
            log.info("Seeded {} mock accounts", created);
        }
    }

    private int seedPhoneUser() {
        if (accounts.existsById(PHONE_USER_ID)
                || accounts.findByFirebaseUid(MockIdentityProvider.PHONE_USER_SUB).isPresent()) {
            return 0;
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        accounts.save(AccountEntity.createPhone(PHONE_USER_ID, MockIdentityProvider.PHONE_USER_SUB,
                MockIdentityProvider.PHONE_USER_NUMBER, now));
        consents.save(ConsentEntity.create(PHONE_USER_ID, legal.termsVersion(), now));
        return 1;
    }

    private int seed(UUID id, VerifiedIdentity identity) {
        if (accounts.existsById(id) || accounts.findByFirebaseUid(identity.subject()).isPresent()) {
            return 0;
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        EmailVerification verification = identity.emailVerified()
                ? EmailVerification.VERIFIED : EmailVerification.UNVERIFIED;
        AccountEntity account = AccountEntity.create(id, identity.subject(), identity.email(), verification,
                identity.signInMethod(), now);
        if (USER_B_ID.equals(id)) {
            account.rename(USER_B_NAME, now); // account-api §5 (TASK-067): tên mẫu của mock:user-b
        }
        accounts.save(account);
        consents.save(ConsentEntity.create(id, legal.termsVersion(), now));
        return 1;
    }
}
