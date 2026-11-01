package com.aitravelplanner.common.idempotency;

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

    public record Decision(Kind kind, UUID recordId, Integer status, String body) {
        static Decision proceed(UUID id) {
            return new Decision(Kind.PROCEED, id, null, null);
        }
    }

    private final IdempotencyRepository repository;
    private final TransactionTemplate tx;
    private final Duration ttl;
    private final Clock clock;

    @Autowired
    public IdempotencyService(IdempotencyRepository repository, TransactionTemplate tx,
                              @Value("${app.idempotency.ttl:PT24H}") Duration ttl) {
        this(repository, tx, ttl, Clock.systemUTC());
    }

    IdempotencyService(IdempotencyRepository repository, TransactionTemplate tx, Duration ttl, Clock clock) {
        this.repository = repository;
        this.tx = tx;
        this.ttl = ttl;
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
                    return decide(record, requestHash);
                }
                tx.executeWithoutResult(s -> repository.deleteById(record.getId()));
            }
            try {
                IdempotencyRecord created = tx.execute(s -> repository.saveAndFlush(
                        IdempotencyRecord.inProgress(scope, method, path, key, requestHash, now, now.plus(ttl))));
                return Decision.proceed(created.getId());
            } catch (DataIntegrityViolationException raced) {
                // Request khác cùng key vừa chèn trước — đọc lại ở vòng sau.
            }
        }
        return new Decision(Kind.IN_PROGRESS, null, null, null);
    }

    public void complete(UUID recordId, int status, String body) {
        tx.executeWithoutResult(s -> repository.findById(recordId).ifPresent(r -> r.complete(status, body)));
    }

    /** Lần đầu lỗi 5xx hoặc lỗi không lường trước ⇒ xoá để client thử lại cùng key. */
    public void abandon(UUID recordId) {
        tx.executeWithoutResult(s -> repository.deleteById(recordId));
    }

    public int deleteExpired() {
        Integer n = tx.execute(s -> repository.deleteExpired(clock.instant()));
        return n == null ? 0 : n;
    }

    private static Decision decide(IdempotencyRecord record, String requestHash) {
        if (record.isInProgress()) {
            return new Decision(Kind.IN_PROGRESS, record.getId(), null, null);
        }
        if (!record.getRequestHash().equals(requestHash)) {
            return new Decision(Kind.MISMATCH, record.getId(), null, null);
        }
        return new Decision(Kind.REPLAY, record.getId(), record.getResponseStatus(), record.getResponseBody());
    }
}
