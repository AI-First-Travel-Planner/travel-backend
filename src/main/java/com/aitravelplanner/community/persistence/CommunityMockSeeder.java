package com.aitravelplanner.community.persistence;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.ProfileVisibility;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Dữ liệu mẫu {@code community-api.md} §5, chỉ khi tài khoản mock có mặt ({@code INTEGRATION_IDENTITY=mock}). Chạy
 * sau khi mọi {@code ApplicationRunner} (gồm seeder tài khoản) xong; chạy lại không tạo trùng. {@code mock:user}
 * không có hồ sơ (mặc định {@code private}).
 */
@Component
@ConditionalOnProperty(name = "app.integration.identity.mode", havingValue = "mock", matchIfMissing = true)
public class CommunityMockSeeder {

    /** {@code mock:user-b} (account-api §5). */
    public static final UUID MOCK_USER_2_ID = UUID.fromString("01900000-0000-7000-8000-0000000a0002");

    /** {@code mock:user-a} (account-api §5). */
    public static final UUID MOCK_USER_A_ID = UUID.fromString("01900000-0000-7000-8000-0000000a0001");

    private final CommunityProfileRepository profiles;
    private final CommunityFollowRepository follows;
    private final AccountService accounts;

    public CommunityMockSeeder(CommunityProfileRepository profiles, CommunityFollowRepository follows,
                               AccountService accounts) {
        this.profiles = profiles;
        this.follows = follows;
        this.accounts = accounts;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seed() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        boolean created = profiles.seed(new CommunityProfile(MOCK_USER_2_ID, "Mock User 2", "mock_user_2", null,
                ProfileVisibility.PUBLIC), now);
        // Chỉ theo dõi lúc tạo hồ sơ lần đầu: người dùng đã bỏ theo dõi thì khởi động lại không thêm lại. Tài khoản
        // mock:user-a có thể mang id khác (xoá rồi đăng ký lại) ⇒ bỏ qua thay vì vướng khoá ngoại lúc khởi động.
        if (created && accounts.exists(MOCK_USER_A_ID)) {
            follows.insert(MOCK_USER_2_ID, MOCK_USER_A_ID, now);
        }
    }
}
