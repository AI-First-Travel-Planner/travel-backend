package com.aitravelplanner.common.api;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/**
 * Trang dữ liệu đặt trong {@code data} theo "Backend API Contract v3.0" (API-20, API-23):
 * {@code {content, page, size, totalElements, totalPages}}, {@code page} tính từ 0.
 */
public record PageData<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <E, T> PageData<T> of(Page<E> page, Function<E, T> mapper) {
        return new PageData<>(page.getContent().stream().map(mapper).toList(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
