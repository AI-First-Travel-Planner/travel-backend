package com.aitravelplanner.itinerary.application;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Bản chụp {@code PlanOption} ({@code itinerary-api.md} §3.2 → §3.7) đọc lại khi chọn phương án (TASK-016 FR-T016-3).
 * Chỉ lấy field cần lưu; field khác (chi phí, cảnh báo, chi tiết địa điểm) tính lại khi đọc.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record SelectedOption(String timezone, List<Day> days, JsonNode unscheduledSuggestions, JsonNode lodgingOptions) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Day(LocalDate date, int dayIndex, UUID destinationId,
               @JsonProperty("isIntercityTravelDay") boolean isIntercityTravelDay,
               List<Activity> activities, List<Leg> legs, JsonNode diningOptions) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Activity(UUID id, LocalTime startTime, LocalTime endTime, PlaceRef place,
                    @JsonProperty("isPinned") boolean isPinned,
                    @JsonProperty("isManuallyEdited") boolean isManuallyEdited) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PlaceRef(UUID id) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Leg(UUID id, String scope, UUID fromActivityId, UUID toActivityId, UUID fromDestinationId,
               UUID toDestinationId, String transportMode, Measure duration, Measure distance, Measure cost,
               Source source, String routeStatus, String encodedPolyline) {
    }

    /** {@code { minutes | meters | amountVnd, status }} — giá trị {@code null} khi {@code unknown}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Measure(Long minutes, Long meters, Long amountVnd) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Source(String name, @JsonProperty("isEstimate") boolean isEstimate, Instant updatedAt) {
    }
}
