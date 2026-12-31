package com.aitravelplanner.expense.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.aitravelplanner.expense.application.ExpenseService;
import com.aitravelplanner.expense.application.ExpenseViews;
import com.aitravelplanner.expense.domain.ExpenseSummary;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** {@code expense-api.md} v0.1: chi tiêu của chuyến (TASK-219). */
@RestController
public class ExpenseController {

    private final ExpenseService expenses;
    private final IdempotentExecution idempotent;

    public ExpenseController(ExpenseService expenses, IdempotentExecution idempotent) {
        this.expenses = expenses;
        this.idempotent = idempotent;
    }

    @GetMapping(ApiPaths.EXPENSE_SUMMARY)
    public ApiResponse<ExpenseSummary> summary(@CurrentAccount AccountRef account, @PathVariable String tripId) {
        return ApiResponse.ok(expenses.summary(account, tripId));
    }

    @GetMapping(ApiPaths.EXPENSE_EXPENSES)
    public ApiResponse<List<ExpenseViews.Item>> list(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                     @RequestParam(required = false) String date,
                                                     @RequestParam(required = false) String category,
                                                     @RequestParam(required = false) String activityId,
                                                     @RequestParam(required = false) String limit,
                                                     @RequestParam(required = false) String offset) {
        ExpenseViews.Page page = expenses.list(account, tripId, date, category, activityId, limit, offset);
        return ApiResponse.page(page.items(), new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    @PostMapping(ApiPaths.EXPENSE_EXPENSES)
    @Idempotent
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ExpenseViews.Saved> create(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                  @RequestBody JsonNode body) {
        return idempotent.run(HttpStatus.CREATED, () -> ApiResponse.ok(expenses.create(account, tripId, body)));
    }

    @PatchMapping(value = ApiPaths.EXPENSE_EXPENSE, consumes = "application/merge-patch+json")
    public ApiResponse<ExpenseViews.Saved> update(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                  @PathVariable String expenseId, @RequestBody JsonNode body) {
        return ApiResponse.ok(expenses.update(account, tripId, expenseId, body));
    }

    @DeleteMapping(ApiPaths.EXPENSE_EXPENSE)
    public ApiResponse<ExpenseViews.Deleted> delete(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                    @PathVariable String expenseId) {
        return ApiResponse.ok(expenses.delete(account, tripId, expenseId));
    }
}
