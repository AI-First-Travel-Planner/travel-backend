package com.aitravelplanner.integrations.places;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.Coordinates;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.DayHours;
import com.aitravelplanner.place.domain.Place.DiningCategory;
import com.aitravelplanner.place.domain.Place.Introduction;
import com.aitravelplanner.place.domain.Place.OpeningHours;
import com.aitravelplanner.place.domain.Place.Period;
import com.aitravelplanner.place.domain.Place.Photo;
import com.aitravelplanner.place.domain.Place.PlaceCategory;
import com.aitravelplanner.place.domain.Place.PlacePrice;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import com.aitravelplanner.place.domain.Place.VisitDuration;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * Dữ liệu địa điểm mock tất định ({@code place-api.md} §5; giá trị cụ thể chốt ở phiếu TASK-008 §5.3).
 * 10 địa điểm mỗi điểm đến, id {@code 01900000-0000-7000-8000-0000000e{DD}{SS}}, gồm đủ ca dữ liệu thiếu.
 * Tên chung chung, không phải địa danh thật — số liệu chỉ dùng để thử.
 */
public class MockPlaceSource implements PlaceSource {

    static final String SOURCE = "Dữ liệu mẫu (mock)";
    static final String MANUAL_SOURCE = "nhập tay";
    static final Instant UPDATED_AT = Instant.parse("2026-10-20T00:00:00Z");
    static final Instant DURATION_UPDATED_AT = Instant.parse("2026-10-22T00:00:00Z");
    static final BigDecimal OFFSET_STEP = new BigDecimal("0.001");

    /** Tâm điểm đến theo 2 chữ số cuối của id điểm đến ({@code trip-api.md} §2.1, migration V5). */
    private static final Map<String, Coordinates> CENTERS = new LinkedHashMap<>();

    static {
        CENTERS.put("01", coord("21.0285", "105.8542"));
        CENTERS.put("02", coord("16.0544", "108.2022"));
        CENTERS.put("03", coord("15.8801", "108.3380"));
        CENTERS.put("04", coord("11.9404", "108.4583"));
        CENTERS.put("05", coord("10.7769", "106.7009"));
        CENTERS.put("06", coord("10.3460", "107.0843"));
    }

    private final Map<UUID, List<Place>> byDestination;

    public MockPlaceSource() {
        Map<UUID, List<Place>> map = new LinkedHashMap<>();
        CENTERS.forEach((dd, center) -> {
            UUID destinationId = UUID.fromString("01900000-0000-7000-8000-0000000000" + dd);
            List<Place> places = new ArrayList<>();
            for (int ss = 1; ss <= 10; ss++) {
                places.add(place(destinationId, dd, ss, center));
            }
            map.put(destinationId, List.copyOf(places));
        });
        this.byDestination = Map.copyOf(map);
    }

    @Override
    public List<Place> placesOf(UUID destinationId) {
        return byDestination.getOrDefault(destinationId, List.of());
    }

    private static Coordinates coord(String lat, String lng) {
        return new Coordinates(new BigDecimal(lat), new BigDecimal(lng));
    }

    private static Place place(UUID destinationId, String dd, int ss, Coordinates center) {
        String seq = String.format("%02d", ss);
        UUID id = UUID.fromString("01900000-0000-7000-8000-0000000e" + dd + seq);
        BigDecimal offset = OFFSET_STEP.multiply(BigDecimal.valueOf(ss));
        Coordinates coordinates = new Coordinates(center.lat().add(offset), center.lng().add(offset));
        String suffix = " " + dd + "-" + seq;
        OpeningHours attractionHours = everyDay(LocalTime.of(8, 0), LocalTime.of(17, 0));
        return switch (ss) {
            case 1 -> withDetail(attraction(id, destinationId, suffix, coordinates, attractionHours, duration(45),
                    price(120000L), "4.6", 12850, List.of(Interest.CULTURE_HISTORY, Interest.PHOTOGRAPHY)), dd + seq);
            case 2 -> attraction(id, destinationId, suffix, coordinates,
                    new OpeningHours(DataStatus.UNKNOWN, null, List.of(), null, null), duration(60), price(50000L),
                    "4.2", 830, List.of(Interest.NATURE));
            case 3 -> attraction(id, destinationId, suffix, coordinates, attractionHours, unknownDuration(),
                    price(30000L), "4.0", 410, List.of(Interest.SHOPPING, Interest.FOOD));
            case 4 -> attraction(id, destinationId, suffix, coordinates, attractionHours, duration(90),
                    unknownPrice(PriceUnit.PER_PERSON), "4.4", 2100, List.of(Interest.CULTURE_HISTORY));
            case 5 -> attraction(id, destinationId, suffix, null, attractionHours, duration(60), price(40000L),
                    "3.9", 150, List.of(Interest.ENTERTAINMENT));
            case 6 -> attraction(id, destinationId, suffix, coordinates, closedOnMonday(), duration(120),
                    price(150000L), "4.5", 5600, List.of(Interest.NATURE, Interest.PHOTOGRAPHY));
            case 7 -> lodging(id, destinationId, dd, seq, suffix, coordinates, 600000L, "4.3", 980);
            case 8 -> lodging(id, destinationId, dd, seq, suffix, coordinates, 1200000L, null, null);
            case 9 -> withDiningDetail(dining(id, destinationId, suffix, coordinates, List.of("Món mẫu A", "Món mẫu B"), price(80000L),
                    "4.1", 760, duration(60)));
            case 10 -> dining(id, destinationId, suffix, coordinates, List.of("Món mẫu C"),
                    unknownPrice(PriceUnit.PER_PERSON), "4.7", 3300, duration(45));
            default -> throw new IllegalArgumentException("ss " + ss);
        };
    }

    /** Nơi mẫu duy nhất của mỗi điểm đến có địa chỉ, loại nơi, bài giới thiệu, ảnh ({@code place-api.md} v0.4 §5). */
    private static Place withDetail(Place p, String code) {
        return new Place(p.id(), p.destinationId(), p.type(), p.name(), p.coordinates(), p.interestTags(), p.dishes(),
                p.openingHours(), p.visitDuration(), p.price(), p.rating(), p.ratingCount(), p.providerUrl(),
                p.source(), p.updatedAt(), "Số 1 Đường Mẫu " + code, PlaceCategory.LANDMARK,
                new Introduction("Bài giới thiệu mẫu của địa điểm " + code + ".",
                        "https://example.invalid/places/" + code), null, null,
                List.of(new Photo("https://example.invalid/photos/" + code + ".jpg",
                        "https://example.invalid/photos/" + code + "-320.jpg", 1920, 1280, "Tác giả mẫu",
                        "CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0",
                        "https://example.invalid/photos/" + code)));
    }

    /** Quán mẫu duy nhất của mỗi điểm đến có loại quán, số điện thoại ({@code place-api.md} v0.3 §5). */
    private static Place withDiningDetail(Place p) {
        return new Place(p.id(), p.destinationId(), p.type(), p.name(), p.coordinates(), p.interestTags(), p.dishes(),
                p.openingHours(), p.visitDuration(), p.price(), p.rating(), p.ratingCount(), p.providerUrl(),
                p.source(), p.updatedAt(), null, null, null, DiningCategory.RESTAURANT, "+842412345678");
    }

    private static Place attraction(UUID id, UUID destinationId, String suffix, Coordinates coordinates,
                                    OpeningHours hours, VisitDuration duration, PlacePrice price, String rating,
                                    Integer ratingCount, List<Interest> tags) {
        return new Place(id, destinationId, PlaceType.ATTRACTION, "Điểm tham quan mẫu" + suffix, coordinates, tags,
                null, hours, duration, price, new BigDecimal(rating), ratingCount, null, SOURCE, UPDATED_AT);
    }

    private static Place lodging(UUID id, UUID destinationId, String dd, String seq, String suffix,
                                 Coordinates coordinates, long pricePerNight, String rating, Integer ratingCount) {
        PlacePrice price = new PlacePrice(pricePerNight, DataStatus.KNOWN, PriceUnit.PER_ROOM_NIGHT, true, SOURCE,
                UPDATED_AT);
        return new Place(id, destinationId, PlaceType.LODGING, "Lưu trú mẫu" + suffix, coordinates, List.of(), null,
                everyDay(LocalTime.of(0, 0), LocalTime.of(23, 59)), unknownDuration(), price,
                rating == null ? null : new BigDecimal(rating), ratingCount,
                "https://example.invalid/lodging/" + dd + seq, SOURCE, UPDATED_AT);
    }

    private static Place dining(UUID id, UUID destinationId, String suffix, Coordinates coordinates,
                                List<String> dishes, PlacePrice price, String rating, Integer ratingCount,
                                VisitDuration duration) {
        return new Place(id, destinationId, PlaceType.DINING, "Quán ăn mẫu" + suffix, coordinates,
                List.of(Interest.FOOD), dishes, everyDay(LocalTime.of(6, 0), LocalTime.of(22, 0)), duration, price,
                new BigDecimal(rating), ratingCount, null, SOURCE, UPDATED_AT);
    }

    private static OpeningHours everyDay(LocalTime open, LocalTime close) {
        List<DayHours> weekly = IntStream.rangeClosed(1, 7)
                .mapToObj(d -> new DayHours(d, false, List.of(new Period(open, close))))
                .toList();
        return new OpeningHours(DataStatus.KNOWN, weekly, List.of(), SOURCE, UPDATED_AT);
    }

    private static OpeningHours closedOnMonday() {
        List<DayHours> weekly = IntStream.rangeClosed(1, 7)
                .mapToObj(d -> d == 1
                        ? new DayHours(1, true, List.of())
                        : new DayHours(d, false, List.of(new Period(LocalTime.of(8, 0), LocalTime.of(17, 0)))))
                .toList();
        return new OpeningHours(DataStatus.KNOWN, weekly, List.of(), SOURCE, UPDATED_AT);
    }

    private static VisitDuration duration(int minutes) {
        return new VisitDuration(minutes, DataStatus.KNOWN, MANUAL_SOURCE, DURATION_UPDATED_AT);
    }

    private static VisitDuration unknownDuration() {
        return new VisitDuration(null, DataStatus.UNKNOWN, null, null);
    }

    private static PlacePrice price(long amountVnd) {
        return new PlacePrice(amountVnd, DataStatus.KNOWN, PriceUnit.PER_PERSON, true, SOURCE, UPDATED_AT);
    }

    private static PlacePrice unknownPrice(PriceUnit unit) {
        return new PlacePrice(null, DataStatus.UNKNOWN, unit, true, null, null);
    }
}
