package com.aitravelplanner.account.application;

import com.aitravelplanner.account.persistence.AccountSessionStore;
import com.aitravelplanner.account.persistence.IdentityDeletionRepository;
import com.aitravelplanner.account.persistence.IdentityDeletionRepository.Due;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.IdentityUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Chạy tiếp bước xoá danh tính ở IdP khi app không gọi lại (TASK-184, {@code account-api.md} §2.9 bước 3): mỗi phút lấy
 * từng dòng đến hạn trong {@code identity_deletion}, gọi IdP ngoài giao dịch, rồi chốt. Lỗi ⇒ thử lại sau 1, 5, 30 phút
 * rồi mỗi 6 giờ; không bỏ dòng, vì bỏ là mất uid và danh tính kẹt lại ở IdP. Log không có uid, email.
 */
@Component
@EnableScheduling
public class IdentityDeleter {

    static final int BATCH = 20;
    static final Duration LEASE = Duration.ofMinutes(5);
    /** Để request của người dùng tự xoá trước. */
    static final Duration FIRST_ATTEMPT_DELAY = Duration.ofMinutes(2);
    static final Duration OVERDUE_AFTER = Duration.ofHours(24);
    private static final Duration[] BACKOFF = {Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
            Duration.ofHours(6)};
    private static final Logger log = LoggerFactory.getLogger(IdentityDeleter.class);

    private final IdentityDeletionRepository queue;
    private final AccountSessionStore store;
    private final IdentityProvider identityProvider;
    private final TransactionTemplate tx;
    private final Clock clock;

    public IdentityDeleter(IdentityDeletionRepository queue, AccountSessionStore store,
                           IdentityProvider identityProvider, TransactionTemplate tx, Clock clock) {
        this.queue = queue;
        this.store = store;
        this.identityProvider = identityProvider;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.account.identity-deletion-delay-ms:60000}")
    public void scheduled() {
        try {
            run(clock.instant());
        } catch (RuntimeException e) {
            log.warn("identity deletion run failed error={}", e.getClass().getSimpleName());
        }
    }

    /** @return số danh tính đã xoá xong */
    public int run(Instant now) {
        for (int done = 0; done < BATCH; done++) {
            Optional<Due> due = Objects.requireNonNull(tx.execute(s -> queue.claimNext(now, now.plus(LEASE))));
            // Lỗi thì dừng lượt: IdP đang hỏng thì dòng sau cũng hỏng, mà luồng định kỳ dùng chung với việc khác
            if (due.isEmpty() || !deleteAtIdp(due.get(), now)) {
                return done;
            }
        }
        return BATCH;
    }

    private boolean deleteAtIdp(Due d, Instant now) {
        try {
            identityProvider.deleteUser(d.firebaseUid());
            finish(d.deletionLogId(), now.truncatedTo(ChronoUnit.MILLIS));
            return true;
        } catch (IdentityUnavailableException e) {
            int attempts = d.attempts() + 1;
            tx.executeWithoutResult(s -> queue.retryAt(d.deletionLogId(), attempts, now.plus(backoff(attempts))));
            boolean overdue = Duration.between(d.createdAt(), now).compareTo(OVERDUE_AFTER) > 0;
            // Chỉ thông điệp: ngoại lệ gốc của IdP có thể chứa uid
            log.warn("identity deletion retry deletionLogId={} attempts={}{}: {}", d.deletionLogId(), attempts,
                    overdue ? " overdue=true" : "", e.getMessage());
            return false;
        } catch (RuntimeException e) {
            // IdP có thể đã xoá mà chưa ghi được: hết hạn giữ dòng thì làm lại, IdP báo không còn ⇒ coi là xong
            log.warn("identity deletion not recorded deletionLogId={} error={}", d.deletionLogId(),
                    e.getClass().getSimpleName());
            return false;
        }
    }

    /** IdP đã xoá xong: ghi mốc và xoá uid trong một giao dịch. Dùng chung cho request và bộ xoá, gọi lại an toàn. */
    void finish(UUID deletionLogId, Instant at) {
        tx.executeWithoutResult(s -> {
            store.markIdpDeleted(deletionLogId, at);
            queue.delete(deletionLogId);
        });
    }

    private static Duration backoff(int attempts) {
        return BACKOFF[Math.min(attempts, BACKOFF.length) - 1];
    }
}
