package com.aitravelplanner.trip.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.util.UUID;

/** {@code trip_member} chỉ để lọc chuyến ngay trong truy vấn (R-03). Ghi qua {@link TripMemberStore}. */
@Entity
@Immutable
@Table(name = "trip_member")
class TripMemberEntity {

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "trip_id", nullable = false, columnDefinition = "uuid")
    private UUID tripId;

    @Column(name = "account_id", columnDefinition = "uuid")
    private UUID accountId;

    protected TripMemberEntity() {
    }
}
