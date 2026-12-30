package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.SharedTripMapper;
import com.aitravelplanner.community.application.SharedTripMapper.SharedTrip;
import com.aitravelplanner.place.api.dto.PlaceResponse;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * {@code SharedTrip} ({@code community-api.md} §3.4). Mọi khoá luôn có mặt, kể cả khi {@code null}; không có khoá nào
 * ngoài contract (R-08.7, NFR-BE-17).
 */
public record SharedTripResponse(UUID id, ProfileSummaryResponse author, boolean isMine, String level, String caption,
                                 List<Destination> destinations, int dayCount, int activityCount,
                                 Integer travelerCount, LocalDate startDate, LocalDate endDate, Cost costEstimate,
                                 Itinerary itinerary, List<StopCount> stopCountsByType, int likeCount,
                                 int commentCount, int saveCount, boolean isLiked, boolean isSaved,
                                 UUID copiedTripId, Instant publishedAt, Instant updatedAt) {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public static SharedTripResponse from(SharedTrip t) {
        return new SharedTripResponse(t.id(), ProfileSummaryResponse.from(t.author()), t.isMine(), t.level().value(),
                t.caption(), t.destinations().stream().map(d -> new Destination(d.id(), d.name())).toList(),
                t.dayCount(), t.activityCount(), t.travelerCount(), t.startDate(), t.endDate(),
                t.costEstimate() == null ? null
                        : new Cost(t.costEstimate().totalVnd(), t.costEstimate().isIncomplete()),
                t.itinerary() == null ? null : itinerary(t.itinerary()),
                t.stopCountsByType().stream().map(c -> new StopCount(c.type(), c.count())).toList(),
                t.likeCount(), t.commentCount(), t.saveCount(), t.isLiked(), t.isSaved(), t.copiedTripId(),
                t.publishedAt(), t.updatedAt());
    }

    private static Itinerary itinerary(SharedTripMapper.SharedItinerary i) {
        return new Itinerary(i.timezone(), i.days().stream().map(d -> new Day(d.dayIndex(), d.date(),
                d.destinationId(), d.isIntercityTravelDay(), d.activities().stream()
                .map(a -> new Activity(a.date(), a.startTime().format(HH_MM), a.endTime().format(HH_MM),
                        place(a))).toList())).toList());
    }

    /** {@code showCost = false} ⇒ {@code place.price = null}. */
    private static PlaceResponse place(SharedTripMapper.SharedActivity a) {
        PlaceResponse p = PlaceResponse.from(a.place());
        if (a.showPrice()) {
            return p;
        }
        return new PlaceResponse(p.id(), p.destinationId(), p.type(), p.name(), p.coordinates(), p.interestTags(),
                p.dishes(), p.openingHours(), p.visitDuration(), null, p.rating(), p.ratingCount(), p.providerUrl(),
                p.source(), p.updatedAt(), p.address(), p.category(), p.diningCategory(), p.coverPhoto(),
                p.origin());
    }

    public record Destination(UUID id, String name) {
    }

    public record Cost(long totalVnd, boolean isIncomplete) {
    }

    public record Itinerary(String timezone, List<Day> days) {
    }

    public record Day(int dayIndex, LocalDate date, UUID destinationId, boolean isIntercityTravelDay,
                      List<Activity> activities) {
    }

    public record Activity(LocalDate date, String startTime, String endTime, PlaceResponse place) {
    }

    public record StopCount(String type, int count) {
    }
}
