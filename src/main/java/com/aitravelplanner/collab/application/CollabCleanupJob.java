package com.aitravelplanner.collab.application;

import com.aitravelplanner.collab.persistence.CollabRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

/** Dọn mỗi giờ lời mời quá hạn 30 ngày và lần nhập mã quá 10 phút ({@code collab-api.md} §3.7). */
@Component
public class CollabCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(CollabCleanupJob.class);

    private final CollabRepository repository;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CollabCleanupJob(CollabRepository repository, TransactionTemplate tx, Clock clock) {
        this.repository = repository;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.collab.cleanup-cron:0 27 * * * *}")
    public void run() {
        Instant now = clock.instant();
        Integer invitations = tx.execute(s -> repository.deleteInvitationsExpiredBefore(
                now.minus(TripCollabService.INVITATION_KEPT)));
        tx.executeWithoutResult(s -> repository.deleteAttemptsBefore(now.minus(JoinRequestService.ATTEMPT_WINDOW)));
        if (invitations != null && invitations > 0) {
            log.info("collab cleanup invitations={}", invitations);
        }
    }
}
