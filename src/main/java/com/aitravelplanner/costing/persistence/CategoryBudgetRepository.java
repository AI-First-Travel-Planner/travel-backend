package com.aitravelplanner.costing.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CategoryBudgetRepository extends JpaRepository<CategoryBudgetEntity, UUID> {

    /**
     * Find budget for a specific category in a trip
     */
    Optional<CategoryBudgetEntity> findByTripIdAndCategory(UUID tripId, String category);

    /**
     * Find all budgets for a trip
     */
    List<CategoryBudgetEntity> findByTripId(UUID tripId);
}