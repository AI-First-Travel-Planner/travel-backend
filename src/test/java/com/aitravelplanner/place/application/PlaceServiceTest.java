package com.aitravelplanner.place.application;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.integrations.places.PlaceSource;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.domain.Destination;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** TASK-008 · FR-T008-3 → FR-T008-5 · {@code place-api.md} §2.1. */
class PlaceServiceTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HOI_AN = UUID.fromString("01900000-0000-7000-8000-000000000003");

    PlaceService service;

    static UUID placeId(String ddss) {
        return UUID.fromString("01900000-0000-7000-8000-0000000e" + ddss);
    }

    @BeforeEach
    void setUp() {
        DestinationService destinations = mock(DestinationService.class);
        when(destinations.all()).thenReturn(List.of(
                new Destination(DA_NANG, "da_nang", "Đà Nẵng", "Asia/Ho_Chi_Minh"),
                new Destination(HOI_AN, "hoi_an", "Hội An", "Asia/Ho_Chi_Minh")));
        service = new PlaceService(new MockPlaceSource(), destinations);
    }

    List<FieldErrorItem> fieldErrors(Runnable call) {
        ApiException e = catchThrowableOfType(ApiException.class, call::run);
        assertThat(e).isNotNull();
        assertThat(e.code()).isEqualTo(ErrorCode.PLACE_QUERY_INVALID);
        @SuppressWarnings("unchecked")
        List<FieldErrorItem> items = (List<FieldErrorItem>) e.details().get(ApiError.DETAIL_FIELD_ERRORS);
        return items;
    }

    @Test
    void normalize_ignoresCaseAndVietnameseMarks() {
        assertThat(PlaceService.normalize("Điểm THAM quan Mẫu")).isEqualTo("diem tham quan mau");
        assertThat(PlaceService.normalize("Quán ăn")).isEqualTo("quan an");
        assertThat(PlaceService.normalize("đĐ")).isEqualTo("dd");
    }

    @Test
    void placesOf_passesSourceData() {
        PlaceSource source = new MockPlaceSource();
        assertThat(service.placesOf(DA_NANG)).isEqualTo(source.placesOf(DA_NANG));
    }

    /** TASK-029 TC-08 — địa điểm đã ẩn: không có trong tìm kiếm, ứng viên, tập hợp lệ cho sửa tay; có khi đọc lịch trình. */
    @Test
    void tc08_retiredPlace_onlyInPlacesById() {
        PlaceSource base = new MockPlaceSource();
        List<Place> all = base.placesOf(DA_NANG);
        Place retired = all.get(0);
        List<Place> active = all.subList(1, all.size());
        PlaceSource source = new PlaceSource() {
            @Override
            public List<Place> placesOf(UUID destinationId) {
                return DA_NANG.equals(destinationId) ? active : List.of();
            }

            @Override
            public List<Place> placesIncludingRetiredOf(UUID destinationId) {
                return DA_NANG.equals(destinationId) ? all : List.of();
            }
        };
        DestinationService destinations = mock(DestinationService.class);
        when(destinations.all()).thenReturn(List.of(new Destination(DA_NANG, "da_nang", "Đà Nẵng", "Asia/Ho_Chi_Minh")));
        PlaceService s = new PlaceService(source, destinations);

        assertThat(s.placesOf(DA_NANG)).doesNotContain(retired);
        assertThat(s.search(DA_NANG.toString(), null, null, "50", null).items()).doesNotContain(retired);
        assertThat(s.activePlacesById(List.of(DA_NANG))).doesNotContainKey(retired.id());
        assertThat(s.placesById(List.of(DA_NANG))).containsEntry(retired.id(), retired);
    }

    @Test
    void search_defaults_allTypes_sortedByRatingCountNullLast() {
        PlaceService.Page page = service.search(HOI_AN.toString(), null, null, null, null);
        assertThat(page.limit()).isEqualTo(20);
        assertThat(page.offset()).isEqualTo(0);
        assertThat(page.total()).isEqualTo(10);
        // lượt: 01=12850, 06=5600, 10=3300, 04=2100, 07=980, 02=830, 09=760, 03=410, 05=150, 08=null
        assertThat(page.items()).extracting(Place::id).containsExactly(
                placeId("0301"), placeId("0306"), placeId("0310"), placeId("0304"), placeId("0307"),
                placeId("0302"), placeId("0309"), placeId("0303"), placeId("0305"), placeId("0308"));
    }

    /** TASK-186 TC-01 — số lượt giảm dần, rồi điểm, rồi id; thiếu thì xếp sau. */
    @Test
    void task186_tc01_order() {
        Place base = new MockPlaceSource().placesOf(HOI_AN).get(0);
        Place sameA = rated(base, "11", "4.0", 500);
        Place sameB = rated(base, "12", "4.0", 500);
        Place sameHigher = rated(base, "13", "4.5", 500);
        Place sameNoRating = rated(base, "14", null, 500);
        Place famous = rated(base, "15", "3.9", 20000);
        Place fewButPerfect = rated(base, "16", "5.0", 3);
        Place noCount = rated(base, "17", "5.0", null);
        Place nothing = rated(base, "18", null, null);
        PlaceSource source = new PlaceSource() {
            @Override
            public List<Place> placesOf(UUID destinationId) {
                return List.of(nothing, noCount, sameB, sameNoRating, fewButPerfect, sameA, famous, sameHigher);
            }
        };
        DestinationService destinations = mock(DestinationService.class);
        when(destinations.all()).thenReturn(List.of(new Destination(HOI_AN, "hoi_an", "Hội An", "Asia/Ho_Chi_Minh")));

        assertThat(new PlaceService(source, destinations).search(HOI_AN.toString(), null, null, null, null).items())
                .containsExactly(famous, sameHigher, sameA, sameB, sameNoRating, fewButPerfect, noCount, nothing);
    }

    private static Place rated(Place p, String seq, String rating, Integer ratingCount) {
        return new Place(placeId("03" + seq), p.destinationId(), p.type(), p.name(), p.coordinates(), p.interestTags(),
                p.dishes(), p.openingHours(), p.visitDuration(), p.price(),
                rating == null ? null : new BigDecimal(rating), ratingCount, p.providerUrl(), p.source(), p.updatedAt());
    }

    /** TASK-186 TC-02 — đọc hết các trang: đủ, không trùng, cùng thứ tự với đọc một lần. */
    @Test
    void task186_tc02_allPages() {
        List<Place> paged = new ArrayList<>();
        for (int offset = 0; offset < 12; offset += 3) {
            paged.addAll(service.search(HOI_AN.toString(), null, null, "3", String.valueOf(offset)).items());
        }
        assertThat(paged).isEqualTo(service.search(HOI_AN.toString(), null, null, null, null).items());
        assertThat(paged).doesNotHaveDuplicates().hasSize(10);
    }

    @Test
    void search_filtersByType() {
        assertThat(service.search(HOI_AN.toString(), "lodging", null, null, null).items())
                .extracting(Place::type).containsOnly(PlaceType.LODGING).hasSize(2);
        assertThat(service.search(HOI_AN.toString(), "attraction", null, null, null).total()).isEqualTo(6);
        assertThat(service.search(HOI_AN.toString(), "dining", null, null, null).total()).isEqualTo(2);
    }

    @Test
    void search_q_partialMatch_caseAndMarkInsensitive() {
        assertThat(service.search(HOI_AN.toString(), null, "DIEM THAM QUAN MAU 03-01", null, null).items())
                .extracting(Place::id).containsExactly(placeId("0301"));
        assertThat(service.search(HOI_AN.toString(), null, "điểm tham quan mẫu 03-01", null, null).items())
                .extracting(Place::id).containsExactly(placeId("0301"));
        assertThat(service.search(HOI_AN.toString(), null, "quan an", null, null).items())
                .extracting(Place::id).containsExactlyInAnyOrder(placeId("0309"), placeId("0310"));
        PlaceService.Page none = service.search(HOI_AN.toString(), null, "zzz", null, null);
        assertThat(none.items()).isEmpty();
        assertThat(none.total()).isZero();
    }

    @Test
    void search_pagination() {
        PlaceService.Page first = service.search(HOI_AN.toString(), null, null, "3", "0");
        PlaceService.Page second = service.search(HOI_AN.toString(), null, null, "3", "3");
        assertThat(first.items()).hasSize(3);
        assertThat(second.items()).hasSize(3);
        assertThat(first.items()).doesNotContainAnyElementsOf(second.items());
        assertThat(first.total()).isEqualTo(10);
        assertThat(second.total()).isEqualTo(10);
        PlaceService.Page beyond = service.search(HOI_AN.toString(), null, null, null, "10");
        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.total()).isEqualTo(10);
    }

    @Test
    void search_unknownDestination_404() {
        for (String id : List.of(UUID.randomUUID().toString(), "abc",
                "01900000-0000-7000-8000-000000000001" /* có trong nguồn mock nhưng không trong danh mục giả */)) {
            ApiException e = catchThrowableOfType(ApiException.class,
                    () -> service.search(id, null, null, null, null));
            assertThat(e.code()).as(id).isEqualTo(ErrorCode.PLACE_DESTINATION_NOT_FOUND);
        }
    }

    @Test
    void search_unknownDestinationWinsOverBadQuery() {
        ApiException e = catchThrowableOfType(ApiException.class,
                () -> service.search("abc", "hotel", "a", "0", "-1"));
        assertThat(e.code()).isEqualTo(ErrorCode.PLACE_DESTINATION_NOT_FOUND);
    }

    @Test
    void search_invalidParams_422_eachField() {
        String hoiAn = HOI_AN.toString();
        assertThat(fieldErrors(() -> service.search(hoiAn, "hotel", null, null, null)))
                .extracting(FieldErrorItem::field).containsExactly("type");
        assertThat(fieldErrors(() -> service.search(hoiAn, null, "a", null, null)))
                .extracting(FieldErrorItem::field).containsExactly("q");
        assertThat(fieldErrors(() -> service.search(hoiAn, null, "x".repeat(101), null, null)))
                .extracting(FieldErrorItem::field).containsExactly("q");
        assertThat(fieldErrors(() -> service.search(hoiAn, null, null, "0", null)))
                .extracting(FieldErrorItem::field).containsExactly("limit");
        assertThat(fieldErrors(() -> service.search(hoiAn, null, null, "51", null)))
                .extracting(FieldErrorItem::field).containsExactly("limit");
        assertThat(fieldErrors(() -> service.search(hoiAn, null, null, "abc", null)))
                .extracting(FieldErrorItem::field).containsExactly("limit");
        assertThat(fieldErrors(() -> service.search(hoiAn, null, null, null, "-1")))
                .extracting(FieldErrorItem::field).containsExactly("offset");
        assertThat(fieldErrors(() -> service.search(hoiAn, null, null, null, "x")))
                .extracting(FieldErrorItem::field).containsExactly("offset");
        assertThat(fieldErrors(() -> service.search(hoiAn, null, "a", "0", null)))
                .extracting(FieldErrorItem::field).containsExactly("q", "limit");
        assertThat(fieldErrors(() -> service.search(hoiAn, null, "a", "0", null)))
                .allSatisfy(f -> {
                    assertThat(f.code()).isEqualTo(ErrorCode.PLACE_QUERY_INVALID.name());
                    assertThat(f.messageVi()).isNotBlank();
                });
    }

    @Test
    void search_qBoundaries_valid() {
        String hoiAn = HOI_AN.toString();
        assertThat(service.search(hoiAn, null, "ab", null, null).total()).isZero();
        assertThat(service.search(hoiAn, null, "x".repeat(100), null, null).total()).isZero();
        assertThat(service.search(hoiAn, null, null, "1", "0").items()).hasSize(1);
        assertThat(service.search(hoiAn, null, null, "50", "0").items()).hasSize(10);
    }
}
