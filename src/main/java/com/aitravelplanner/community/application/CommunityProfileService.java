package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.ProfileVisibility;
import com.aitravelplanner.community.domain.Usernames;
import com.aitravelplanner.community.persistence.CommunityFollowRepository;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Hồ sơ cộng đồng của người gọi (FR-BE-47, TASK-046). Log chỉ id — không log tên, giới thiệu. */
@Service
public class CommunityProfileService {

    static final int DISPLAY_NAME_MAX = 50;
    static final int BIO_MAX = 280;

    private final CommunityProfileRepository repository;
    private final CommunityFollowRepository follows;
    private final TransactionTemplate tx;

    public CommunityProfileService(CommunityProfileRepository repository, CommunityFollowRepository follows,
                                   TransactionTemplate tx) {
        this.repository = repository;
        this.follows = follows;
        this.tx = tx;
    }

    /** Hồ sơ của mình kèm số đếm; chưa có dòng ⇒ hồ sơ trống, {@code private}. */
    public MyProfile get(AccountRef account) {
        return tx.execute(s -> withCounts(repository.find(account.id())
                .orElseGet(() -> CommunityProfile.empty(account.id()))));
    }

    /**
     * Thay cả hồ sơ ({@code community-api.md} §2.1). {@code profileVisibility = null} ⇒ giữ giá trị cũ.
     *
     * @throws ApiException {@code COMMON_VALIDATION_FAILED} kèm lỗi trường · {@code COMMUNITY_USERNAME_TAKEN}
     */
    public MyProfile replace(AccountRef account, String displayName, String username, String bio,
                             String profileVisibility) {
        List<FieldErrorItem> errors = new ArrayList<>();
        String name = displayName == null ? null : displayName.strip();
        if (name == null || name.isEmpty() || characters(name) > DISPLAY_NAME_MAX) {
            errors.add(fieldError("displayName"));
        }
        String handle = Usernames.normalize(username);
        if (!Usernames.isValid(handle)) {
            errors.add(fieldError("username"));
        }
        String about = bio == null || bio.isBlank() ? null : bio.strip();
        if (about != null && characters(about) > BIO_MAX) {
            errors.add(fieldError("bio"));
        }
        Optional<ProfileVisibility> visibility = Optional.empty();
        if (profileVisibility != null) {
            visibility = ProfileVisibility.parse(profileVisibility);
            if (visibility.isEmpty()) {
                errors.add(fieldError("profileVisibility"));
            }
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        Optional<ProfileVisibility> requested = visibility;
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        try {
            CommunityProfile saved = tx.execute(s -> {
                repository.ownerOf(handle).filter(owner -> !owner.equals(account.id())).ifPresent(owner -> {
                    throw new ApiException(ErrorCode.COMMUNITY_USERNAME_TAKEN);
                });
                ProfileVisibility keep = repository.find(account.id())
                        .map(CommunityProfile::visibility).orElse(ProfileVisibility.PRIVATE);
                CommunityProfile next = new CommunityProfile(account.id(), name, handle, about, requested.orElse(keep));
                repository.upsert(next, now);
                return next;
            });
            return withCounts(saved);
        } catch (DuplicateKeyException concurrentSameUsername) {
            // Hai người lưu cùng tên một lúc: kiểm trước đều thấy trống, ràng buộc UNIQUE chặn người sau.
            throw new ApiException(ErrorCode.COMMUNITY_USERNAME_TAKEN);
        }
    }

    /** Tên còn trống không; tên của chính người gọi ⇒ còn trống. Sai định dạng ⇒ {@code 422}. */
    public Availability availability(AccountRef account, String username) {
        String handle = Usernames.normalize(username);
        if (!Usernames.isValid(handle)) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED,
                    Map.of(ApiError.DETAIL_FIELD_ERRORS, List.of(fieldError("username"))));
        }
        boolean free = tx.execute(s -> repository.ownerOf(handle)
                .map(owner -> owner.equals(account.id())).orElse(true));
        return new Availability(handle, free);
    }

    // Số theo dõi đếm khi đọc (TASK-047); lượt thích = 0 tới TASK-059.
    private MyProfile withCounts(CommunityProfile profile) {
        return new MyProfile(profile, follows.followerCount(profile.accountId()),
                follows.followingCount(profile.accountId()), 0);
    }

    /** Độ dài theo ký tự (code point), như {@code varchar(n)} của Postgres; emoji tính một. */
    private static int characters(String s) {
        return s.codePointCount(0, s.length());
    }

    private static FieldErrorItem fieldError(String field) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }

    /** Hồ sơ của chính người gọi kèm số đếm. */
    public record MyProfile(CommunityProfile profile, int followerCount, int followingCount, int likeCount) {
    }

    public record Availability(String username, boolean isAvailable) {
    }
}
