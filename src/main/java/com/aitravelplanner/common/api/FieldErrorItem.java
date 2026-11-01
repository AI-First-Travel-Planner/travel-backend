package com.aitravelplanner.common.api;

/**
 * Một lỗi tại trường ({@code account-api.md} §3.4).
 * {@code field} là đường dẫn JSON trong request, vd {@code consent.termsVersion}, {@code days[0].activities[2].endTime}.
 */
public record FieldErrorItem(String field, String code, String messageVi) {
}
