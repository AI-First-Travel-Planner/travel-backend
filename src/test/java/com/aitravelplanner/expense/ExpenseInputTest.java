package com.aitravelplanner.expense;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.expense.application.ExpenseInput;
import com.aitravelplanner.expense.domain.Expense;
import com.aitravelplanner.expense.domain.ExpenseCategory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** TASK-219 TC-02 · {@code expense-api.md} §2.3, §2.4. */
class ExpenseInputTest {

    static final LocalDate TODAY = LocalDate.of(2027, 1, 12);
    static final UUID ACTIVITY = UUID.randomUUID();

    static ExpenseInput parse(String json, Expense current) {
        try {
            return ExpenseInput.parse(new ObjectMapper().readTree(json), current, TODAY);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    static Expense current(String description) {
        return new Expense(UUID.randomUUID(), UUID.randomUUID(), 100, ExpenseCategory.FOOD, description,
                LocalDate.of(2027, 1, 10), ACTIVITY, null, 3, Instant.EPOCH);
    }

    static List<String> invalidFields(String json) {
        ApiException e = catchThrowableOfType(ApiException.class, () -> parse(json, null));
        assertThat(e).isNotNull();
        assertThat(e.code()).isEqualTo(ErrorCode.EXPENSE_VALIDATION_FAILED);
        @SuppressWarnings("unchecked")
        List<FieldErrorItem> items = (List<FieldErrorItem>) e.details().get(ApiError.DETAIL_FIELD_ERRORS);
        return items.stream().map(FieldErrorItem::field).toList();
    }

    @Test
    void create_blankDescriptionAndDate_takeDefaults() {
        ExpenseInput in = parse("{\"amountVnd\":450000,\"category\":\"food\",\"description\":\"  \"}", null);

        assertThat(in).isEqualTo(new ExpenseInput(450_000, ExpenseCategory.FOOD, "Ăn uống", TODAY, null, false));
    }

    @Test
    void create_reportsEveryInvalidField() {
        assertThat(invalidFields("{}")).containsExactly("amountVnd", "category");
        assertThat(invalidFields("{\"amountVnd\":1,\"category\":\"x\",\"description\":\"" + "a".repeat(101)
                + "\",\"date\":\"2027-02-30\",\"activityId\":\"1\"}"))
                .containsExactly("category", "description", "date", "activityId");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "10000000001", "1.5", "\"100\"", "null"})
    void amount_outOfRangeOrWrongType(String amount) {
        assertThat(invalidFields("{\"amountVnd\":" + amount + ",\"category\":\"food\"}")).containsExactly("amountVnd");
    }

    @Test
    void amount_limitsAreInclusive() {
        assertThat(parse("{\"amountVnd\":10000000000,\"category\":\"food\"}", null).amountVnd())
                .isEqualTo(10_000_000_000L);
        assertThat(parse("{\"amountVnd\":1,\"category\":\"food\"}", null).amountVnd()).isEqualTo(1);
    }

    @Test
    void patch_absentFieldsStay() {
        ExpenseInput in = parse("{\"version\":3,\"amountVnd\":200}", current("Phở"));

        assertThat(in).isEqualTo(new ExpenseInput(200, ExpenseCategory.FOOD, "Phở", LocalDate.of(2027, 1, 10),
                ACTIVITY, false));
    }

    @Test
    void patch_nullClears() {
        ExpenseInput in = parse("{\"description\":null,\"date\":null,\"activityId\":null}", current("Phở"));

        assertThat(in.description()).isEqualTo("Ăn uống");
        assertThat(in.date()).isEqualTo(TODAY);
        assertThat(in.activityId()).isNull();
    }

    @Test
    void patch_categoryChange_movesOnlyDefaultDescription() {
        assertThat(parse("{\"category\":\"tickets\"}", current("Ăn uống")).description()).isEqualTo("Vé");
        assertThat(parse("{\"category\":\"tickets\"}", current("Phở")).description()).isEqualTo("Phở");
    }
}
