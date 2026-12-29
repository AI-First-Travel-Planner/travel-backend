package com.aitravelplanner.community.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.account.domain.DisplayNames;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.ProfileVisibility;
import com.aitravelplanner.community.domain.Usernames;
import com.aitravelplanner.community.persistence.CommunityFollowRepository;
import com.aitravelplanner.community.persistence.PostLikeRepository;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import com.aitravelplanner.media.application.MediaService;
import com.aitravelplanner.media.domain.MediaRef;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Hồ sơ cộng đồng của người gọi (FR-BE-47, TASK-046). Log chỉ id — không log tên, giới thiệu. */
@Service
public class CommunityProfileService {

    static final int DISPLAY_NAME_MAX = DisplayNames.MAX;
    static final int BIO_MAX = 280;

    private final CommunityProfileRepository repository;
    private final CommunityFollowRepository follows;
    private final PostLikeRepository likes;
    private final AccountService accounts;
    private final MediaService media;
    private final TransactionTemplate tx;

    public CommunityProfileService(CommunityProfileRepository repository, CommunityFollowRepository follows,
                                   PostLikeRepository likes, AccountService accounts, MediaService media,
                                   TransactionTemplate tx) {
        this.repository = repository;
        this.follows = follows;
        this.likes = likes;
        this.accounts = accounts;
        this.media = media;
        this.tx = tx;
    }

    /** Hồ sơ của mình kèm số đếm; chưa có dòng ⇒ hồ sơ trống, {@code private}. */
    public MyProfile get(AccountRef account) {
        return tx.execute(s -> withCounts(named(repository.find(account.id())
                .orElseGet(() -> CommunityProfile.empty(account.id())))));
    }

    /**
     * Thay cả hồ sơ ({@code community-api.md} §2.1). {@code profileVisibility = null} ⇒ giữ giá trị cũ.
     *
     * @throws ApiException {@code COMMON_VALIDATION_FAILED} kèm lỗi trường · {@code COMMUNITY_USERNAME_TAKEN}
     */
    public MyProfile replace(AccountRef account, String displayName, String username, String bio,
                             String profileVisibility) {
        List<FieldErrorItem> errors = new ArrayList<>();
        String name = DisplayNames.normalize(displayName);
        if (name == null) {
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
                CommunityProfile old = repository.find(account.id())
                        .orElseGet(() -> CommunityProfile.empty(account.id()));
                CommunityProfile next = new CommunityProfile(account.id(), name, handle, about,
                        requested.orElse(old.visibility()), old.avatarMediaId());
                repository.upsert(next, now);
                // Tên ghi vào tài khoản, cùng giao dịch với hồ sơ (TASK-067 FR-T067-7)
                accounts.renameAccount(account.id(), name);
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

    /** Hồ sơ người khác theo id (§2.1). Không có hoặc người này chặn người gọi ⇒ {@code 404}. */
    public ProfileView view(AccountRef caller, UUID target) {
        return tx.execute(s -> {
            if (!caller.id().equals(target) && !accounts.exists(target)) {
                throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
            }
            return viewOf(caller, target);
        });
    }

    /** Hồ sơ người khác theo tên (đổi chữ thường). Tài khoản chưa có dòng hồ sơ không có tên ⇒ {@code 404}. */
    public ProfileView viewByUsername(AccountRef caller, String username) {
        String handle = Usernames.normalize(username);
        if (!Usernames.isValid(handle)) {
            throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
        }
        return tx.execute(s -> viewOf(caller, repository.ownerOf(handle)
                .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND))));
    }

    private ProfileView viewOf(AccountRef caller, UUID target) {
        CommunityProfile profile = named(repository.find(target).orElseGet(() -> CommunityProfile.empty(target)));
        if (caller.id().equals(target)) {
            MyProfile mine = withCounts(profile);
            return new ProfileView(profile, mine.followerCount(), mine.followingCount(), mine.likeCount(), true,
                    false, false, false, false, true, mine.avatar());
        }
        CommunityProfileRepository.Relation r = repository.relation(caller.id(), target);
        if (r.isBlockedBy()) {
            throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
        }
        if (r.isBlocking()) {
            return new ProfileView(profile, null, null, null, false, false, false, true, false, false,
                    null);
        }
        if (profile.visibility() != ProfileVisibility.PUBLIC) {
            return new ProfileView(profile, null, null, null, false, r.isFollowing(), r.isFollowedBy(), false,
                    r.isAuthorHidden(), false, avatar(profile));
        }
        MyProfile counted = withCounts(profile);
        return new ProfileView(profile, counted.followerCount(), counted.followingCount(), counted.likeCount(), false,
                r.isFollowing(), r.isFollowedBy(), false, r.isAuthorHidden(), true, counted.avatar());
    }

    /** Ảnh đại diện hiện tại của một tài khoản; chưa có ⇒ {@code null}. */
    public MediaRef avatarOf(UUID accountId) {
        return tx.execute(s -> repository.find(accountId).map(this::avatar).orElse(null));
    }

    /** Ghép tên của tài khoản (TASK-067): bảng hồ sơ không còn giữ tên. */
    private CommunityProfile named(CommunityProfile profile) {
        return profile.withDisplayName(accounts.displayName(profile.accountId()));
    }

    // Số đếm tính khi đọc: theo dõi (TASK-047), tổng lượt thích trên chuyến public (TASK-059).
    private MyProfile withCounts(CommunityProfile profile) {
        return new MyProfile(profile, follows.followerCount(profile.accountId()),
                follows.followingCount(profile.accountId()), likes.publicTotal(profile.accountId()), avatar(profile));
    }

    /** Ảnh đại diện hiện tại; URL ký sinh mỗi lần trả (TASK-176). */
    private MediaRef avatar(CommunityProfile profile) {
        UUID id = profile.avatarMediaId();
        return id == null ? null : media.refs(List.of(id)).get(id);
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
    public record MyProfile(CommunityProfile profile, int followerCount, int followingCount, int likeCount,
                            MediaRef avatar) {
    }

    /**
     * Hồ sơ như người gọi được thấy (§3.1). {@code showBio = false} ⇒ {@code bio} trả {@code null} (hồ sơ
     * {@code private} của người khác, hoặc người gọi đã chặn); số đếm {@code null} cùng điều kiện. {@code avatar} vẫn trả
     * ở hồ sơ {@code private}, chỉ {@code null} khi chưa có ảnh hoặc người gọi đã chặn.
     */
    public record ProfileView(CommunityProfile profile, Integer followerCount, Integer followingCount,
                              Integer likeCount, boolean isMe, boolean isFollowing, boolean isFollowedBy,
                              boolean isBlocked, boolean isAuthorHidden, boolean showBio, MediaRef avatar) {
    }

    public record Availability(String username, boolean isAvailable) {
    }
}
