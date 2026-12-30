package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.itinerary.domain.ActivityExtras;
import com.aitravelplanner.itinerary.domain.ActivityWarnings;
import com.aitravelplanner.itinerary.persistence.ItineraryLegEntity;
import com.aitravelplanner.place.domain.Place;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** Lịch trình đã lưu kèm phần tính khi đọc ({@code itinerary-api.md} §3.9, TASK-016 FR-T016-4). */
public record ItineraryView(UUID tripId, int version, String sourceOptionKind, String timezone, boolean isMismatched,
                            List<String> mismatchReasons, List<Day> days, JsonNode unscheduledSuggestions,
                            JsonNode lodgingOptions, CostEstimate costEstimate, Instant selectedAt,
                            Instant updatedAt) {

    public record Day(LocalDate date, int dayIndex, UUID destinationId, boolean isIntercityTravelDay,
                      List<Activity> activities, List<ItineraryLegEntity.Values> legs, JsonNode diningOptions) {
    }

    /** @param backup nơi dự phòng; {@code null} khi chưa có hoặc nơi đó không còn trong dữ liệu */
    public record Activity(UUID id, LocalDate date, LocalTime startTime, LocalTime endTime, Place place,
                           boolean isPinned, boolean isManuallyEdited, List<ActivityWarnings.Warning> warnings,
                           ActivityExtras extras, Place backup) {
    }
}
