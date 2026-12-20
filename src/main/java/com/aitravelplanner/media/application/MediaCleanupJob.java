package com.aitravelplanner.media.application;

import com.aitravelplanner.media.domain.MediaRules;
import com.aitravelplanner.media.persistence.MediaRepository;
import com.aitravelplanner.media.persistence.MediaStoreDeletionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Mỗi giờ: ảnh không được giữ và tạo quá 24 giờ (mọi trạng thái) ⇒ xoá bản ghi, xếp xoá ở kho ({@code media-api.md}
 * §1.3, §3.4; TASK-070 FR-T070-7).
 */
@Component
@EnableScheduling
public class MediaCleanupJob {

    static final int BATCH = 500;
    private static final Logger log = LoggerFactory.getLogger(MediaCleanupJob.class);

    private final MediaRepository media;
    private final MediaStoreDeletionRepository deletions;
    private final MediaService service;
    private final TransactionTemplate tx;
    private final Clock clock;

    public MediaCleanupJob(MediaRepository media, MediaStoreDeletionRepository deletions, MediaService service,
                           TransactionTemplate tx, Clock clock) {
        this.media = media;
        this.deletions = deletions;
        this.service = service;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.media.cleanup-delay-ms:3600000}")
    public void scheduled() {
        try {
            int n = run(clock.instant());
            if (n > 0) {
                log.info("media cleanup removed={}", n);
            }
        } catch (RuntimeException e) {
            log.warn("media cleanup failed error={}", e.getClass().getSimpleName());
        }
    }

    /** @return số ảnh đã xoá */
    public int run(Instant now) {
        List<UUID> old = media.createdBefore(now.minus(MediaRules.UNATTACHED_TTL), BATCH);
        if (old.isEmpty()) {
            return 0;
        }
        Set<UUID> held = service.held(old);
        Integer removed = tx.execute(s -> {
            int n = 0;
            for (UUID id : old) {
                if (held.contains(id)) {
                    continue;
                }
                var ref = media.deleteReturningStoreRef(id);
                if (ref.isPresent()) {
                    deletions.enqueue(ref.get().storePublicId(), now, MediaRules.finalSweepAt(ref.get().createdAt()));
                    n++;
                }
            }
            return n;
        });
        return removed == null ? 0 : removed;
    }
}
