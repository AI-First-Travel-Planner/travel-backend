package com.aitravelplanner.expense.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.time.ClockConfig;
import com.aitravelplanner.expense.domain.Expense;
import com.aitravelplanner.expense.domain.ExpenseCategory;
import com.aitravelplanner.expense.domain.ExpenseSummary;
import com.aitravelplanner.expense.persistence.ExpenseStore;
import com.aitravelplanner.itinerary.application.TripPlaceQueries;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Chi tiêu của chuyến ({@code expense-api.md} v0.1, TASK-219). Mọi lần ghi khoá dòng chuyến trước
 * ({@link TripService#lockForEdit}), nên hai người ghi cùng lúc không cùng nhận hay cùng mất cảnh báo ngưỡng. Không log
 * mô tả, số tiền.
 */
@Service
public class ExpenseService {

    private static final Logger log = LoggerFactory.getLogger(ExpenseService.class);

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 100;

    private final ExpenseStore store;
    private final TripService trips;
    private final TripPlaceQueries itinerary;
    private final AccountService accounts;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ExpenseService(ExpenseStore store, TripService trips, TripPlaceQueries itinerary, AccountService accounts,
                          TransactionTemplate tx, Clock clock) {
        this.store = store;
        this.trips = trips;
        this.itinerary = itinerary;
        this.accounts = accounts;
        this.tx = tx;
        this.clock = clock;
    }

    public ExpenseSummary summary(AccountRef account, String tripId) {
        return tx.execute(s -> summary(trips.get(account, tripId)));
    }

    /** Tham số nhận dạng chuỗi để mọi giá trị sai ra {@code 422 EXPENSE_QUERY_INVALID} (§2.2). */
    public ExpenseViews.Page list(AccountRef account, String tripId, String date, String category, String activityId,
                                  String limit, String offset) {
        return tx.execute(s -> {
            UUID trip = trips.get(account, tripId).id();
            List<FieldErrorItem> errors = new ArrayList<>();
            LocalDate day = ExpenseInput.date(date);
            if (date != null && day == null) {
                errors.add(error("date", "Ngày chưa đúng dạng YYYY-MM-DD."));
            }
            ExpenseCategory group = ExpenseCategory.parse(category).orElse(null);
            if (category != null && group == null) {
                errors.add(error("category", "Nhóm chi chưa hợp lệ."));
            }
            UUID activity = ExpenseInput.uuid(activityId);
            if (activityId != null && activity == null) {
                errors.add(error("activityId", "Hoạt động chưa hợp lệ."));
            }
            Integer size = integer(limit, DEFAULT_LIMIT);
            if (size == null || size < 1 || size > MAX_LIMIT) {
                errors.add(error("limit", "limit phải là số nguyên từ 1 đến " + MAX_LIMIT + "."));
            }
            Integer from = integer(offset, 0);
            if (from == null || from < 0) {
                errors.add(error("offset", "offset phải là số nguyên không âm."));
            }
            if (!errors.isEmpty()) {
                throw new ApiException(ErrorCode.EXPENSE_QUERY_INVALID,
                        Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
            }
            if (activity != null && !itinerary.activityIds(trip).contains(activity)) {
                return new ExpenseViews.Page(List.of(), size, from, 0);
            }
            ExpenseStore.Filter filter = new ExpenseStore.Filter(day, group, activity);
            return new ExpenseViews.Page(views(trip, store.page(trip, filter, size, from)), size, from,
                    store.count(trip, filter));
        });
    }

    public ExpenseViews.Saved create(AccountRef account, String tripId, JsonNode body) {
        return tx.execute(s -> {
            Trip trip = trips.lockForEdit(account, tripId);
            ExpenseInput input = ExpenseInput.parse(body, null, today());
            requireActivity(trip.id(), input);
            ExpenseSummary before = summary(trip);
            Expense saved = new Expense(UuidV7.next(), trip.id(), input.amountVnd(), input.category(),
                    input.description(), input.date(), input.activityId(), account.id(), 1, now());
            store.insert(saved);
            log.info("Expense created tripId={} expenseId={}", trip.id(), saved.id());
            return saved(trip, saved, before);
        });
    }

    public ExpenseViews.Saved update(AccountRef account, String tripId, String expenseId, JsonNode body) {
        int version = ExpenseInput.version(body);
        return tx.execute(s -> {
            Trip trip = trips.lockForEdit(account, tripId);
            Expense current = require(trip.id(), expenseId);
            if (current.version() != version) {
                throw new ApiException(ErrorCode.EXPENSE_VERSION_CONFLICT,
                        Map.of("currentExpense", views(trip.id(), List.of(current)).getFirst()));
            }
            ExpenseInput input = ExpenseInput.parse(body, current, today());
            requireActivity(trip.id(), input);
            ExpenseSummary before = summary(trip);
            Expense changed = new Expense(current.id(), trip.id(), input.amountVnd(), input.category(),
                    input.description(), input.date(), input.activityId(), current.createdBy(), version + 1,
                    current.createdAt());
            store.update(changed, now());
            log.info("Expense updated tripId={} expenseId={} version={}", trip.id(), changed.id(), changed.version());
            return saved(trip, changed, before);
        });
    }

    public ExpenseViews.Deleted delete(AccountRef account, String tripId, String expenseId) {
        return tx.execute(s -> {
            Trip trip = trips.lockForEdit(account, tripId);
            UUID id = require(trip.id(), expenseId).id();
            store.delete(trip.id(), id);
            log.info("Expense deleted tripId={} expenseId={}", trip.id(), id);
            return new ExpenseViews.Deleted(id, now(), summary(trip));
        });
    }

    private ExpenseViews.Saved saved(Trip trip, Expense expense, ExpenseSummary before) {
        ExpenseSummary after = summary(trip);
        return new ExpenseViews.Saved(views(trip.id(), List.of(expense)).getFirst(), after,
                new ExpenseViews.BudgetAlert(after.crossedSince(before)));
    }

    private ExpenseSummary summary(Trip trip) {
        return ExpenseSummary.of(trip.id(), trip.spendingBudgetVnd(), store.totals(trip.id()));
    }

    private Expense require(UUID tripId, String expenseId) {
        UUID id = ExpenseInput.uuid(expenseId);
        return (id == null ? java.util.Optional.<Expense>empty() : store.find(tripId, id))
                .orElseThrow(() -> new ApiException(ErrorCode.EXPENSE_NOT_FOUND));
    }

    /** Chỉ kiểm khi request gửi hoạt động: khoản chi gắn hoạt động đã mất vẫn sửa được phần khác. */
    private void requireActivity(UUID tripId, ExpenseInput input) {
        if (input.activityGiven() && !itinerary.activityIds(tripId).contains(input.activityId())) {
            throw new ApiException(ErrorCode.EXPENSE_ACTIVITY_INVALID);
        }
    }

    private List<ExpenseViews.Item> views(UUID tripId, List<Expense> expenses) {
        Set<UUID> activities = expenses.stream().anyMatch(e -> e.activityId() != null)
                ? itinerary.activityIds(tripId) : Set.of();
        Map<UUID, String> names = accounts.displayNames(expenses.stream().map(Expense::createdBy)
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        return expenses.stream().map(e -> new ExpenseViews.Item(e.id(), e.amountVnd(), e.category(), e.description(),
                e.date(), e.activityId() != null && activities.contains(e.activityId()) ? e.activityId() : null,
                e.createdBy() == null ? null : new ExpenseViews.Person(e.createdBy(), names.get(e.createdBy())),
                e.createdAt(), e.version())).toList();
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE));
    }

    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }

    private static Integer integer(String raw, int defaultValue) {
        try {
            return raw == null ? defaultValue : Integer.valueOf(raw);
        } catch (NumberFormatException malformed) {
            return null;
        }
    }

    private static FieldErrorItem error(String field, String messageVi) {
        return new FieldErrorItem(field, ErrorCode.EXPENSE_QUERY_INVALID.name(), messageVi);
    }
}
