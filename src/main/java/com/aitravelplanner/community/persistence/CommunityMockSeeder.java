package com.aitravelplanner.community.persistence;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.ProfileVisibility;
import com.aitravelplanner.community.domain.ShareLevel;
import com.aitravelplanner.itinerary.persistence.ItineraryMockSeeder;
import com.aitravelplanner.trip.persistence.TripMockSeeder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Set;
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

    /** Chuyến chia sẻ mẫu §5: {@code public} của {@code mock:user-a}, bật hiện ngày và chi phí. */
    public static final UUID SHARED_TRIP_1 = UUID.fromString("01900000-0000-7000-8000-0000000c0001");
    /** {@code link} của {@code mock:user-b}, {@code linkToken = mock-link-0002}. */
    public static final UUID SHARED_TRIP_2 = UUID.fromString("01900000-0000-7000-8000-0000000c0002");
    /** {@code public} nhưng chuyến đã bỏ lịch trình ⇒ {@code itinerary = null}. */
    public static final UUID SHARED_TRIP_3 = UUID.fromString("01900000-0000-7000-8000-0000000c0003");

    /** Địa điểm mẫu có đánh giá §5 ({@code place-api.md} §5). */
    public static final UUID REVIEW_PLACE = UUID.fromString("01900000-0000-7000-8000-0000000e0101");
    /** Đánh giá mẫu §5 trên {@code …e0101}: 4 sao của {@code mock:user-a}, 5 của {@code mock:user-b}, 3 của số điện thoại. */
    public static final UUID REVIEW_1 = UUID.fromString("01900000-0000-7000-8000-0000000f0101");
    public static final UUID REVIEW_2 = UUID.fromString("01900000-0000-7000-8000-0000000f0102");
    public static final UUID REVIEW_3 = UUID.fromString("01900000-0000-7000-8000-0000000f0103");
    /** Tài khoản mock đăng nhập bằng số điện thoại ({@code account-api.md} §5). */
    static final UUID MOCK_PHONE_USER_ID = UUID.fromString("01900000-0000-7000-8000-0000000a0005");

    /** Bình luận mẫu §5 trên {@code …c0001}: gốc của {@code mock:user-b}. */
    public static final UUID COMMENT_1 = UUID.fromString("01900000-0000-7000-8000-0000000f0001");
    /** Gốc thứ hai, của chủ bài {@code mock:user-a}. */
    public static final UUID COMMENT_2 = UUID.fromString("01900000-0000-7000-8000-0000000f0002");
    /** Câu trả lời của {@code mock:user-a} cho {@link #COMMENT_1}. */
    public static final UUID COMMENT_3 = UUID.fromString("01900000-0000-7000-8000-0000000f0003");

    private static final Instant SAMPLE_AT = Instant.parse("2026-12-01T00:00:00Z");

    private final CommunityProfileRepository profiles;
    private final CommunityFollowRepository follows;
    private final AccountService accounts;
    private final TripMockSeeder trips;
    private final ItineraryMockSeeder itineraries;
    private final SharedTripRepository shares;
    private final PostCommentRepository comments;
    private final PlaceReviewRepository reviews;

    public CommunityMockSeeder(CommunityProfileRepository profiles, CommunityFollowRepository follows,
                               AccountService accounts, TripMockSeeder trips, ItineraryMockSeeder itineraries,
                               SharedTripRepository shares, PostCommentRepository comments,
                               PlaceReviewRepository reviews) {
        this.profiles = profiles;
        this.follows = follows;
        this.accounts = accounts;
        this.trips = trips;
        this.itineraries = itineraries;
        this.shares = shares;
        this.comments = comments;
        this.reviews = reviews;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seed() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        // Tên "Mock User 2" ở tài khoản (account-api §5 v1.2, TASK-067)
        boolean created = profiles.seed(new CommunityProfile(MOCK_USER_2_ID, null, "mock_user_2", null,
                ProfileVisibility.PUBLIC, null), now);
        // Chỉ theo dõi lúc tạo hồ sơ lần đầu: người dùng đã bỏ theo dõi thì khởi động lại không thêm lại. Tài khoản
        // mock:user-a có thể mang id khác (xoá rồi đăng ký lại) ⇒ bỏ qua thay vì vướng khoá ngoại lúc khởi động.
        if (created && accounts.exists(MOCK_USER_A_ID)) {
            follows.insert(MOCK_USER_2_ID, MOCK_USER_A_ID, now);
        }
        seedSharedTrips();
        seedReviews();
    }

    /**
     * §5: {@code …e0101} có 3 đánh giá (4, 5, 3 sao) của ba tài khoản mock (TASK-064). Chạy mock bảng {@code place}
     * trống ⇒ chỉ chèn khi nơi đã nạp; tài khoản không còn ⇒ bỏ dòng đó; có rồi ⇒ không đụng.
     */
    private void seedReviews() {
        reviews.seed(new PlaceReviewRepository.Row(REVIEW_1, MOCK_USER_A_ID, REVIEW_PLACE, 4,
                "Đáng ghé buổi sáng (mẫu).", SAMPLE_AT.plusSeconds(240), SAMPLE_AT.plusSeconds(240)));
        reviews.seed(new PlaceReviewRepository.Row(REVIEW_2, MOCK_USER_2_ID, REVIEW_PLACE, 5,
                "Rất thích (mẫu).", SAMPLE_AT.plusSeconds(300), SAMPLE_AT.plusSeconds(300)));
        reviews.seed(new PlaceReviewRepository.Row(REVIEW_3, MOCK_PHONE_USER_ID, REVIEW_PLACE, 3, null,
                SAMPLE_AT.plusSeconds(360), SAMPLE_AT.plusSeconds(360)));
    }

    /**
     * Ba chuyến chia sẻ mẫu §5 (TASK-054). Mỗi module tự ghi bảng của mình: chuyến (trip), lịch trình (itinerary),
     * dòng chia sẻ (community). Đã có ⇒ không đụng; chủ không còn ⇒ bỏ qua.
     */
    private void seedSharedTrips() {
        Set<UUID> owners = new HashSet<>();
        if (accounts.exists(MOCK_USER_A_ID)) {
            owners.add(MOCK_USER_A_ID);
        }
        if (accounts.exists(MOCK_USER_2_ID)) {
            owners.add(MOCK_USER_2_ID);
        }
        Set<UUID> present = trips.seed(MOCK_USER_A_ID, MOCK_USER_2_ID, owners);
        if (present.contains(TripMockSeeder.TRIP_1) && itineraries.seedHaNoiTwoDays(TripMockSeeder.TRIP_1)) {
            shares.seed(new SharedTripRepository.Row(SHARED_TRIP_1, TripMockSeeder.TRIP_1, MOCK_USER_A_ID,
                    ShareLevel.PUBLIC, "mock-link-0001", true, true, "Hai ngày Hà Nội (mẫu)", SAMPLE_AT, SAMPLE_AT,
                    SAMPLE_AT), SAMPLE_AT);
            seedComments(owners);
        }
        if (present.contains(TripMockSeeder.TRIP_2) && itineraries.seedDaNangOneDay(TripMockSeeder.TRIP_2)) {
            shares.seed(new SharedTripRepository.Row(SHARED_TRIP_2, TripMockSeeder.TRIP_2, MOCK_USER_2_ID,
                    ShareLevel.LINK, "mock-link-0002", false, false, null, null, SAMPLE_AT, SAMPLE_AT), SAMPLE_AT);
        }
        if (present.contains(TripMockSeeder.TRIP_3)) {
            shares.seed(new SharedTripRepository.Row(SHARED_TRIP_3, TripMockSeeder.TRIP_3, MOCK_USER_A_ID,
                    ShareLevel.PUBLIC, "mock-link-0003", false, false, null, SAMPLE_AT, SAMPLE_AT, SAMPLE_AT),
                    SAMPLE_AT);
        }
    }

    /** §5: {@code …c0001} có 2 bình luận gốc, 1 câu trả lời (TASK-057). Tác giả không còn ⇒ bỏ qua. */
    private void seedComments(Set<UUID> owners) {
        if (!owners.contains(MOCK_USER_A_ID) || !owners.contains(MOCK_USER_2_ID)
                || shares.findByTrip(TripMockSeeder.TRIP_1).filter(r -> r.id().equals(SHARED_TRIP_1)).isEmpty()) {
            return;
        }
        comments.seed(new PostCommentRepository.Row(COMMENT_1, SHARED_TRIP_1, MOCK_USER_2_ID, null,
                "Lịch hợp lý quá, mình sẽ thử (mẫu).", SAMPLE_AT.plusSeconds(60)));
        comments.seed(new PostCommentRepository.Row(COMMENT_2, SHARED_TRIP_1, MOCK_USER_A_ID, null,
                "Nhớ mang áo ấm buổi tối (mẫu).", SAMPLE_AT.plusSeconds(120)));
        comments.seed(new PostCommentRepository.Row(COMMENT_3, SHARED_TRIP_1, MOCK_USER_A_ID, COMMENT_1,
                "Cảm ơn bạn (mẫu).", SAMPLE_AT.plusSeconds(180)));
    }
}
