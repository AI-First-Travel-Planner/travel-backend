package com.aitravelplanner.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Envelope duy nhất của surface {@code app} ({@code _conventions.md} §3).
 * Thành công: {@code {success: true, data, pagination?}} · Lỗi: {@code {success: false, error}}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(boolean success, T data, Pagination pagination, ApiError error) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, null);
    }

    public static <T> ApiResponse<T> page(T data, Pagination pagination) {
        return new ApiResponse<>(true, data, pagination, null);
    }

    public static <T> ApiResponse<T> failure(ApiError error) {
        return new ApiResponse<>(false, null, null, error);
    }

    public record Pagination(int limit, int offset, long total) {
    }
}
