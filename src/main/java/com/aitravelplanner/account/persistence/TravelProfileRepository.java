package com.aitravelplanner.account.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Khoá chính là {@code account_id} ⇒ mọi truy vấn đều theo tài khoản của người gọi (R-03). */
public interface TravelProfileRepository extends JpaRepository<TravelProfileEntity, UUID> {
}
