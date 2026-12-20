package com.aitravelplanner.media.domain;

import com.aitravelplanner.integrations.media.StoredImage;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * Luật của {@code media-api.md} v0.1.1 §1.3, §2.2 và ADR-E11 mục 2–3, dạng hàm thuần (rule 03 luật 2).
 */
public final class MediaRules {

    public static final long MAX_BYTES = 10_485_760L;
    public static final Set<String> CONTENT_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "image/heic",
            "image/heif");
    public static final String STORED_CONTENT_TYPE = "image/jpeg";
    public static final String STORED_FORMAT = "jpg";
    public static final Duration SIGNATURE_TTL = Duration.ofMinutes(15);
    public static final Duration MODERATION_TIMEOUT = Duration.ofSeconds(60);
    public static final int UPLOADS_PER_HOUR = 60;
    public static final Duration RATE_WINDOW = Duration.ofHours(1);
    public static final Duration UNATTACHED_TTL = Duration.ofHours(24);
    public static final Duration STORE_DELETION_GIVE_UP = Duration.ofDays(7);
    /** Kho nhận chữ ký tới 1 giờ kể từ {@code timestamp} (= lúc tạo ảnh), cộng 5 phút lệch giờ (ADR-E11 mục 2). */
    public static final Duration STORE_SIGNATURE_ACCEPTED = Duration.ofMinutes(65);
    private static final Duration[] STORE_DELETION_BACKOFF = {Duration.ofMinutes(1), Duration.ofMinutes(5),
            Duration.ofMinutes(30), Duration.ofHours(6)};

    private MediaRules() {
    }

    /** Kết quả kiểm tài nguyên ở kho lúc báo xong (§2.2 quy tắc 1). */
    public sealed interface Inspection {
        /** Kho chưa có tệp ⇒ {@code 409 MEDIA_UPLOAD_MISSING}, không lưu idempotency. */
        record Missing() implements Inspection {
        }

        /** Tải sau {@code upload.expiresAt} ⇒ xoá ở kho, {@code 409}. */
        record Expired() implements Inspection {
        }

        record Rejected(RejectionReason reason) implements Inspection {
        }

        record Failed(FailureReason reason) implements Inspection {
        }

        record Accepted(int width, int height, long bytes) implements Inspection {
        }
    }

    public static Inspection inspect(Optional<StoredImage> stored, Instant uploadExpiresAt) {
        if (stored.isEmpty()) {
            return new Inspection.Missing();
        }
        StoredImage img = stored.get();
        if (img.createdAt().isAfter(uploadExpiresAt)) {
            return new Inspection.Expired();
        }
        if (!STORED_FORMAT.equalsIgnoreCase(img.format())) {
            return new Inspection.Rejected(RejectionReason.UNSUPPORTED_TYPE);
        }
        if (img.bytes() > MAX_BYTES) {
            return new Inspection.Rejected(RejectionReason.TOO_LARGE);
        }
        if (img.width() == null || img.height() == null) {
            return new Inspection.Rejected(RejectionReason.UNREADABLE_IMAGE);
        }
        if (img.hasGps()) {
            return new Inspection.Failed(FailureReason.GPS_STRIP_FAILED);
        }
        return new Inspection.Accepted(img.width(), img.height(), img.bytes());
    }

    /** Mốc xoá lại lần cuối ở kho cho ảnh tạo lúc {@code createdAt}: sau mốc này chữ ký cũ không còn tải được. */
    public static Instant finalSweepAt(Instant createdAt) {
        return createdAt.plus(STORE_SIGNATURE_ACCEPTED);
    }

    /** Lần thử xoá ở kho kế tiếp sau {@code attempts} lần lỗi (1, 5, 30 phút, rồi 6 giờ). */
    public static Duration storeDeletionBackoff(int attempts) {
        int i = Math.min(Math.max(attempts, 1), STORE_DELETION_BACKOFF.length) - 1;
        return STORE_DELETION_BACKOFF[i];
    }
}
