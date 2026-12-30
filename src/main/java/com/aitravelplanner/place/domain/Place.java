package com.aitravelplanner.place.domain;

import com.aitravelplanner.common.domain.Interest;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Một địa điểm của điểm đến ({@code place-api.md} v0.4 §3.1 → §3.7). Thiếu ≠ 0: dữ liệu không biết là {@code null}
 * kèm {@link DataStatus#UNKNOWN} (R-BE-01). Giờ là giờ địa phương của điểm đến. {@code address}, {@code category},
 * {@code introduction} là {@code null} khi chưa có; {@code category} chỉ có ở điểm tham quan (TASK-106).
 * {@code diningCategory} chỉ có ở quán ăn; {@code phone} dạng {@code +84…} hoặc tổng đài 1800, 1900 (TASK-108).
 * {@code photos} tối đa 5, ảnh đầu là ảnh bìa, rỗng khi chưa có (TASK-115). {@code origin} không {@code null}; nơi người
 * dùng tự thêm chỉ có trong lịch của chính chuyến đó (TASK-170).
 */
public record Place(UUID id, UUID destinationId, PlaceType type, String name, Coordinates coordinates,
                    List<Interest> interestTags, List<String> dishes, OpeningHours openingHours,
                    VisitDuration visitDuration, PlacePrice price, BigDecimal rating, Integer ratingCount,
                    String providerUrl, String source, Instant updatedAt, String address, PlaceCategory category,
                    Introduction introduction, DiningCategory diningCategory, String phone, List<Photo> photos,
                    PlaceOrigin origin) {

    /** Địa điểm có sẵn. */
    public Place(UUID id, UUID destinationId, PlaceType type, String name, Coordinates coordinates,
                 List<Interest> interestTags, List<String> dishes, OpeningHours openingHours,
                 VisitDuration visitDuration, PlacePrice price, BigDecimal rating, Integer ratingCount,
                 String providerUrl, String source, Instant updatedAt, String address, PlaceCategory category,
                 Introduction introduction, DiningCategory diningCategory, String phone, List<Photo> photos) {
        this(id, destinationId, type, name, coordinates, interestTags, dishes, openingHours, visitDuration, price,
                rating, ratingCount, providerUrl, source, updatedAt, address, category, introduction, diningCategory,
                phone, photos, PlaceOrigin.CATALOG);
    }

    /** Địa điểm chưa có ảnh. */
    public Place(UUID id, UUID destinationId, PlaceType type, String name, Coordinates coordinates,
                 List<Interest> interestTags, List<String> dishes, OpeningHours openingHours,
                 VisitDuration visitDuration, PlacePrice price, BigDecimal rating, Integer ratingCount,
                 String providerUrl, String source, Instant updatedAt, String address, PlaceCategory category,
                 Introduction introduction, DiningCategory diningCategory, String phone) {
        this(id, destinationId, type, name, coordinates, interestTags, dishes, openingHours, visitDuration, price,
                rating, ratingCount, providerUrl, source, updatedAt, address, category, introduction, diningCategory,
                phone, List.of());
    }

    /** Địa điểm chưa có địa chỉ, loại nơi, bài giới thiệu, loại quán ăn, số điện thoại, ảnh. */
    public Place(UUID id, UUID destinationId, PlaceType type, String name, Coordinates coordinates,
                 List<Interest> interestTags, List<String> dishes, OpeningHours openingHours,
                 VisitDuration visitDuration, PlacePrice price, BigDecimal rating, Integer ratingCount,
                 String providerUrl, String source, Instant updatedAt) {
        this(id, destinationId, type, name, coordinates, interestTags, dishes, openingHours, visitDuration, price,
                rating, ratingCount, providerUrl, source, updatedAt, null, null, null, null, null);
    }

    /** Nơi tự thêm theo điểm đến của ngày nó đang nằm ({@code place-api.md} §3.8); nơi có sẵn giữ nguyên. */
    public Place inDestination(UUID destination) {
        return !origin.isCustom() || destination.equals(destinationId) ? this
                : new Place(id, destination, type, name, coordinates, interestTags, dishes, openingHours, visitDuration,
                price, rating, ratingCount, providerUrl, source, updatedAt, address, category, introduction,
                diningCategory, phone, photos, origin);
    }

    /** Chỉ id: tên, địa chỉ, toạ độ của nơi tự thêm không được vào nhật ký hay thông báo lỗi (TASK-170). */
    @Override
    public String toString() {
        return "Place[id=" + id + ", origin=" + origin + "]";
    }

    /** Biết giá và đúng đơn vị {@code unit}; giá sai đơn vị coi như thiếu (FR-T028-4). 0 đồng là đã biết giá. */
    public boolean hasPrice(PriceUnit unit) {
        return price != null && price.status() == DataStatus.KNOWN && price.unit() == unit
                && price.amountVnd() != null;
    }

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

    /** Loại nơi của điểm tham quan ({@code place-api.md} §3.1). */
    public enum PlaceCategory {
        BEACH("beach"), MUSEUM("museum"), TEMPLE_CHURCH("temple_church"), PARK_NATURE("park_nature"),
        MARKET_SHOPPING("market_shopping"), BRIDGE("bridge"), ENTERTAINMENT("entertainment"), LANDMARK("landmark");

        private final String value;

        PlaceCategory(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static java.util.Optional<PlaceCategory> parse(String value) {
            for (PlaceCategory c : values()) {
                if (c.value.equals(value)) {
                    return java.util.Optional.of(c);
                }
            }
            return java.util.Optional.empty();
        }
    }

    /** Loại quán ăn ({@code place-api.md} §3.1). Cũng dùng để chia quán vào bữa hay chỗ cà phê (TASK-141). */
    public enum DiningCategory {
        RESTAURANT("restaurant"), CAFE("cafe"), STREET_FOOD("street_food"), SEAFOOD("seafood"),
        DESSERT_DRINKS("dessert_drinks"), BAR("bar");

        private final String value;

        DiningCategory(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static java.util.Optional<DiningCategory> parse(String value) {
            for (DiningCategory c : values()) {
                if (c.value.equals(value)) {
                    return java.util.Optional.of(c);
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

    /** Bài giới thiệu ngắn do đội dự án viết, luôn kèm trang nguồn (BRULE-ATP-50). */
    public record Introduction(String text, String sourceUrl) {
    }

    /**
     * Ảnh do đội dự án nạp (CR-014). {@code url} (bản lớn) và {@code thumbnailUrl}
     * (cạnh {@link #THUMBNAIL_PX}) là URL ký sinh lúc đọc: không lưu, không log. {@code license},
     * {@code licenseUrl}, {@code sourceUrl} là {@code null} với ảnh đội tự chụp. Ảnh ngoài kho
     * (TASK-180): {@code author} là tên nguồn, {@code license} {@code null}, {@code sourceUrl} luôn có.
     */
    public record Photo(String url, String thumbnailUrl, int width, int height, String author, String license,
                        String licenseUrl, String sourceUrl) {

        /** Cạnh bản thu nhỏ ở kho ảnh ({@code MediaStorage.deliveryUrl(…, true)}). */
        public static final int THUMBNAIL_PX = 320;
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
