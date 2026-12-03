package com.aitravelplanner.costing.application;

import com.aitravelplanner.costing.persistence.ExpenseEntity;
import com.aitravelplanner.costing.persistence.ExpenseRepository;
import com.aitravelplanner.costing.persistence.CategoryBudgetEntity;
import com.aitravelplanner.costing.persistence.CategoryBudgetRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class CostingService {
    private final ExpenseRepository expenseRepository;
    private final CategoryBudgetRepository budgetRepository;

    public CostingService(ExpenseRepository expenseRepository, CategoryBudgetRepository budgetRepository) {
        this.expenseRepository = expenseRepository;
        this.budgetRepository = budgetRepository;
    }

    @Transactional
    public ExpenseEntity createExpense(UUID tripId, UUID accountId, String category, Long amount, UUID paidByAccountId, LocalDate tripDate, String description) {
        if (tripId == null || accountId == null || amount == null || amount <= 0)
            throw new ApiException(ErrorCode.INVALID_AMOUNT);
        
        LocalDateTime now = LocalDateTime.now();
        ExpenseEntity expense = new ExpenseEntity();
        expense.setId(UUID.randomUUID());
        expense.setTripId(tripId);
        expense.setAccountId(accountId);
        expense.setCategory(category);
        expense.setAmount(amount);
        expense.setPaidByAccountId(paidByAccountId);
        expense.setTripDate(tripDate);
        expense.setDescription(description);
        expense.setCreatedAt(now);
        expense.setUpdatedAt(now);
        return expenseRepository.save(expense);
    }

    @Transactional
    public ExpenseEntity updateExpense(UUID id, String category, Long amount, String description) {
        if (amount != null && amount <= 0)
            throw new ApiException(ErrorCode.INVALID_AMOUNT);
        
        ExpenseEntity expense = expenseRepository.findById(id)
            .orElseThrow(() -> new ApiException(ErrorCode.COMMON_VALIDATION_FAILED));
        if (category != null) expense.setCategory(category);
        if (amount != null) expense.setAmount(amount);
        if (description != null) expense.setDescription(description);
        expense.setUpdatedAt(LocalDateTime.now());
        return expenseRepository.save(expense);
    }

    @Transactional(readOnly = true)
    public Page<ExpenseEntity> getTripExpenses(UUID tripId, Pageable pageable) {
        return expenseRepository.findByTripIdOrderByCreatedAtDesc(tripId, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ExpenseEntity> getCategoryExpenses(UUID tripId, String category, Pageable pageable) {
        return expenseRepository.findByTripIdAndCategoryOrderByCreatedAtDesc(tripId, category, pageable);
    }

    @Transactional(readOnly = true)
    public long calculateTotalExpense(UUID tripId) {
        Page<ExpenseEntity> allExpenses = getTripExpenses(tripId, org.springframework.data.domain.Pageable.unpaged());
        return allExpenses.stream().mapToLong(ExpenseEntity::getAmount).sum();
    }

    @Transactional(readOnly = true)
    public Map<String, Long> getExpenseByCategory(UUID tripId) {
        Map<String, Long> categoryTotals = new HashMap<>();
        List<Object[]> results = expenseRepository.sumByCategory(tripId);
        for (Object[] result : results) {
            if (result.length >= 2) {
                String category = (String) result[0];
                Long total = ((Number) result[1]).longValue();
                categoryTotals.put(category, total);
            }
        }
        return categoryTotals;
    }

    @Transactional
    public CategoryBudgetEntity createCategoryBudget(UUID tripId, String category, long amount) {
        if (amount <= 0) throw new ApiException(ErrorCode.INVALID_AMOUNT);
        
        LocalDateTime now = LocalDateTime.now();
        CategoryBudgetEntity budget = new CategoryBudgetEntity();
        budget.setId(UUID.randomUUID());
        budget.setTripId(tripId);
        budget.setCategory(category);
        budget.setBudgetAmount(amount);
        budget.setCreatedAt(now);
        budget.setUpdatedAt(now);
        return budgetRepository.save(budget);
    }

    @Transactional(readOnly = true)
    public Map<String, String> getBudgetStatus(UUID tripId) {
        Map<String, Long> expenses = getExpenseByCategory(tripId);
        List<CategoryBudgetEntity> budgets = budgetRepository.findByTripId(tripId);
        
        Map<String, String> status = new HashMap<>();
        for (CategoryBudgetEntity budget : budgets) {
            long spent = expenses.getOrDefault(budget.getCategory(), 0L);
            status.put(budget.getCategory(), spent > budget.getBudgetAmount() ? "EXCEEDED" : "OK");
        }
        return status;
    }
}