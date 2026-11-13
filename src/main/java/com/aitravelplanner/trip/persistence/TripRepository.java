package com.aitravelplanner.trip.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TripRepository extends JpaRepository<TripEntity, UUID> {

    /** Lọc theo tài khoản ngay trong truy vấn (R-03) — không đọc rồi so sau. */
    Optional<TripEntity> findByIdAndAccountId(UUID id, UUID accountId);
}
