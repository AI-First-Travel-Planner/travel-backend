package com.aitravelplanner.costing.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ExpenseSplitRepository extends JpaRepository<ExpenseSplitEntity, UUID> {

    /**
     * Find all splits for a group expense
     */
    List<ExpenseSplitEntity> findByGroupExpenseId(UUID groupExpenseId);

    /**
     * Find split for a specific person in a group expense
     */
    Optional<ExpenseSplitEntity> findByGroupExpenseIdAndAccountId(UUID groupExpenseId, UUID accountId);

    /**
     * Find unsettled splits for an account
     */
    List<ExpenseSplitEntity> findByAccountIdAndIsSettledFalse(UUID accountId);
}