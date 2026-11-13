package com.aitravelplanner.account.persistence;

import com.aitravelplanner.account.domain.TravelProfile;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.common.domain.TravelStyle;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

/** Bảng {@code travel_profile} (V4): một dòng mỗi tài khoản, khoá chính = {@code account_id}. */
@Entity
@Table(name = "travel_profile")
public class TravelProfileEntity implements Persistable<UUID> {

    @Id
    @Column(name = "account_id", columnDefinition = "uuid")
    private UUID accountId;

    @Column
    private Integer age;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "varchar(32)[]")
    private String[] interests;

    @Column(name = "travel_style", length = 16)
    private String travelStyle;

    @Column(name = "usual_budget_vnd")
    private Long usualBudgetVnd;

    @Column(name = "preferred_transport", length = 32)
    private String preferredTransport;

    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamptz")
    private Instant updatedAt;

    @Transient
    private boolean isNew;

    protected TravelProfileEntity() {
    }

    public static TravelProfileEntity create(UUID accountId) {
        TravelProfileEntity e = new TravelProfileEntity();
        e.accountId = accountId;
        e.isNew = true;
        return e;
    }

    /** Thay toàn bộ ({@code account-api.md} §2.8): trường {@code null} trong {@code p} thành trống. */
    public void replaceWith(TravelProfile p, Instant now) {
        this.age = p.age();
        this.interests = p.interests() == null ? null : p.interests().stream().map(Interest::value).toArray(String[]::new);
        this.travelStyle = p.travelStyle() == null ? null : p.travelStyle().value();
        this.usualBudgetVnd = p.usualBudgetVnd();
        this.preferredTransport = p.preferredTransport() == null ? null : p.preferredTransport().value();
        this.updatedAt = now;
    }

    public TravelProfile toDomain() {
        return new TravelProfile(
                age,
                interests == null ? null : Arrays.stream(interests).map(v -> Interest.parse(v).orElseThrow()).toList(),
                travelStyle == null ? null : TravelStyle.parse(travelStyle).orElseThrow(),
                usualBudgetVnd,
                preferredTransport == null ? null : TransportMode.parse(preferredTransport).orElseThrow(),
                updatedAt);
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public UUID getId() {
        return accountId;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @Override
    public String toString() {
        return "TravelProfileEntity[accountId=" + accountId + "]";
    }
}
