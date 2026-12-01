package com.aitravelplanner.planner.api.dto;

import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.planner.domain.PlanJob;

import java.time.Instant;
import java.util.UUID;

/** {@code PlanJob} ({@code itinerary-api.md} §3.1). Đủ 11 field, kể cả khi {@code null}. */
public record PlanJobResponse(UUID id, UUID tripId, String kind, String status, String stage, Integer optionCount,
                              Failure failure, String cancelReason, Instant createdAt, Instant startedAt,
                              Instant finishedAt) {

    public record Failure(String code, String messageVi, String messageEn) {
    }

    public static PlanJobResponse from(PlanJob job) {
        Failure failure = null;
        if (job.status() == PlanJob.Status.FAILED && job.failureCode() != null) {
            ErrorCode code = ErrorCode.valueOf(job.failureCode());
            failure = new Failure(code.name(), code.messageVi(), code.messageEn());
        }
        return new PlanJobResponse(job.id(), job.tripId(), job.kind().value(), job.status().value(),
                job.stage() == null ? null : job.stage().value(), job.optionCount(), failure,
                job.cancelReason() == null ? null : job.cancelReason().value(), job.createdAt(), job.startedAt(),
                job.finishedAt());
    }
}
