package com.aitravelplanner.place.domain;

import com.aitravelplanner.common.domain.Interest;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Một địa điểm của điểm đến ({@code place-api.md} v0.1 §3.1 → §3.4). Thiếu ≠ 0: dữ liệu không biết là {@code null}
 * kèm {@link DataStatus#UNKNOWN} (R-BE-01). Giờ là giờ địa phương của điểm đến.
 */
public record Place(UUID id, UUID destinationId, PlaceType type, String name, Coordinates coordinates,
                    List<Interest> interestTags, List<String> dishes, OpeningHours openingHours,
                    VisitDuration visitDuration, PlacePrice price, BigDecimal rating, Integer ratingCount,
                    String providerUrl, String source, Instant updatedAt) {

    public enum PlaceType {
        ATTRACTION("attraction"), LODGING("lodging"), DINING("dining");

        private final String value;

        PlaceType(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static java.util.Optional<PlaceType> parse(String value) {
            for (PlaceType t : values()) {
                if (t.value.equals(value)) {
                    return java.util.Optional.of(t);
                }
            }
            return java.util.Optional.empty();
        }
    }

    public enum DataStatus {
        KNOWN("known"), UNKNOWN("unknown");

        private final String value;

        DataStatus(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public enum PriceUnit {
        PER_PERSON("per_person"), PER_ROOM_NIGHT("per_room_night");

        private final String value;

        PriceUnit(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public record Coordinates(BigDecimal lat, BigDecimal lng) {
    }

    /** {@code weekly = null} khi {@code status = UNKNOWN}. */
    public record OpeningHours(DataStatus status, List<DayHours> weekly, List<LocalDate> closedDates, String source,
                               Instant updatedAt) {
    }

    /** {@code dayOfWeek} 1 (thứ Hai) → 7 (Chủ nhật), ISO 8601. {@code closed} ⇒ đóng cả ngày, {@code periods} rỗng. */
    public record DayHours(int dayOfWeek, boolean closed, List<Period> periods) {
    }

    public record Period(LocalTime open, LocalTime close) {
    }

    /** {@code minutes = null} khi thiếu — không có giá trị mặc định (BRULE-ATP-19). */
    public record VisitDuration(Integer minutes, DataStatus status, String source, Instant updatedAt) {
    }

    /** {@code amountVnd = null} khi thiếu giá; {@code isEstimate} luôn {@code true} (BRULE-ATP-14). */
    public record PlacePrice(Long amountVnd, DataStatus status, PriceUnit unit, boolean isEstimate, String source,
                             Instant updatedAt) {
    }
}
