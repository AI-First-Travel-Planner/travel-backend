package com.aitravelplanner.itinerary.api.dto;

import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.itinerary.application.ItineraryView;
import com.aitravelplanner.itinerary.domain.ActivityWarnings;
import com.aitravelplanner.itinerary.persistence.ItineraryLegEntity;
import com.aitravelplanner.place.api.dto.PlaceResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/** {@code Itinerary} ({@code itinerary-api.md} §3.9) — luôn đủ field, kể cả khi {@code null}; giờ {@code HH:mm}. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ItineraryResponse(UUID tripId, int version, String sourceOptionKind, String timezone, Mismatch mismatch,
                                List<Day> days, JsonNode unscheduledSuggestions, JsonNode lodgingOptions,
                                Cost costEstimate, Instant selectedAt, Instant updatedAt) {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public record Mismatch(@JsonProperty("isMismatched") boolean isMismatched, List<String> reasons) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Day(LocalDate date, int dayIndex, UUID destinationId,
                      @JsonProperty("isIntercityTravelDay") boolean isIntercityTravelDay, List<Activity> activities,
                      List<Leg> legs, JsonNode diningOptions) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Activity(UUID id, LocalDate date, String startTime, String endTime, PlaceResponse place,
                           @JsonProperty("isPinned") boolean isPinned,
                           @JsonProperty("isManuallyEdited") boolean isManuallyEdited, List<Warning> warnings,
                           String note, Long budgetVnd, Backup backup) {

        /** Ghi chú là dữ liệu riêng tư ({@code itinerary-api.md} §3.15): không in ra. */
        @Override
        public String toString() {
            return "Activity[id=" + id + "]";
        }
    }

    /** Nơi dự phòng (§3.4, TASK-191). */
    public record Backup(PlaceResponse place) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Warning(String type, UUID relatedActivityId) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Leg(UUID id, String scope, UUID fromActivityId, UUID toActivityId, UUID fromDestinationId,
                      UUID toDestinationId, String transportMode, Minutes duration, Meters distance, Amount cost,
                      Source source, String routeStatus) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Minutes(Integer minutes, String status) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Meters(Integer meters, String status) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Amount(Long amountVnd, String status) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Source(String name, @JsonProperty("isEstimate") boolean isEstimate, Instant updatedAt) {
    }

    /** {@code CostEstimate} §3.8. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Cost(@JsonProperty("isEstimate") boolean isEstimate, long totalVnd, long budgetVnd,
                       @JsonProperty("isOverBudget") boolean isOverBudget, long overBudgetVnd,
                       @JsonProperty("isIncomplete") boolean isIncomplete, boolean excludesIntercityTransport,
                       List<String> notIncluded,
                       int travelerCountUsed, @JsonProperty("isTravelerCountAssumed") boolean isTravelerCountAssumed,
                       List<Category> categories, Instant calculatedAt) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Category(String category, Long amountVnd, String status, boolean basedOnTopChoice,
                           List<CostSource> sources) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record CostSource(String name, Instant updatedAt) {
    }

    public static ItineraryResponse from(ItineraryView v) {
        return new ItineraryResponse(v.tripId(), v.version(), v.sourceOptionKind(), v.timezone(),
                new Mismatch(v.isMismatched(), v.mismatchReasons()),
                v.days().stream().map(ItineraryResponse::day).toList(), v.unscheduledSuggestions(),
                v.lodgingOptions(), cost(v.costEstimate()), v.selectedAt(), v.updatedAt());
    }

    private static Day day(ItineraryView.Day d) {
        return new Day(d.date(), d.dayIndex(), d.destinationId(), d.isIntercityTravelDay(),
                d.activities().stream().map(ItineraryResponse::activity).toList(),
                d.legs().stream().map(ItineraryResponse::leg).toList(), d.diningOptions());
    }

    private static Activity activity(ItineraryView.Activity a) {
        return new Activity(a.id(), a.date(), a.startTime().format(HH_MM), a.endTime().format(HH_MM),
                PlaceResponse.from(a.place()), a.isPinned(), a.isManuallyEdited(),
                a.warnings().stream().map(ItineraryResponse::warning).toList(), a.extras().note(),
                a.extras().budgetVnd(), a.backup() == null ? null : new Backup(PlaceResponse.from(a.backup())));
    }

    private static Warning warning(ActivityWarnings.Warning w) {
        return new Warning(w.type().value(), w.relatedActivityId());
    }

    private static Leg leg(ItineraryLegEntity.Values l) {
        return new Leg(l.id(), l.scope(), l.fromActivityId(), l.toActivityId(), l.fromDestinationId(),
                l.toDestinationId(), l.transportMode(), new Minutes(l.durationMinutes(), status(l.durationMinutes())),
                new Meters(l.distanceMeters(), status(l.distanceMeters())), new Amount(l.costVnd(), status(l.costVnd())),
                new Source(l.source(), l.estimate(), l.sourceUpdatedAt()), l.routeStatus());
    }

    private static String status(Object value) {
        return value == null ? "unknown" : "known";
    }

    private static Cost cost(CostEstimate c) {
        return new Cost(c.isEstimate(), c.totalVnd(), c.budgetVnd(), c.isOverBudget(), c.overBudgetVnd(),
                c.isIncomplete(), c.excludesIntercityTransport(), c.notIncluded().stream().map(CostEstimate.CostCategory::value).toList(),
                c.travelerCountUsed(), c.isTravelerCountAssumed(),
                c.categories().stream().map(x -> new Category(x.category().value(), x.amountVnd(), x.status().value(),
                        x.basedOnTopChoice(), x.sources().stream()
                        .map(s -> new CostSource(s.name(), s.updatedAt())).toList())).toList(),
                c.calculatedAt());
    }

    @Override
    public String toString() {
        return "ItineraryResponse[tripId=" + tripId + ", version=" + version + "]";
    }
}
