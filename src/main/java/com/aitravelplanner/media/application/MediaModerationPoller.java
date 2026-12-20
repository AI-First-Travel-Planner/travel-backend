package com.aitravelplanner.media.application;

import com.aitravelplanner.integrations.media.MediaModeration;
import com.aitravelplanner.integrations.media.MediaModeration.Verdict;
import com.aitravelplanner.integrations.media.MediaStoreUnavailableException;
import com.aitravelplanner.media.domain.FailureReason;
import com.aitravelplanner.media.domain.Media;
import com.aitravelplanner.media.domain.MediaRules;
import com.aitravelplanner.media.domain.MediaStatus;
import com.aitravelplanner.media.domain.ModerationStatus;
import com.aitravelplanner.media.domain.RejectionReason;
import com.aitravelplanner.media.persistence.MediaRepository;
import com.aitravelplanner.media.persistence.MediaStoreDeletionRepository;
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

/**
 * Hỏi kết quả kiểm nội dung cho ảnh {@code processing} (ADR-E11 mục 9 đường 1, TASK-070 FR-T070-4). Quá 60 giây ⇒
 * {@code failed}, {@code moderation_timeout}; không bao giờ coi là đạt. Hỏi kho ngoài giao dịch.
 */
@Component
@EnableScheduling
public class MediaModerationPoller {

    static final int BATCH = 100;
    private static final Logger log = LoggerFactory.getLogger(MediaModerationPoller.class);

    private final MediaRepository media;
    private final MediaStoreDeletionRepository deletions;
    private final MediaModeration moderation;
    private final TransactionTemplate tx;
    private final Clock clock;

    public MediaModerationPoller(MediaRepository media, MediaStoreDeletionRepository deletions,
                                 MediaModeration moderation, TransactionTemplate tx, Clock clock) {
        this.media = media;
        this.deletions = deletions;
        this.moderation = moderation;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.media.moderation-poll-delay-ms:1000}")
    public void scheduled() {
        try {
            poll(clock.instant());
        } catch (RuntimeException e) {
            log.warn("media moderation poll failed error={}", e.getClass().getSimpleName());
        }
    }

    /** Một vòng hỏi. @return số ảnh đã có kết quả cuối. */
    public int poll(Instant now) {
        List<Media> due = media.processingDue(now.minus(moderation.minInterval()), BATCH);
        int decided = 0;
        for (Media m : due) {
            Duration elapsed = Duration.between(m.processingAt(), now);
            if (elapsed.compareTo(MediaRules.MODERATION_TIMEOUT) > 0) {
                tx.executeWithoutResult(s -> {
                    if (media.markFailed(m.id(), MediaStatus.PROCESSING, FailureReason.MODERATION_TIMEOUT, now) == 1) {
                        deletions.enqueue(m.storePublicId(), clock.instant(), MediaRules.finalSweepAt(m.createdAt()));
                    }
                });
                log.info("media moderation timed out mediaId={}", m.id());
                decided++;
                continue;
            }
            Verdict verdict;
            try {
                verdict = moderation.check(m.storePublicId(), m.width(), m.height(), elapsed);
            } catch (MediaStoreUnavailableException e) {
                log.warn("media moderation check failed mediaId={}: {}", m.id(), e.getMessage());
                continue;
            }
            switch (verdict) {
                case PASSED -> {
                    media.markModerationPassed(m.id(), now);
                    decided++;
                }
                case REJECTED -> {
                    tx.executeWithoutResult(s -> {
                        if (media.markRejected(m.id(), MediaStatus.PROCESSING, RejectionReason.MODERATION_FAILED,
                                ModerationStatus.FAILED, now) == 1) {
                            deletions.enqueue(m.storePublicId(), clock.instant(),
                                    MediaRules.finalSweepAt(m.createdAt()));
                        }
                    });
                    decided++;
                }
                case PENDING -> media.markModerationChecked(m.id(), now);
            }
        }
        return decided;
    }
}
