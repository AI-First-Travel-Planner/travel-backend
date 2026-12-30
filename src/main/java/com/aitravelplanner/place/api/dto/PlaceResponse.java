package com.aitravelplanner.place.api.dto;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * {@code Place} ({@code place-api.md} v0.4 §3.1 → §3.4). Mọi field có mặt kể cả khi {@code null}; giờ dạng
 * {@code HH:mm}, enum dạng snake_case.
 */
public record PlaceResponse(UUID id, UUID destinationId, String type, String name, Coordinates coordinates,
                            List<Interest> interestTags, List<String> dishes, OpeningHours openingHours,
                            VisitDuration visitDuration, Price price, BigDecimal rating, Integer ratingCount,
                            String providerUrl, String source, Instant updatedAt, String address, String category,
                            String diningCategory, PhotoResponse coverPhoto, String origin) {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public record Coordinates(BigDecimal lat, BigDecimal lng) {
    }

    public record OpeningHours(String status, List<DayHours> weekly, List<LocalDate> closedDates, String source,
                               Instant updatedAt) {
    }

    public record DayHours(int dayOfWeek, @JsonProperty("isClosed") boolean isClosed, List<Period> periods) {
    }

    public record Period(String open, String close) {
    }

    public record VisitDuration(Integer minutes, String status, String source, Instant updatedAt) {
    }

    public record Price(Long amountVnd, String status, String unit, @JsonProperty("isEstimate") boolean isEstimate,
                        String source, Instant updatedAt) {
    }

    public static PlaceResponse from(Place p) {
        return of(p, PhotoResponse.coverOf(p));
    }

    /** Bản để lưu vào CSDL: {@code coverPhoto = null}, điền lại lúc trả bằng {@link CoverPhotos} (TASK-115). */
    public static PlaceResponse forStorage(Place p) {
        return of(p, null);
    }

    private static PlaceResponse of(Place p, PhotoResponse coverPhoto) {
        Place.OpeningHours h = p.openingHours();
        List<DayHours> weekly = h.weekly() == null ? null : h.weekly().stream()
                .map(d -> new DayHours(d.dayOfWeek(), d.closed(), d.periods().stream()
                        .map(x -> new Period(x.open().format(HH_MM), x.close().format(HH_MM)))
                        .toList()))
                .toList();
        Place.VisitDuration v = p.visitDuration();
        Place.PlacePrice pr = p.price();
        return new PlaceResponse(p.id(), p.destinationId(), p.type().value(), p.name(),
                p.coordinates() == null ? null : new Coordinates(p.coordinates().lat(), p.coordinates().lng()),
                p.interestTags(), p.dishes(),
                new OpeningHours(h.status().value(), weekly, h.closedDates(), h.source(), h.updatedAt()),
                new VisitDuration(v.minutes(), v.status().value(), v.source(), v.updatedAt()),
                new Price(pr.amountVnd(), pr.status().value(), pr.unit().value(), pr.isEstimate(), pr.source(),
                        pr.updatedAt()),
                p.rating(), p.ratingCount(), p.providerUrl(), p.source(), p.updatedAt(), p.address(),
                p.category() == null ? null : p.category().value(),
                p.diningCategory() == null ? null : p.diningCategory().value(), coverPhoto,
                p.origin().value());
    }
}
