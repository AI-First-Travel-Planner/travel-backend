package com.aitravelplanner.place.persistence;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.integrations.places.PlaceSource;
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
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Bản thật của {@link PlaceSource}: đọc bảng {@code place*} đã nạp bằng lệnh {@code load} (TASK-021, ADR-E04).
 * Bốn câu truy vấn cho một điểm đến, không phụ thuộc số địa điểm. Thiếu ≠ 0: cột {@code NULL} ⇒ {@code null} +
 * {@link DataStatus#UNKNOWN}. {@code PlaceSourceConfig} chọn bản này khi {@code INTEGRATION_PLACES=real}.
 */
public class DbPlaceSource implements PlaceSource {

    private static final int COORDINATE_SCALE = 6;

    /** Tham số cỡ của link ảnh Google: cạnh dài tối đa 1600, và bản cắt giữa cho thẻ. */
    private static final String EXTERNAL_LARGE = "=s1600";
    private static final String EXTERNAL_THUMBNAIL = "=w%1$d-h%1$d-c".formatted(Photo.THUMBNAIL_PX);

    private final PlaceStore store;
    private final Function<UUID, List<PlacePhotoStore.Row>> photosOf;
    private final Function<UUID, List<PlacePhotoStore.ExternalRow>> externalPhotosOf;
    private final UnaryOperator<String> photoUrl;
    private final UnaryOperator<String> thumbnailUrl;

    /** Không có ảnh. */
    public DbPlaceSource(PlaceStore store) {
        this(store, id -> List.of(), id -> List.of(), id -> id, id -> id);
    }

    /**
     * @param photosOf ảnh của một điểm đến, theo địa điểm rồi thứ tự
     * @param externalPhotosOf ảnh ngoài kho của một điểm đến, chỉ dùng cho địa điểm chưa có ảnh ở kho (TASK-180)
     * @param photoUrl     mã ảnh ở kho ⇒ URL ký của bản lớn (không gọi mạng)
     * @param thumbnailUrl như trên, bản thu nhỏ
     */
    public DbPlaceSource(PlaceStore store, Function<UUID, List<PlacePhotoStore.Row>> photosOf,
                         Function<UUID, List<PlacePhotoStore.ExternalRow>> externalPhotosOf,
                         UnaryOperator<String> photoUrl, UnaryOperator<String> thumbnailUrl) {
        this.store = store;
        this.photosOf = photosOf;
        this.externalPhotosOf = externalPhotosOf;
        this.photoUrl = photoUrl;
        this.thumbnailUrl = thumbnailUrl;
    }

    @Override
    public List<Place> placesOf(UUID destinationId) {
        return toPlaces(destinationId, store.placesOf(destinationId));
    }

    @Override
    public List<Place> placesIncludingRetiredOf(UUID destinationId) {
        return toPlaces(destinationId, store.placesIncludingRetiredOf(destinationId));
    }

    /** Tìm trước các điểm đến có nơi cần đọc bằng một câu, để không nạp địa điểm của mọi điểm đến. */
    @Override
    public List<Place> placesIncludingRetired(Collection<UUID> placeIds, Collection<UUID> destinationIds) {
        List<UUID> holding = store.destinationsHolding(placeIds).stream().filter(destinationIds::contains).toList();
        return PlaceSource.super.placesIncludingRetired(placeIds, holding);
    }

    /** Chỉ đọc dòng và giờ mở cửa của các nơi cần tìm, không nạp mọi địa điểm của điểm đến (BUG-017). */
    @Override
    public List<Place> activePlaces(Collection<UUID> placeIds, Collection<UUID> destinationIds) {
        List<PlaceStore.StoredPlace> rows = store.activeByIds(placeIds).stream()
                .filter(r -> destinationIds.contains(r.destinationId())).toList();
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<UUID> found = rows.stream().map(PlaceStore.StoredPlace::id).collect(Collectors.toSet());
        List<UUID> holding = rows.stream().map(PlaceStore.StoredPlace::destinationId).distinct().toList();
        return toPlaces(rows, store.periodsOfPlaces(found), store.closedDatesOfPlaces(found),
                holding.stream().flatMap(d -> photosOf.apply(d).stream())
                        .filter(f -> found.contains(f.placeId())).toList(),
                holding.stream().flatMap(d -> externalPhotosOf.apply(d).stream())
                        .filter(f -> found.contains(f.placeId())).toList());
    }

    private List<Place> toPlaces(UUID destinationId, List<PlaceStore.StoredPlace> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        return toPlaces(rows, store.periodsOf(destinationId), store.closedDatesOf(destinationId),
                photosOf.apply(destinationId), externalPhotosOf.apply(destinationId));
    }

    private List<Place> toPlaces(List<PlaceStore.StoredPlace> rows, List<PlaceStore.Period> periodRows,
                                 List<PlaceStore.ClosedDate> closedRows, List<PlacePhotoStore.Row> photoRows,
                                 List<PlacePhotoStore.ExternalRow> externalRows) {
        Map<UUID, List<PlaceStore.Period>> periods = new HashMap<>();
        periodRows.forEach(p -> periods.computeIfAbsent(p.placeId(), k -> new ArrayList<>()).add(p));
        Map<UUID, List<LocalDate>> closed = new HashMap<>();
        closedRows.forEach(c -> closed.computeIfAbsent(c.placeId(), k -> new ArrayList<>()).add(c.closedOn()));

        Map<UUID, List<Photo>> photos = new HashMap<>();
        photoRows.forEach(f -> photos.computeIfAbsent(f.placeId(), k -> new ArrayList<>())
                .add(new Photo(photoUrl.apply(f.publicId()), thumbnailUrl.apply(f.publicId()), f.width(), f.height(),
                        f.author(), f.license(), f.licenseUrl(), f.sourceUrl())));
        externalRows.forEach(f -> photos.computeIfAbsent(f.placeId(), k -> List.of(
                new Photo(f.url() + EXTERNAL_LARGE, f.url() + EXTERNAL_THUMBNAIL, f.width(), f.height(), f.source(),
                        null, null, f.sourceUrl()))));

        List<Place> out = new ArrayList<>(rows.size());
        for (PlaceStore.StoredPlace r : rows) {
            out.add(toPlace(r, periods.getOrDefault(r.id(), List.of()), closed.getOrDefault(r.id(), List.of()),
                    List.copyOf(photos.getOrDefault(r.id(), List.of()))));
        }
        return List.copyOf(out);
    }

    static Place toPlace(PlaceStore.StoredPlace r, List<PlaceStore.Period> periods, List<LocalDate> closedDates,
                         List<Photo> photos) {
        PlaceType type = PlaceType.parse(r.type())
                .orElseThrow(() -> new IllegalStateException("unknown place type in db: " + r.type()));
        Coordinates coordinates = r.lat() == null || r.lng() == null ? null
                : new Coordinates(scale(r.lat()), scale(r.lng()));
        List<Interest> tags = r.interestTags().stream().map(t -> Interest.parse(t)
                .orElseThrow(() -> new IllegalStateException("unknown interest tag in db: " + t))).toList();
        List<String> dishes = type == PlaceType.DINING ? r.dishes() : null;

        VisitDuration visit = r.visitMinutes() == null
                ? new VisitDuration(null, DataStatus.UNKNOWN, null, null)
                : new VisitDuration(r.visitMinutes(), DataStatus.KNOWN, r.visitSource(), r.visitUpdatedAt());
        PriceUnit unit = "per_room_night".equals(r.priceUnit()) ? PriceUnit.PER_ROOM_NIGHT : PriceUnit.PER_PERSON;
        PlacePrice price = r.priceAmountVnd() == null
                ? new PlacePrice(null, DataStatus.UNKNOWN, unit, true, null, null)
                : new PlacePrice(r.priceAmountVnd(), DataStatus.KNOWN, unit, true, r.priceSource(), r.priceUpdatedAt());

        PlaceCategory category = r.category() == null ? null : PlaceCategory.parse(r.category())
                .orElseThrow(() -> new IllegalStateException("unknown place category in db: " + r.category()));
        Introduction introduction = r.introductionText() == null ? null
                : new Introduction(r.introductionText(), r.introductionSourceUrl());

        DiningCategory diningCategory = r.diningCategory() == null ? null : DiningCategory.parse(r.diningCategory())
                .orElseThrow(() -> new IllegalStateException("unknown dining category in db: " + r.diningCategory()));

        return new Place(r.id(), r.destinationId(), type, r.name(), coordinates, tags, dishes,
                openingHours(r, periods, closedDates), visit, price, r.rating(), r.ratingCount(), r.providerUrl(),
                r.source(), r.sourceUpdatedAt(), r.address(), category, introduction, diningCategory,
                r.phone(), photos);
    }

    private static OpeningHours openingHours(PlaceStore.StoredPlace r, List<PlaceStore.Period> periods,
                                             List<LocalDate> closedDates) {
        List<LocalDate> dates = closedDates.stream().sorted().toList();
        if (!"known".equals(r.openingHoursStatus())) {
            return new OpeningHours(DataStatus.UNKNOWN, null, dates, null, null);
        }
        List<DayHours> weekly = new ArrayList<>(7);
        for (int day = 1; day <= 7; day++) {
            final int d = day;
            List<PlaceStore.Period> ofDay = periods.stream().filter(p -> p.dayOfWeek() == d).toList();
            boolean isClosed = ofDay.isEmpty() || ofDay.stream().anyMatch(PlaceStore.Period::closed);
            List<Period> ps = isClosed ? List.of() : ofDay.stream()
                    .sorted(Comparator.comparing(PlaceStore.Period::open))
                    .map(p -> new Period(p.open(), p.close())).toList();
            weekly.add(new DayHours(day, isClosed, ps));
        }
        return new OpeningHours(DataStatus.KNOWN, List.copyOf(weekly), dates, r.openingHoursSource(),
                r.openingHoursUpdatedAt());
    }

    private static BigDecimal scale(double value) {
        return BigDecimal.valueOf(value).setScale(COORDINATE_SCALE, RoundingMode.HALF_UP).stripTrailingZeros();
    }
}
