package com.aitravelplanner.tour;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.place.application.PlacePhotoQueries;
import com.aitravelplanner.place.domain.Place.Photo;
import com.aitravelplanner.tour.api.dto.TourResponses;
import com.aitravelplanner.tour.application.TourService;
import com.aitravelplanner.tour.domain.Tour;
import com.aitravelplanner.tour.persistence.TourStore;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Destination;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** TASK-218 · {@code tour-api.md} v0.1 §2, §3. */
class TourServiceTest {

    static final UUID DA_LAT = UUID.fromString("01900000-0000-7000-8000-000000000004");
    static final AccountRef ME = new AccountRef(UUID.randomUUID());
    static final String TRIP = UUID.randomUUID().toString();

    final TourStore store = mock(TourStore.class);
    final PlacePhotoQueries photos = mock(PlacePhotoQueries.class);
    final TripService trips = mock(TripService.class);
    TourService service;

    static Tour tour(String name, Long price, Integer minutes, String... refs) {
        return new Tour(UUID.randomUUID(), DA_LAT, name, "Nhà cung cấp mẫu", null, price, minutes, List.of("Xe"),
                List.of(), List.of(refs), true, "dữ liệu mẫu", Instant.EPOCH);
    }

    static Photo photo(String name) {
        return new Photo("https://x/" + name, "https://x/t/" + name, 1600, 900, "A", null, null, null);
    }

    @BeforeEach
    void setUp() {
        DestinationService destinations = mock(DestinationService.class);
        when(destinations.all()).thenReturn(List.of(new Destination(DA_LAT, "da_lat", "Đà Lạt", "Asia/Ho_Chi_Minh")));
        service = new TourService(store, photos, destinations, trips);
    }

    static ApiException thrown(Runnable call) {
        ApiException e = catchThrowableOfType(ApiException.class, call::run);
        assertThat(e).isNotNull();
        return e;
    }

    @Test
    void list_filtersByNameWithoutMarks_andPages() {
        when(store.ofDestination(DA_LAT)).thenReturn(List.of(tour("Thác Datanla", 1L, 1), tour("Hồ Tuyền Lâm", 1L, 1),
                tour("Thác Voi", 1L, 1)));

        TourService.Page page = service.list(DA_LAT.toString(), "THAC", "1", "1");

        assertThat(page.total()).isEqualTo(2);
        assertThat(page.items()).extracting(l -> l.tour().name()).containsExactly("Thác Voi");
        assertThat(service.list(DA_LAT.toString(), null, null, "9").items()).isEmpty();
    }

    @Test
    void list_reportsEveryInvalidParameter() {
        ApiException e = thrown(() -> service.list("x", "  ", "51", "-1"));

        assertThat(e.code()).isEqualTo(ErrorCode.TOUR_QUERY_INVALID);
        @SuppressWarnings("unchecked")
        List<FieldErrorItem> items = (List<FieldErrorItem>) e.details().get(ApiError.DETAIL_FIELD_ERRORS);
        assertThat(items).extracting(FieldErrorItem::field).containsExactly("destinationId", "q", "limit", "offset");
    }

    @Test
    void list_unknownDestination() {
        assertThat(thrown(() -> service.list(UUID.randomUUID().toString(), null, null, null)).code())
                .isEqualTo(ErrorCode.TRIP_DESTINATION_NOT_FOUND);
    }

    @Test
    void photos_firstOfEachPlace_atMostFive_skipsPlacesWithoutPhoto() {
        String[] refs = IntStream.range(0, 7).mapToObj(i -> "r" + i).toArray(String[]::new);
        when(store.ofDestination(DA_LAT)).thenReturn(List.of(tour("Tour", 1L, 1, refs)));
        when(photos.bySourceRef(any())).thenReturn(Map.of("r1", List.of(photo("1"), photo("1b")),
                "r2", List.of(photo("2")), "r3", List.of(photo("3")), "r4", List.of(photo("4")),
                "r5", List.of(photo("5")), "r6", List.of(photo("6"))));

        TourService.Listed listed = service.list(DA_LAT.toString(), null, null, null).items().getFirst();

        assertThat(listed.photos()).extracting(Photo::url)
                .containsExactly("https://x/1", "https://x/2", "https://x/3", "https://x/4", "https://x/5");
        assertThat(TourResponses.Summary.from(listed).coverImage().url()).isEqualTo("https://x/t/1");
    }

    /** Thiếu ≠ 0. */
    @Test
    void unknownPriceAndDuration_areNull() {
        TourResponses.Summary s = TourResponses.Summary.from(new TourService.Listed(tour("T", null, null), List.of()));

        assertThat(s.price().amountVnd()).isNull();
        assertThat(s.price().status()).isEqualTo("unknown");
        assertThat(s.duration().minutes()).isNull();
        assertThat(s.duration().status()).isEqualTo("unknown");
        assertThat(s.coverImage()).isNull();
    }

    @Test
    void detail_isInItinerary_onlyWhenAskedForATrip() {
        Tour tour = tour("T", 390_000L, 240);
        when(store.find(tour.id())).thenReturn(Optional.of(tour));

        assertThat(service.detail(ME, tour.id().toString(), null).inItinerary()).isNull();
        assertThat(service.detail(ME, tour.id().toString(), TRIP).inItinerary()).isFalse();
    }

    @Test
    void detail_othersTrip_isTripNotFound() {
        Tour tour = tour("T", 390_000L, 240);
        when(store.find(tour.id())).thenReturn(Optional.of(tour));
        when(trips.get(ME, TRIP)).thenThrow(new ApiException(ErrorCode.TRIP_NOT_FOUND));

        assertThat(thrown(() -> service.detail(ME, tour.id().toString(), TRIP)).code())
                .isEqualTo(ErrorCode.TRIP_NOT_FOUND);
    }

    @Test
    void detail_unknownOrMalformedId() {
        assertThat(thrown(() -> service.detail(ME, "abc", null)).code()).isEqualTo(ErrorCode.TOUR_NOT_FOUND);
        assertThat(thrown(() -> service.detail(ME, UUID.randomUUID().toString(), null)).code())
                .isEqualTo(ErrorCode.TOUR_NOT_FOUND);
    }
}
