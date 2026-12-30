package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.community.application.CommunityProfileService.MyProfile;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import com.aitravelplanner.media.application.MediaService;
import com.aitravelplanner.media.domain.MediaKind;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Đặt, đổi, bỏ ảnh đại diện ({@code community-api.md} v0.2 §2.1, TASK-176). Khoá theo thứ tự hồ sơ → ảnh, trùng thứ tự
 * cascade khi xoá tài khoản; hai lần đổi song song của một người chạy lần lượt.
 */
@Service
public class CommunityAvatarService {

    private final CommunityProfileRepository repository;
    private final CommunityProfileService profiles;
    private final MediaService media;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CommunityAvatarService(CommunityProfileRepository repository, CommunityProfileService profiles,
                                  MediaService media, TransactionTemplate tx, Clock clock) {
        this.repository = repository;
        this.profiles = profiles;
        this.media = media;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * @param rawMediaId {@code null} hoặc không phải UUID ⇒ {@code COMMON_VALIDATION_FAILED}
     * @throws ApiException {@code MEDIA_NOT_FOUND} · {@code MEDIA_KIND_MISMATCH} · {@code MEDIA_REJECTED} ·
     *                      {@code MEDIA_NOT_READY}; ảnh đang dùng giữ nguyên
     */
    public MyProfile set(AccountRef account, String rawMediaId) {
        UUID mediaId = parse(rawMediaId);
        return tx.execute(s -> {
            Instant now = now();
            repository.ensureRow(account.id(), now);
            Optional<UUID> current = repository.lockAvatar(account.id());
            if (!current.equals(Optional.of(mediaId))) {
                media.attach(account.id(), mediaId, MediaKind.AVATAR);
                repository.setAvatar(account.id(), mediaId, now);
                current.ifPresent(old -> media.release(old, now));
            }
            return profiles.get(account);
        });
    }

    /** Về hình mặc định; đang không có ảnh hoặc chưa có hồ sơ ⇒ không ghi gì. */
    public MyProfile remove(AccountRef account) {
        return tx.execute(s -> {
            repository.lockAvatar(account.id()).ifPresent(old -> {
                Instant now = now();
                repository.setAvatar(account.id(), null, now);
                media.release(old, now);
            });
            return profiles.get(account);
        });
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    private static UUID parse(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                    List.of(new FieldErrorItem("mediaId", ErrorCode.COMMON_VALIDATION_FAILED.name(),
                            ErrorCode.COMMON_VALIDATION_FAILED.messageVi()))));
        }
    }
}
