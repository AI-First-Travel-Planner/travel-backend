package com.aitravelplanner.common.idempotency;

import com.aitravelplanner.common.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/** Một dòng {@code idempotency_key} (V3). Body lưu nguyên văn JSON đã gửi cho client lần đầu. */
@Entity
@Table(name = "idempotency_key")
public class IdempotencyRecord implements Persistable<UUID> {

    static final String IN_PROGRESS = "in_progress";
    static final String COMPLETED = "completed";

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(nullable = false, length = 160)
    private String scope;

    @Column(nullable = false, length = 8)
    private String method;

    @Column(nullable = false, length = 255)
    private String path;

    @Column(name = "idem_key", nullable = false, length = 64)
    private String idemKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(nullable = false, length = 16)
    private String state;

    @Column(name = "response_status")
    private Integer responseStatus;

    @Column(name = "response_body", columnDefinition = "text")
    private String responseBody;

    @Column(name = "created_at", nullable = false, columnDefinition = "timestamptz")
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, columnDefinition = "timestamptz")
    private Instant expiresAt;

    @Transient
    private boolean isNew;

    protected IdempotencyRecord() {
    }

    static IdempotencyRecord inProgress(String scope, String method, String path, String idemKey,
                                        String requestHash, Instant now, Instant expiresAt) {
        IdempotencyRecord r = new IdempotencyRecord();
        r.id = UuidV7.next();
        r.scope = scope;
        r.method = method;
        r.path = path;
        r.idemKey = idemKey;
        r.requestHash = requestHash;
        r.state = IN_PROGRESS;
        r.createdAt = now;
        r.expiresAt = expiresAt;
        r.isNew = true;
        return r;
    }

    void complete(int status, String body) {
        this.state = COMPLETED;
        this.responseStatus = status;
        this.responseBody = body;
    }

    boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    boolean isInProgress() {
        return IN_PROGRESS.equals(state);
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    String getRequestHash() {
        return requestHash;
    }

    Integer getResponseStatus() {
        return responseStatus;
    }

    String getResponseBody() {
        return responseBody;
    }
}
