package com.aitravelplanner.costing.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface GroupExpenseRepository extends JpaRepository<GroupExpenseEntity, UUID> {

    /**
     * Find group expenses for a trip with pagination, ordered by creation date descending
     */
    Page<GroupExpenseEntity> findByTripIdOrderByCreatedAtDesc(UUID tripId, Pageable pageable);

    /**
     * Find group expenses paid by an account
     */
    List<GroupExpenseEntity> findByPaidByAccountId(UUID paidByAccountId);
}