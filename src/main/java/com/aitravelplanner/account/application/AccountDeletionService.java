package com.aitravelplanner.account.application;

import com.aitravelplanner.account.persistence.AccountEntity;
import com.aitravelplanner.account.persistence.AccountRepository;
import com.aitravelplanner.account.persistence.AccountSessionStore;
import com.aitravelplanner.account.persistence.IdentityDeletionRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.idempotency.IdempotencyService;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import com.aitravelplanner.common.security.Sha256;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.IdentityUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.UUID;

/**
 * Xoá tài khoản trong ứng dụng ({@code account-api.md} §2.9, FR-BE-08, TASK-017). Bước dữ liệu là một giao dịch: khoá
 * tài khoản → xoá khoá idempotency của danh tính → ghi nhật ký xoá (chỉ băm) → xoá tài khoản, dữ liệu đi theo FK
 * cascade (chuyến đi, job, phương án, lịch trình, hồ sơ, đồng ý, token đã thu hồi). Sau commit mới xoá danh tính IdP;
 * lỗi ⇒ {@code 503}, gọi lại chạy tiếp bước IdP nhờ {@code deletion_log.idp_deleted_at}; app không gọi lại thì
 * {@link IdentityDeleter} làm tiếp từ hàng chờ ghi cùng giao dịch (TASK-184). Không có đường khôi phục.
 */
@Service
public class AccountDeletionService {

    private static final Logger log = LoggerFactory.getLogger(AccountDeletionService.class);

    /** Nhật ký xoá giữ tối đa 30 ngày (BRULE-ATP-42). */
    static final Duration LOG_RETENTION = Duration.ofDays(30);
    private static final int LOCK_ATTEMPTS = 3;

    private final AccountRepository accounts;
    private final AccountSessionStore store;
    private final IdempotencyService idempotency;
    private final IdentityProvider identityProvider;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SignInAttempts attempts;
    private final List<AccountDeletionParticipant> participants;
    private final IdentityDeletionRepository identityDeletions;
    private final IdentityDeleter identityDeleter;

    public AccountDeletionService(AccountRepository accounts, AccountSessionStore store, IdempotencyService idempotency,
                                  IdentityProvider identityProvider, TransactionTemplate tx, Clock clock,
                                  SignInAttempts attempts, List<AccountDeletionParticipant> participants,
                                  IdentityDeletionRepository identityDeletions, IdentityDeleter identityDeleter) {
        this.identityDeletions = identityDeletions;
        this.identityDeleter = identityDeleter;
        this.attempts = attempts;
        this.participants = List.copyOf(participants);
        this.accounts = accounts;
        this.store = store;
        this.idempotency = idempotency;
        this.identityProvider = identityProvider;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * @return thời điểm xoá dữ liệu (lần gọi đầu)
     * @throws ApiException {@code ACCOUNT_NOT_REGISTERED} khi danh tính chưa từng có tài khoản;
     *                      {@code COMMON_SERVICE_UNAVAILABLE} khi IdP không xoá được danh tính
     */
    public Instant delete(AuthenticatedIdentity identity) {
        String subject = identity.subject();
        String accountHash = Sha256.hex(subject);
        Optional<AccountSessionStore.Deletion> deletion = retryingLocks(() -> tx.execute(s -> {
            Optional<AccountEntity> account = accounts.lockByFirebaseUid(subject);
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            Instant firstAttempt = now.plus(IdentityDeleter.FIRST_ATTEMPT_DELAY);
            if (account.isEmpty()) {
                // Đã xoá ở lần gọi trước (hoặc request song song vừa xoá) ⇒ chạy tiếp bước IdP nếu chưa xong.
                Optional<AccountSessionStore.Deletion> previous = store.lockDeletion(accountHash);
                previous.filter(p -> p.idpDeletedAt() == null)
                        .ifPresent(p -> identityDeletions.enqueueIfAbsent(p.id(), subject, now, firstAttempt));
                return previous;
            }
            int keys = idempotency.deleteForSubject(subject);
            UUID logId = store.insertDeletion(UuidV7.next(), accountHash, "app", now, now.plus(LOG_RETENTION));
            identityDeletions.enqueue(logId, subject, now, firstAttempt);
            if (account.get().getPhoneNumber() != null) {
                // Bộ đếm sai mật khẩu của số xoá cùng tài khoản (account-api v1.0 §2.9, TASK-044 FR-T044-11)
                attempts.reset(account.get().getPhoneNumber());
            }
            // Module khác chép việc cần làm sau (vd xoá ảnh ở kho — TASK-070) trước khi FK cascade xoá dữ liệu của họ
            participants.forEach(p -> p.beforeAccountRowDeleted(account.get().getId()));
            accounts.deleteNow(account.get().getId());
            log.info("account data deleted deletionLogId={} idempotencyKeys={}", logId, keys);
            return Optional.of(new AccountSessionStore.Deletion(logId, now, null));
        }));
        AccountSessionStore.Deletion d = deletion == null ? null : deletion.orElse(null);
        if (d == null) {
            throw new ApiException(ErrorCode.ACCOUNT_NOT_REGISTERED);
        }
        if (d.idpDeletedAt() == null) {
            try {
                identityProvider.deleteUser(subject);
            } catch (IdentityUnavailableException e) {
                log.warn("identity deletion failed deletionLogId={}: {}", d.id(), e.getMessage());
                throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
            }
            Instant at = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            identityDeleter.finish(d.id(), at);
            log.info("identity deleted deletionLogId={}", d.id());
        }
        return d.deletedAt();
    }

    /**
     * Hai người giữ quyền thừa kế chuyến của nhau cùng xoá tài khoản thì chờ nhau, Postgres huỷ một bên (TASK-212). Bên bị huỷ
     * chạy lại từ đầu, lúc đó bên kia đã xong.
     */
    private static <T> T retryingLocks(Supplier<T> work) {
        for (int attempt = 1; ; attempt++) {
            try {
                return work.get();
            } catch (PessimisticLockingFailureException e) {
                if (attempt == LOCK_ATTEMPTS) {
                    throw e;
                }
                log.warn("account deletion retried after lock failure attempt={}", attempt);
            }
        }
    }
}
