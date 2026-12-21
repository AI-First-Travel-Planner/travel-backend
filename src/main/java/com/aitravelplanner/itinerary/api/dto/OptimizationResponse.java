package com.aitravelplanner.itinerary.api.dto;

import com.aitravelplanner.itinerary.domain.ItineraryReorder;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/** {@code ItineraryOptimization} ({@code itinerary-api.md} §3.12) — luôn đủ field, kể cả khi {@code null}. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record OptimizationResponse(int baseVersion, String goal, String outcome, Minutes travelMinutes,
                                   List<Day> days) {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public record Minutes(int before, int after) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Day(LocalDate date, int dayIndex, String status, String skipReason, Minutes travelMinutes,
                      List<Activity> activities) {
    }

    public record Activity(UUID activityId, String startTime, String endTime, String previousStartTime,
                           @JsonProperty("isHeld") boolean isHeld) {
    }

    public static OptimizationResponse from(int baseVersion, String goal, ItineraryReorder.Result r) {
        return new OptimizationResponse(baseVersion, goal, r.outcome().value(), minutes(r.travelMinutes()),
                r.days().stream().map(d -> new Day(d.date(), d.dayIndex(), d.status().value(),
                        d.skipReason() == null ? null : d.skipReason().value(), minutes(d.travelMinutes()),
                        d.activities().stream().map(a -> new Activity(a.activityId(), hhmm(a.start()),
                                hhmm(a.end()), hhmm(a.previousStart()), a.held())).toList())).toList());
    }

    private static Minutes minutes(ItineraryReorder.Minutes m) {
        return m == null ? null : new Minutes(m.before(), m.after());
    }

    private static String hhmm(LocalTime t) {
        return t.format(HH_MM);
    }
}
