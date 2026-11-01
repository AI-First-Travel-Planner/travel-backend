package com.aitravelplanner.account.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ConsentRepository extends JpaRepository<ConsentEntity, UUID> {

    /** Bản ghi đồng ý mới nhất — {@code Account.consent} của contract §3.1. */
    Optional<ConsentEntity> findFirstByAccountIdOrderByAcceptedAtDesc(UUID accountId);
}
