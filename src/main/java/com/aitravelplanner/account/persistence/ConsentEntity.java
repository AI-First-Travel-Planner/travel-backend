package com.aitravelplanner.account.persistence;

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

/** Bảng {@code consent} (V2): phiên bản điều khoản và thời điểm đồng ý 18+ (AC-F39.2). */
@Entity
@Table(name = "consent")
public class ConsentEntity implements Persistable<UUID> {

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "account_id", nullable = false, columnDefinition = "uuid")
    private UUID accountId;

    @Column(name = "terms_version", nullable = false, length = 32)
    private String termsVersion;

    @Column(name = "accepted_at", nullable = false, columnDefinition = "timestamptz")
    private Instant acceptedAt;

    @Transient
    private boolean isNew;

    protected ConsentEntity() {
    }

    public static ConsentEntity create(UUID accountId, String termsVersion, Instant acceptedAt) {
        ConsentEntity c = new ConsentEntity();
        c.id = UuidV7.next();
        c.accountId = accountId;
        c.termsVersion = termsVersion;
        c.acceptedAt = acceptedAt;
        c.isNew = true;
        return c;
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

    public UUID getAccountId() {
        return accountId;
    }

    public String getTermsVersion() {
        return termsVersion;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }
}
