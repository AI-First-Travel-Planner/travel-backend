package com.aitravelplanner.planner.domain;

import java.time.Instant;
import java.util.UUID;

/** Lượt tạo phương án vừa thành {@code succeeded} (TASK-068). Phát trong giao dịch lưu phương án. */
public record PlanJobSucceeded(UUID jobId, UUID tripId, int optionCount, Instant at) {
}
