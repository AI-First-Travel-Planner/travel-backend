package com.aitravelplanner.media.application;

import com.aitravelplanner.account.application.AccountDeletionParticipant;
import com.aitravelplanner.media.domain.MediaRules;
import com.aitravelplanner.media.persistence.MediaRepository;
import com.aitravelplanner.media.persistence.MediaStoreDeletionRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

/**
 * Xoá tài khoản (TASK-070 FR-T070-9, {@code media-api.md} §3.4): chép {@code store_public_id} mọi ảnh vào hàng chờ xoá ở
 * kho; bản ghi {@code media} đi theo FK cascade ngay sau đó. Byte ảnh xoá trong vòng 7 ngày.
 */
@Component
public class MediaAccountDeletion implements AccountDeletionParticipant {

    private final MediaRepository media;
    private final MediaStoreDeletionRepository deletions;
    private final Clock clock;

    public MediaAccountDeletion(MediaRepository media, MediaStoreDeletionRepository deletions, Clock clock) {
        this.media = media;
        this.deletions = deletions;
        this.clock = clock;
    }

    @Override
    public void beforeAccountRowDeleted(UUID accountId) {
        var now = clock.instant();
        media.storeRefsOf(accountId).forEach(ref -> deletions.enqueue(ref.storePublicId(), now,
                MediaRules.finalSweepAt(ref.createdAt())));
    }
}
