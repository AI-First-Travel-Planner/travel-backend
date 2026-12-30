package com.aitravelplanner.common.idempotency;

import com.aitravelplanner.common.id.UuidV7;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/**
 * Luật idempotency R-BE-02. Mỗi bước chạy transaction riêng, ngắn: chèn bản ghi {@code in_progress} trước khi
 * handler chạy (UNIQUE chặn hai request cùng key chạy song song), rồi chốt {@code completed} hoặc xoá khi 5xx.
 */
@Service
public class IdempotencyService {

    public enum Kind { PROCEED, REPLAY, IN_PROGRESS, MISMATCH }

    /** @param ownerToken chỉ khi {@code PROCEED}: request này giữ bản ghi (BUG-003) */
    public record Decision(Kind kind, UUID recordId, Integer status, String body, UUID ownerToken) {
        static Decision proceed(UUID id, UUID token) {
            return new Decision(Kind.PROCEED, id, null, null, token);
        }
    }

    private final IdempotencyRepository repository;
    private final TransactionTemplate tx;
    private final Duration ttl;
    private final Duration lease;
    private final Clock clock;

    @Autowired
    public IdempotencyService(IdempotencyRepository repository, TransactionTemplate tx,
                              @Value("${app.idempotency.ttl:PT24H}") Duration ttl,
                              @Value("${app.idempotency.lease:PT60S}") Duration lease) {
        this(repository, tx, ttl, lease, Clock.systemUTC());
    }

    IdempotencyService(IdempotencyRepository repository, TransactionTemplate tx, Duration ttl, Duration lease,
                       Clock clock) {
        this.repository = repository;
        this.tx = tx;
        this.ttl = ttl;
        this.lease = lease;
        this.clock = clock;
    }

    public Decision begin(String scope, String method, String path, String key, String requestHash) {
        for (int attempt = 0; attempt < 3; attempt++) {
            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            Optional<IdempotencyRecord> existing = tx.execute(
                    s -> repository.findByScopeAndMethodAndPathAndIdemKey(scope, method, path, key));
            if (existing != null && existing.isPresent()) {
                IdempotencyRecord record = existing.get();
                if (!record.isExpired(now)) {
                    if (record.isInProgress() && record.isLeaseExpired(now)
                            && record.getRequestHash().equals(requestHash)) {
                        // Lần chạy trước chết trước commit (không có tài nguyên) ⇒ giành quyền chạy lại (BUG-003).
                        UUID token = UuidV7.next();
                        Integer taken = tx.execute(s -> repository.takeOver(record.getId(), token, now.plus(lease), now));
                        if (taken != null && taken == 1) {
                            return Decision.proceed(record.getId(), token);
                        }
                        continue; // request cũ vừa chốt hoặc request khác vừa giành ⇒ đọc lại
                    }
                    return decide(record, requestHash);
                }
                tx.executeWithoutResult(s -> repository.deleteById(record.getId()));
            }
            try {
                UUID token = UuidV7.next();
                IdempotencyRecord created = tx.execute(s -> repository.saveAndFlush(IdempotencyRecord.inProgress(
                        scope, method, path, key, requestHash, now, now.plus(ttl), token, now.plus(lease))));
                return Decision.proceed(created.getId(), token);
            } catch (DataIntegrityViolationException raced) {
                // Request khác cùng key vừa chèn trước — đọc lại ở vòng sau.
            }
        }
        return new Decision(Kind.IN_PROGRESS, null, null, null, null);
    }

    /**
     * Chốt sau khi response đã ghi — chỉ khi bản ghi còn {@code in_progress} VÀ request này còn giữ ({@code ownerToken}).
     * Đã chốt trong giao dịch, hoặc đã bị request khác giành ⇒ giữ nguyên (review PR #22).
     */
    public void complete(UUID recordId, UUID ownerToken, int status, String body) {
        tx.executeWithoutResult(s -> repository.completeIfOwned(recordId, ownerToken, status, body));
    }

    /**
     * Lần đầu lỗi 5xx hoặc lỗi không lường trước ⇒ xoá để client thử lại cùng key — chỉ khi còn {@code in_progress} và
     * request này còn giữ ({@code ownerToken}); request cũ đã mất quyền không được xoá bản ghi của request mới.
     * Bản ghi đã chốt cùng giao dịch với tài nguyên thì giữ, để lần gửi lại phát lại kết quả, không tạo trùng (BUG-003).
     */
    public void abandon(UUID recordId, UUID ownerToken) {
        tx.executeWithoutResult(s -> repository.deleteIfOwned(recordId, ownerToken));
    }

    /**
     * Trong giao dịch đang mở: khoá bản ghi request này giữ. {@code false} ⇒ request khác đã giành quyền, không được ghi.
     */
    boolean lockOwned(UUID recordId, UUID token) {
        return repository.lockOwned(recordId, token).isPresent();
    }

    /** Trong giao dịch đang mở, sau khi đã {@link #lockOwned}: chốt cùng giao dịch với tài nguyên. */
    void completeInTransaction(UUID recordId, UUID ownerToken, int status, String body) {
        repository.completeIfOwned(recordId, ownerToken, status, body);
    }

    /** Phạm vi khoá của một danh tính đã đăng nhập ({@code _conventions.md} §5). */
    public static String subjectScope(String subject) {
        return "sub:" + subject;
    }

    /**
     * Xoá mọi khoá của danh tính, trong giao dịch của người gọi (xoá tài khoản — TASK-017 FR-T017-3): body lưu lại là
     * response có dữ liệu cá nhân (email, chuyến đi).
     */
    public int deleteForSubject(String subject) {
        Integer n = tx.execute(s -> repository.deleteByScope(subjectScope(subject)));
        return n == null ? 0 : n;
    }

    /**
     * Xoá mọi khoá của danh tính trên một tài nguyên, trong giao dịch của người gọi (xoá chuyến đi, TASK-171): body lưu
     * lại có tên, vị trí nơi người dùng tự thêm. Bỏ qua dòng request khác đang giữ: request đó chờ khoá tài nguyên mà
     * người gọi đang giữ, chờ lại nó thì hai bên khoá nhau.
     */
    public int deleteForResource(String subject, UUID resourceId) {
        Integer n = tx.execute(s -> repository.deleteUnlockedByScopeAndPathPart(subjectScope(subject),
                resourceId.toString()));
        return n == null ? 0 : n;
    }

    public int deleteExpired() {
        Integer n = tx.execute(s -> repository.deleteExpired(clock.instant()));
        return n == null ? 0 : n;
    }

    private static Decision decide(IdempotencyRecord record, String requestHash) {
        if (record.isInProgress()) {
            return new Decision(Kind.IN_PROGRESS, record.getId(), null, null, null);
        }
        if (!record.getRequestHash().equals(requestHash)) {
            return new Decision(Kind.MISMATCH, record.getId(), null, null, null);
        }
        return new Decision(Kind.REPLAY, record.getId(), record.getResponseStatus(), record.getResponseBody(), null);
    }
}
