package com.aitravelplanner.planner.api.dto;

import com.aitravelplanner.planner.application.OptionReportService;

import java.time.Instant;
import java.util.UUID;

/** Response §2.5: không trả lại lý do hay bản chụp (contract không có). */
public record OptionReportResponse(UUID reportId, UUID tripId, UUID optionId, Instant createdAt) {

    public static OptionReportResponse from(OptionReportService.Report report) {
        return new OptionReportResponse(report.id(), report.tripId(), report.optionId(), report.createdAt());
    }
}
