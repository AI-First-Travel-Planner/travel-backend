package com.aitravelplanner.media.application;

import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MediaStoreUnavailableException;
import com.aitravelplanner.media.domain.MediaRules;
import com.aitravelplanner.media.persistence.MediaStoreDeletionRepository;
import com.aitravelplanner.media.persistence.MediaStoreDeletionRepository.Due;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Xoá byte ảnh ở kho từ hàng chờ (ADR-E11 mục 6, TASK-070 FR-T070-7): mỗi phút tối đa 50 dòng; lỗi ⇒ thử lại sau 1, 5,
 * 30 phút rồi 6 giờ; quá 7 ngày ⇒ bỏ, log cảnh báo. Xoá xong trước mốc chữ ký hết hiệu lực ở kho (lúc tạo + 65 phút)
 * ⇒ xoá lại một lần ở mốc đó, vì app còn tải lại được bằng chữ ký cũ. Gọi kho ngoài giao dịch.
 */
@Component
@EnableScheduling
public class MediaStoreDeleter {

    static final int BATCH = 50;
    static final Duration LEASE = Duration.ofMinutes(5);
    private static final Logger log = LoggerFactory.getLogger(MediaStoreDeleter.class);

    private final MediaStoreDeletionRepository deletions;
    private final MediaStorage storage;
    private final TransactionTemplate tx;
    private final Clock clock;

    public MediaStoreDeleter(MediaStoreDeletionRepository deletions, MediaStorage storage, TransactionTemplate tx,
                             Clock clock) {
        this.deletions = deletions;
        this.storage = storage;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.media.store-deletion-delay-ms:60000}")
    public void scheduled() {
        try {
            run(clock.instant());
        } catch (RuntimeException e) {
            log.warn("media store deletion failed error={}", e.getClass().getSimpleName());
        }
    }

    /** @return số tài nguyên đã xoá xong */
    public int run(Instant now) {
        List<Due> due = Objects.requireNonNull(tx.execute(s -> deletions.claim(now, now.plus(LEASE), BATCH)));
        int done = 0;
        for (Due d : due) {
            try {
                storage.delete(d.storePublicId());
                if (now.isBefore(d.finalSweepAt())) {
                    // Chữ ký cũ còn tải được tới mốc này: xoá lại một lần nữa ở mốc cuối
                    deletions.sweepAgainAt(d.id(), d.finalSweepAt());
                } else {
                    deletions.delete(d.id());
                }
                done++;
            } catch (MediaStoreUnavailableException e) {
                int attempts = d.attempts() + 1;
                if (Duration.between(d.createdAt(), now).compareTo(MediaRules.STORE_DELETION_GIVE_UP) > 0) {
                    deletions.delete(d.id());
                    log.warn("media store deletion given up id={} attempts={}", d.id(), attempts);
                } else {
                    deletions.retryAt(d.id(), attempts, now.plus(MediaRules.storeDeletionBackoff(attempts)));
                    log.warn("media store deletion retry id={} attempts={}: {}", d.id(), attempts, e.getMessage());
                }
            }
        }
        return done;
    }
}
