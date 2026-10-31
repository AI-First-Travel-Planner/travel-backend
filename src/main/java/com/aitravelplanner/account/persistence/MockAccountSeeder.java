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
    public static final UUID USER_UNVERIFIED_ID = UUID.fromString("01900000-0000-7000-8000-0000000a0003");
    public static final UUID MAIL_DOWN_ID = UUID.fromString("01900000-0000-7000-8000-0000000a0004");

    private static final Logger log = LoggerFactory.getLogger(MockAccountSeeder.class);

    private final AccountRepository accounts;
    private final ConsentRepository consents;
    private final LegalProperties legal;

    public MockAccountSeeder(AccountRepository accounts, ConsentRepository consents, LegalProperties legal) {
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
                + seed(MAIL_DOWN_ID, mock.verify(MockIdentityProvider.TOKEN_MAIL_DOWN));
        if (created > 0) {
            log.info("Seeded {} mock accounts", created);
        }
    }

    private int seed(UUID id, VerifiedIdentity identity) {
        if (accounts.existsById(id) || accounts.findByFirebaseUid(identity.subject()).isPresent()) {
            return 0;
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        EmailVerification verification = identity.emailVerified()
                ? EmailVerification.VERIFIED : EmailVerification.UNVERIFIED;
        accounts.save(AccountEntity.create(id, identity.subject(), identity.email(), verification,
                identity.signInMethod(), now));
        consents.save(ConsentEntity.create(id, legal.termsVersion(), now));
        return 1;
    }
}
