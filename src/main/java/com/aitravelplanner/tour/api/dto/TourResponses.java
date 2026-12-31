package com.aitravelplanner.tour.api.dto;

import com.aitravelplanner.place.api.dto.PhotoResponse;
import com.aitravelplanner.place.api.dto.PlaceResponse;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import com.aitravelplanner.tour.application.TourService;
import com.aitravelplanner.tour.domain.Tour;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** {@code tour-api.md} v0.1 §3. Luôn trả đủ field, kể cả khi {@code null}. */
public final class TourResponses {

    private TourResponses() {
    }

    public record Duration(Integer minutes, String status) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Summary(UUID id, UUID destinationId, String name, String providerName, PhotoResponse coverImage,
                          PlaceResponse.Price price, Duration duration, BigDecimal rating, Integer ratingCount,
                          @JsonProperty("isSample") boolean isSample) {

        public static Summary from(TourService.Listed l) {
            Tour t = l.tour();
            return new Summary(t.id(), t.destinationId(), t.name(), t.providerName(),
                    l.photos().isEmpty() ? null : PhotoResponse.thumbnail(l.photos().getFirst()), priceOf(t),
                    durationOf(t), null, null, t.sample());
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Detail(UUID id, UUID destinationId, String name, String providerName, String providerUrl,
                         List<PhotoResponse> images, PlaceResponse.Price price, Duration duration,
                         List<String> includes, List<String> excludes, BigDecimal rating, Integer ratingCount,
                         @JsonProperty("isSample") boolean isSample,
                         @JsonProperty("isInItinerary") Boolean isInItinerary) {

        public static Detail from(TourService.Detail d) {
            Tour t = d.listed().tour();
            return new Detail(t.id(), t.destinationId(), t.name(), t.providerName(), t.providerUrl(),
                    d.listed().photos().stream().map(PhotoResponse::from).toList(), priceOf(t), durationOf(t),
                    t.includes(), t.excludes(), null, null, t.sample(), d.inItinerary());
        }
    }

    private static PlaceResponse.Price priceOf(Tour t) {
        return t.priceVnd() == null
                ? new PlaceResponse.Price(null, DataStatus.UNKNOWN.value(), PriceUnit.PER_PERSON.value(), true, null, null)
                : new PlaceResponse.Price(t.priceVnd(), DataStatus.KNOWN.value(), PriceUnit.PER_PERSON.value(), true,
                        t.source(), t.updatedAt());
    }

    private static Duration durationOf(Tour t) {
        return new Duration(t.minutes(), (t.minutes() == null ? DataStatus.UNKNOWN : DataStatus.KNOWN).value());
    }
}
