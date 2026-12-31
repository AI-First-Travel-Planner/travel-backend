package com.aitravelplanner.expense.domain;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;
import java.util.Optional;

/** Nhóm chi ({@code expense-api.md} §3.3). */
public enum ExpenseCategory {
    FOOD("food", "Ăn uống"),
    TRANSPORT("transport", "Đi lại"),
    LODGING("lodging", "Chỗ ở"),
    TICKETS("tickets", "Vé"),
    SHOPPING("shopping", "Mua sắm"),
    OTHER("other", "Khác");

    private final String value;
    private final String nameVi;

    ExpenseCategory(String value, String nameVi) {
        this.value = value;
        this.nameVi = nameVi;
    }

    @JsonValue
    public String value() {
        return value;
    }

    /** Dùng làm mô tả khi người dùng để trống. */
    public String nameVi() {
        return nameVi;
    }

    public static Optional<ExpenseCategory> parse(String value) {
        return Arrays.stream(values()).filter(c -> c.value.equals(value)).findFirst();
    }
}
