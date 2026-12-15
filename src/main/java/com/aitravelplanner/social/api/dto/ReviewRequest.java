package com.aitravelplanner.social.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Viết/sửa đánh giá: điểm nguyên 1–5 và nội dung bắt buộc (≤ 2000 ký tự). */
public record ReviewRequest(@NotNull @Min(1) @Max(5) Integer rating, @NotBlank @Size(max = 2000) String content) {}
