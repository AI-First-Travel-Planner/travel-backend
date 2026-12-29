package com.aitravelplanner.media.application;

import com.aitravelplanner.media.domain.MediaRules;
import com.aitravelplanner.media.persistence.MediaRepository;
import com.aitravelplanner.media.persistence.MediaRepository.CleanupCandidate;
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
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Mỗi giờ: ảnh không được giữ, tạo quá 24 giờ và nếu từng được giữ thì thôi giữ quá 24 giờ (mọi trạng thái) ⇒ xoá bản
 * ghi, xếp xoá ở kho ({@code media-api.md} §1.3, §3.4; TASK-070 FR-T070-7, TASK-176 FR-T176-5).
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
        Instant cutoff = now.minus(MediaRules.UNATTACHED_TTL);
        int removed = 0;
        CleanupCandidate last = null;
        while (true) {
            CleanupCandidate after = last;
            // Mỗi lô một giao dịch; duyệt tiếp từ dòng cuối để ảnh đang được giữ không chặn ảnh phía sau
            Page page = Objects.requireNonNull(tx.execute(s -> removeBatch(cutoff, after, now)));
            removed += page.removed();
            if (page.last() == null) {
                return removed;
            }
            last = page.last();
        }
    }

    /** {@code last = null} ⇒ đã hết. */
    private record Page(int removed, CleanupCandidate last) {
    }

    private Page removeBatch(Instant cutoff, CleanupCandidate after, Instant now) {
        List<CleanupCandidate> old = media.lockExpired(cutoff, after, BATCH);
        if (old.isEmpty()) {
            return new Page(0, null);
        }
        // Hỏi sau khi đã khoá dòng ảnh: ảnh vừa được gắn thì đã thấy ở đây
        Set<UUID> held = service.held(old.stream().map(CleanupCandidate::id).toList());
        int n = 0;
        for (CleanupCandidate c : old) {
            if (held.contains(c.id())) {
                continue;
            }
            var ref = media.deleteReturningStoreRef(c.id());
            if (ref.isPresent()) {
                deletions.enqueue(ref.get().storePublicId(), now, MediaRules.finalSweepAt(ref.get().createdAt()));
                n++;
            }
        }
        return new Page(n, old.size() < BATCH ? null : old.get(old.size() - 1));
    }
}
