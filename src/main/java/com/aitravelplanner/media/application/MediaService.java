package com.aitravelplanner.media.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.media.MediaModeration;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MediaStoreUnavailableException;
import com.aitravelplanner.integrations.media.SignedUpload;
import com.aitravelplanner.integrations.media.StoredImage;
import com.aitravelplanner.media.domain.Media;
import com.aitravelplanner.media.domain.MediaKind;
import com.aitravelplanner.media.domain.MediaRef;
import com.aitravelplanner.media.domain.MediaRules;
import com.aitravelplanner.media.domain.MediaRules.Inspection;
import com.aitravelplanner.media.domain.MediaStatus;
import com.aitravelplanner.media.domain.ModerationStatus;
import com.aitravelplanner.media.domain.RejectionReason;
import com.aitravelplanner.media.persistence.MediaRepository;
import com.aitravelplanner.media.persistence.MediaStoreDeletionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * {@code media-api.md} v0.1.1 §2.1–2.4 (TASK-070). Gọi kho chỉ qua {@link MediaStorage}, luôn ngoài giao dịch. Log chỉ
 * mã ảnh, không chữ ký, không URL ký.
 */
@Service
public class MediaService {

    private static final Logger log = LoggerFactory.getLogger(MediaService.class);

    /** Ảnh kèm chữ ký tải lên (chỉ §2.1). */
    public record Created(Media media, SignedUpload upload) {
    }

    /** Kết quả đọc kho ở §2.2, mang sang bước ghi trong giao dịch idempotency. */
    public record Inspected(Media media, Inspection inspection) {
    }

    private final MediaRepository media;
    private final MediaStoreDeletionRepository deletions;
    private final MediaStorage storage;
    private final MediaModeration moderation;
    private final List<MediaHolders> holders;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final String folder;

    public MediaService(MediaRepository media, MediaStoreDeletionRepository deletions, MediaStorage storage,
                        MediaModeration moderation, List<MediaHolders> holders, TransactionTemplate tx, Clock clock,
                        @Value("${app.media.folder:afp-dev}") String folder) {
        this.media = media;
        this.deletions = deletions;
        this.storage = storage;
        this.moderation = moderation;
        this.holders = List.copyOf(holders);
        this.tx = tx;
        this.clock = clock;
        this.folder = folder.replaceAll("^/+|/+$", "");
    }

    /** §2.1. Đầu vào đã qua kiểm field ở controller. Gọi trong giao dịch idempotency. */
    public Created requestUpload(AccountRef account, MediaKind kind, String contentType, long sizeBytes) {
        if (!MediaRules.CONTENT_TYPES.contains(contentType)) {
            throw new ApiException(ErrorCode.MEDIA_TYPE_UNSUPPORTED);
        }
        if (sizeBytes > MediaRules.MAX_BYTES) {
            throw new ApiException(ErrorCode.MEDIA_TOO_LARGE);
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant windowStart = now.minus(MediaRules.RATE_WINDOW);
        media.lockAccountUploads(account.id());
        if (media.countCreatedSince(account.id(), windowStart) >= MediaRules.UPLOADS_PER_HOUR) {
            Instant oldest = media.oldestCreatedSince(account.id(), windowStart).orElse(now);
            long retryAfter = Math.max(1, Duration.between(now, oldest.plus(MediaRules.RATE_WINDOW)).toSeconds() + 1);
            throw new ApiException(ErrorCode.COMMON_RATE_LIMITED, Map.of(), retryAfter);
        }
        UUID id = UuidV7.next();
        String publicId = folder + "/" + account.id() + "/" + id;
        Media m = new Media(id, account.id(), kind, MediaStatus.AWAITING_UPLOAD,
                kind.moderated() ? ModerationStatus.PENDING : ModerationStatus.NOT_REQUIRED, null, null, contentType,
                sizeBytes, null, null, publicId, now.plus(MediaRules.SIGNATURE_TTL), now, null, null);
        media.insert(m);
        SignedUpload upload = storage.signUpload(publicId, now, kind.moderated() && moderation.requestedAtUpload());
        return new Created(m, upload);
    }

    /**
     * §2.2 bước 1, ngoài giao dịch: đọc kho. Ảnh không còn {@code awaiting_upload} ⇒ trả nguyên, không đọc kho.
     *
     * @throws ApiException {@code MEDIA_NOT_FOUND}; {@code MEDIA_UPLOAD_MISSING} (không lưu idempotency);
     *                      {@code COMMON_SERVICE_UNAVAILABLE}
     */
    public Inspected inspectUpload(AccountRef account, String rawMediaId) {
        Media m = owned(account, rawMediaId);
        if (m.status() != MediaStatus.AWAITING_UPLOAD) {
            return new Inspected(m, null);
        }
        Optional<StoredImage> stored;
        try {
            stored = storage.find(m.storePublicId());
        } catch (MediaStoreUnavailableException e) {
            log.warn("media store read failed mediaId={}: {}", m.id(), e.getMessage());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
        Inspection inspection = MediaRules.inspect(stored, m.uploadExpiresAt());
        if (inspection instanceof Inspection.Missing || inspection instanceof Inspection.Expired) {
            if (inspection instanceof Inspection.Expired) {
                tx.executeWithoutResult(s -> deletions.enqueue(m.storePublicId(), clock.instant(),
                        MediaRules.finalSweepAt(m.createdAt())));
                log.info("media uploaded after expiry, deleting mediaId={}", m.id());
            }
            // media-api.md §2.2 quy tắc 6: không lưu 409 này làm kết quả idempotency
            IdempotencyInterceptor.doNotStoreResult();
            throw new ApiException(ErrorCode.MEDIA_UPLOAD_MISSING);
        }
        return new Inspected(m, inspection);
    }

    /** §2.2 bước 2, trong giao dịch idempotency: đổi trạng thái có điều kiện, xếp xoá ở kho khi bị loại. */
    public Media applyInspection(Inspected inspected) {
        Media m = inspected.media();
        if (inspected.inspection() == null) {
            return m;
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        switch (inspected.inspection()) {
            case Inspection.Accepted a -> media.markInspected(m.id(),
                    m.kind().moderated() ? MediaStatus.PROCESSING : MediaStatus.READY, a.width(), a.height(),
                    a.bytes(), now);
            case Inspection.Rejected r -> {
                if (media.markRejected(m.id(), MediaStatus.AWAITING_UPLOAD, r.reason(), null, now) == 1) {
                    deletions.enqueue(m.storePublicId(), now, MediaRules.finalSweepAt(m.createdAt()));
                }
            }
            case Inspection.Failed f -> {
                if (media.markFailed(m.id(), MediaStatus.AWAITING_UPLOAD, f.reason(), now) == 1) {
                    deletions.enqueue(m.storePublicId(), now, MediaRules.finalSweepAt(m.createdAt()));
                }
            }
            default -> throw new IllegalStateException("unexpected inspection");
        }
        return media.findOwned(m.id(), m.accountId()).orElseThrow(() -> new ApiException(ErrorCode.MEDIA_NOT_FOUND));
    }

    /** §2.3. */
    public Media get(AccountRef account, String rawMediaId) {
        return owned(account, rawMediaId);
    }

    /** §2.4: chỉ ảnh không còn đối tượng giữ; xoá ở kho chạy nền sau commit. */
    public UUID delete(AccountRef account, String rawMediaId) {
        UUID id = owned(account, rawMediaId).id();
        tx.executeWithoutResult(s -> {
            // Khoá trước khi hỏi ai đang giữ: ảnh vừa được gắn song song thì thấy ngay
            media.lockOwned(id, account.id()).orElseThrow(() -> new ApiException(ErrorCode.MEDIA_NOT_FOUND));
            if (held(List.of(id)).contains(id)) {
                throw new ApiException(ErrorCode.MEDIA_IN_USE);
            }
            media.deleteReturningStoreRef(id).ifPresent(ref -> deletions.enqueue(ref.storePublicId(),
                    clock.instant(), MediaRules.finalSweepAt(ref.createdAt())));
        });
        return id;
    }

    /**
     * Đối tượng khác bắt đầu giữ ảnh ({@code media-api.md} §1.2, §4). Gọi trong giao dịch ghi {@code mediaId} vào đối
     * tượng; dòng ảnh bị khoá tới hết giao dịch nên bộ dọn không xoá xen vào.
     *
     * @throws ApiException {@code MEDIA_NOT_FOUND} · {@code MEDIA_KIND_MISMATCH} · {@code MEDIA_REJECTED} ·
     *                      {@code MEDIA_NOT_READY}, kiểm theo thứ tự này
     */
    public void attach(UUID accountId, UUID mediaId, MediaKind kind) {
        Media m = media.lockOwned(mediaId, accountId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEDIA_NOT_FOUND));
        if (m.kind() != kind) {
            throw new ApiException(ErrorCode.MEDIA_KIND_MISMATCH);
        }
        if (m.rejectionReason() == RejectionReason.MODERATION_FAILED) {
            throw new ApiException(ErrorCode.MEDIA_REJECTED);
        }
        if (m.status() != MediaStatus.READY) {
            throw new ApiException(ErrorCode.MEDIA_NOT_READY);
        }
        media.setReleasedAt(mediaId, null);
    }

    /** Đối tượng thôi giữ ảnh, cùng giao dịch: bộ dọn đợi thêm {@link MediaRules#UNATTACHED_TTL} (§1.3). */
    public void release(UUID mediaId, Instant now) {
        media.setReleasedAt(mediaId, now);
    }

    /** {@code MediaRef} của các ảnh {@code ready} trong {@code ids}, một truy vấn; ký URL không gọi kho. */
    public Map<UUID, MediaRef> refs(Collection<UUID> ids) {
        return media.findReady(ids).stream().collect(Collectors.toMap(Media::id,
                m -> new MediaRef(m.id(), url(m, false), url(m, true), m.width(), m.height())));
    }

    /** URL ký để xem; chỉ ảnh {@code ready}. */
    public String url(Media m, boolean thumbnail) {
        return m.status() == MediaStatus.READY ? storage.deliveryUrl(m.storePublicId(), thumbnail) : null;
    }

    Set<UUID> held(List<UUID> ids) {
        Set<UUID> result = new java.util.HashSet<>();
        holders.forEach(h -> result.addAll(h.held(ids)));
        return result;
    }

    private Media owned(AccountRef account, String rawMediaId) {
        UUID id;
        try {
            id = UUID.fromString(rawMediaId);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.MEDIA_NOT_FOUND);
        }
        return media.findOwned(id, account.id()).orElseThrow(() -> new ApiException(ErrorCode.MEDIA_NOT_FOUND));
    }
}
