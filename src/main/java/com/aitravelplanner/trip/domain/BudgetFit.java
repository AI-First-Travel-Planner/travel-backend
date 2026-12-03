package com.aitravelplanner.trip.domain;

/** Chi phí ước tính của điểm đến so với ngân sách. {@code UNKNOWN}: chưa có dữ liệu chi phí (thiếu ≠ 0). */
public enum BudgetFit {
    WITHIN,
    UNKNOWN,
    OVER
}
