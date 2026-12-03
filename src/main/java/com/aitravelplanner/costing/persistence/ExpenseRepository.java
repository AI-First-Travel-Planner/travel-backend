package com.aitravelplanner.costing.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface ExpenseRepository extends JpaRepository<ExpenseEntity, UUID> {

    /**
     * Find expenses for a trip with pagination, ordered by creation date descending
     */
    Page<ExpenseEntity> findByTripIdOrderByCreatedAtDesc(UUID tripId, Pageable pageable);

    /**
     * Find expenses by category for a trip with pagination, ordered by creation date descending
     */
    Page<ExpenseEntity> findByTripIdAndCategoryOrderByCreatedAtDesc(UUID tripId, String category, Pageable pageable);

    /**
     * Find all expenses paid by an account
     */
    List<ExpenseEntity> findByPaidByAccountId(UUID paidByAccountId);

    /**
     * Sum expenses by category for a trip
     */
    @Query("SELECT e.category, SUM(e.amount) FROM ExpenseEntity e WHERE e.tripId = :tripId GROUP BY e.category")
    List<Object[]> sumByCategory(@Param("tripId") UUID tripId);
}