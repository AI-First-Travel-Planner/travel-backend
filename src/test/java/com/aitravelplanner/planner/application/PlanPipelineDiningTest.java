package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.costing.domain.CostEstimate.CostCategory;
import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.Coordinates;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.DayHours;
import com.aitravelplanner.place.domain.Place.OpeningHours;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.Place.PlacePrice;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.trip.application.DestinationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * TASK-043 §10 TC-10 → TC-12, TASK-080 — quán trưa, tối, cà phê theo từng phương án, tiền ăn theo bữa. Chuyến 1 ngày Đà
 * Nẵng thứ Ba, 2 người. Khu tây: điểm tham quan …01, …05 (cùng chỗ), …04; khu bắc: …06, …02 (cách khoảng 11 km).
 */
class PlanPipelineDiningTest {

    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    static final PlanningInput ONE_DAY = input(9_000_000L, 1, DA_NANG);
    static final Map<String, Coordinates> SIGHTS = Map.of(
            "0201", coord(16.000, 108.200), "0204", coord(16.000, 108.205),
            "0206", coord(16.100, 108.200), "0202", coord(16.100, 108.205),
            "0205", coord(16.000, 108.200));

    static Coordinates coord(double lat, double lng) {
        return new Coordinates(BigDecimal.valueOf(lat), BigDecimal.valueOf(lng));
    }

    static Coordinates near(String sight, int metersNorth) {
        Coordinates c = SIGHTS.get(sight);
        return coord(c.lat().doubleValue() + metersNorth / 111_195.0, c.lng().doubleValue());
    }

    static PlacePrice price(Long vnd) {
        return vnd == null ? new PlacePrice(null, DataStatus.UNKNOWN, PriceUnit.PER_PERSON, true, null, null)
                : new PlacePrice(vnd, DataStatus.KNOWN, PriceUnit.PER_PERSON, true, "test", Instant.EPOCH);
    }

    static Place dining(String ddss, String name, Coordinates at, Long vnd, OpeningHours hours) {
        return new Place(place(ddss), DA_NANG, PlaceType.DINING, name, at, List.of(Interest.FOOD), null,
                hours == null ? new OpeningHours(DataStatus.UNKNOWN, null, List.of(), null, null) : hours,
                new Place.VisitDuration(null, DataStatus.UNKNOWN, null, null), price(vnd), null, null, null, "test", Instant.EPOCH);
    }

    /** Mở 07:00–21:00, thứ Ba đóng cả ngày. */
    static OpeningHours closedTuesday() {
        return new OpeningHours(DataStatus.KNOWN, IntStream.rangeClosed(1, 7)
                .mapToObj(d -> d == 2 ? new DayHours(d, true, List.of())
                        : new DayHours(d, false, List.of(new Place.Period(LocalTime.of(7, 0), LocalTime.of(21, 0)))))
                .toList(), List.of(), "test", Instant.EPOCH);
    }

    /** Điểm tham quan, lưu trú của dữ liệu mẫu (toạ độ điểm tham quan theo {@link #SIGHTS}) + quán ăn của từng test. */
    static PlaceService places(Place... dining) {
        List<Place> all = new ArrayList<>();
        for (Place p : new MockPlaceSource().placesOf(DA_NANG)) {
            if (p.type() == PlaceType.DINING) {
                continue;
            }
            Coordinates at = SIGHTS.get(p.id().toString().substring(32));
            all.add(at == null ? p : new Place(p.id(), p.destinationId(), p.type(), p.name(), at, p.interestTags(),
                    p.dishes(), p.openingHours(), p.visitDuration(), p.price(), p.rating(), p.ratingCount(),
                    p.providerUrl(), p.source(), p.updatedAt()));
        }
        all.addAll(Arrays.asList(dining));
        return new PlaceService(d -> DA_NANG.equals(d) ? List.copyOf(all) : List.of(), mock(DestinationService.class));
    }

    static List<UUID> of(String... ddss) {
        return Arrays.stream(ddss).map(PipelineFixtures::place).toList();
    }

    static OptionChoice option(List<UUID> morning, List<UUID> afternoon, List<UUID> extra) {
        return new OptionChoice(List.of(new DayChoice(1, morning, afternoon, List.of(), extra)));
    }

    static PipelineResult run(PlaceService places, OptionChoice... options) {
        return run(ONE_DAY, places, options);
    }

    static PipelineResult run(PlanningInput input, PlaceService places, OptionChoice... options) {
        return new PlanPipeline(places, req -> new PlannerResponse(List.of(options)), 15).run(input, s -> { },
                ids());
    }

    static GeneratedOption startingWith(PipelineResult r, String ddss) {
        return r.options().stream()
                .filter(o -> o.plan().days().get(0).activities().get(0).place().id().equals(place(ddss)))
                .findFirst().orElseThrow();
    }

    static List<String> dining(GeneratedOption o) {
        return o.stayChoices().diningByDay().get(0).stream()
                .map(c -> c.meal().value().charAt(0) + ":" + c.place().name() + (c.selected() ? "*" : "")).toList();
    }

    static CostEstimate.CategoryCost diningCost(GeneratedOption o) {
        return o.costEstimate().categories().stream().filter(c -> c.category() == CostCategory.DINING).findFirst()
                .orElseThrow();
    }

    /** Bản chụp phương án như lúc lưu (TASK-015), lấy {@code diningOptions} ngày 1. */
    static JsonNode snapshotDining(GeneratedOption o, PlaceService places) throws Exception {
        Map<UUID, Place> byId = new HashMap<>();
        places.placesOf(DA_NANG).forEach(p -> byId.put(p.id(), p));
        return JSON.readTree(new PlanOptionSnapshotFactory(JSON).toJson(o, ONE_DAY, byId))
                .path("days").get(0).path("diningOptions");
    }

    static final Place WEST_1 = dining("0291", "Quán Tây 1", near("0201", 200), 50_000L, null);
    static final Place WEST_2 = dining("0292", "Quán Tây 2", near("0204", 300), null, null);
    static final Place NORTH_1 = dining("0293", "Quán Bắc 1", near("0206", 200), 100_000L, null);
    static final Place NORTH_2 = dining("0294", "Quán Bắc 2", near("0202", 300), null, null);

    @Test
    void tc10_tc11_optionsInDifferentAreas_diningAndCostPerOption_lodgingShared() {
        PlaceService places = places(WEST_1, WEST_2, NORTH_1, NORTH_2);

        PipelineResult r = run(places, option(of("0201", "0205"), of("0204"), List.of()),
                option(of("0206"), of("0202"), List.of()));

        GeneratedOption west = startingWith(r, "0201");
        GeneratedOption north = startingWith(r, "0206");
        // TASK-080: trưa gần hoạt động trước và sau giờ trưa (…05, …04), tối gần hoạt động cuối ngày (…04).
        assertThat(dining(west)).startsWith("l:Quán Tây 1*", "l:Quán Bắc 1", "d:Quán Tây 2*");
        assertThat(dining(north)).startsWith("l:Quán Bắc 1*", "l:Quán Tây 1", "d:Quán Bắc 2*");
        assertThat(west.stayChoices().lodging()).isEqualTo(north.stayChoices().lodging());
        // Tối thiếu giá: 2 người × (trưa 50.000 + sáng 50.000); 2 × (100.000 + 100.000) — partial.
        assertThat(diningCost(west).amountVnd()).isEqualTo(200_000L);
        assertThat(diningCost(north).amountVnd()).isEqualTo(400_000L);
        assertThat(diningCost(west).status().value()).isEqualTo("partial");
    }

    @Test
    void tc11b_onlyCafeOpen_shownFirst_costUsesFirstRestaurant() throws Exception {
        PlaceService places = places(dining("0291", "Cà phê K1", near("0201", 100), 40_000L, null),
                dining("0292", "Quán A1", near("0201", 200), 100_000L, closedTuesday()),
                dining("0293", "Quán A2", near("0201", 300), null, closedTuesday()));

        GeneratedOption o = run(places, option(of("0201"), of("0204"), List.of())).options().get(0);

        // TASK-080: quán đóng bữa vẫn được dùng khi không còn quán ăn khác; cà phê ở chỗ riêng.
        assertThat(dining(o)).containsExactly("l:Quán A1*", "d:Quán A2*", "c:Cà phê K1*");
        // 2 người × (trưa 100.000 + sáng 100.000), tối thiếu giá; không cộng cà phê.
        assertThat(diningCost(o).amountVnd()).isEqualTo(400_000L);
        JsonNode snap = snapshotDining(o, places);
        assertThat(snap).hasSize(3);
        assertThat(snap).extracting(c -> c.path("meal").asText()).containsExactly("lunch", "dinner", "cafe");
        assertThat(snap).extracting(c -> c.path("rank").asInt()).containsExactly(1, 1, 1);
        assertThat(snap).extracting(c -> c.path("isSelected").asBoolean()).containsExactly(true, true, true);
        assertThat(snap).extracting(c -> c.path("isUsedForCost").asBoolean()).containsExactly(true, true, false);
    }

    @Test
    void tc11c_onlyCafes_costUnknown_noneUsedForCost() throws Exception {
        PlaceService places = places(dining("0291", "Cà phê K1", near("0201", 100), 40_000L, null),
                dining("0292", "Coffee K2", near("0201", 200), null, null),
                dining("0293", "Cafe K3", near("0201", 300), null, null));

        GeneratedOption o = run(places, option(of("0201"), of("0204"), List.of())).options().get(0);

        assertThat(dining(o)).containsExactly("c:Cà phê K1*", "c:Coffee K2*", "c:Cafe K3");
        assertThat(diningCost(o).amountVnd()).isNull();
        assertThat(diningCost(o).status().value()).isEqualTo("unknown");
        assertThat(snapshotDining(o, places)).allSatisfy(c -> assertThat(c.path("isUsedForCost").asBoolean())
                .isFalse());
    }

    @Test
    void tc12_insertedPlace_countsForDistance() {
        // Không chèn: quán gần nhất là Quán Tây 1 (200 m từ …01). Chèn …02 vào khoảng trống ⇒ Quán Bắc 2 cách 50 m.
        PlaceService places = places(WEST_1, dining("0294", "Quán Bắc 2", near("0202", 50), null, null));

        GeneratedOption o = run(places, option(of("0201"), of("0204"), of("0202"))).options().get(0);

        assertThat(o.plan().days().get(0).activities()).extracting(a -> a.place().id()).contains(place("0202"));
        // …02 chèn lúc 09:00–10:00, ngay trước giờ trưa. TASK-141: cả hai quán trong 3 km ⇒ quán có giá (Quán Tây 1) trước.
        assertThat(dining(o)).containsExactly("l:Quán Tây 1*", "d:Quán Bắc 2*");
    }

    /** TASK-141 TC-18: hai quán cùng chưa có giá ⇒ khoảng cách quyết định, tính cả địa điểm chèn thêm …02. */
    @Test
    void task141_tc18_insertedPlace_changesNearestRestaurant() {
        PlaceService places = places(dining("0291", "Quán Tây 1", near("0201", 200), null, null),
                dining("0294", "Quán Bắc 2", near("0202", 50), null, null));

        GeneratedOption without = run(places, option(of("0201"), of("0204"), List.of())).options().get(0);
        GeneratedOption with = run(places, option(of("0201"), of("0204"), of("0202"))).options().get(0);

        assertThat(without.plan().days().get(0).activities()).extracting(a -> a.place().id())
                .doesNotContain(place("0202"));
        assertThat(dining(without)).containsExactly("l:Quán Tây 1*", "d:Quán Bắc 2*");
        assertThat(with.plan().days().get(0).activities()).extracting(a -> a.place().id()).contains(place("0202"));
        assertThat(dining(with)).containsExactly("l:Quán Bắc 2*", "d:Quán Tây 1*");
    }

    /** TASK-159 TC-10, TC-11: ngân sách thấp ⇒ quán vừa mức trần trước dù xa hơn; hạng, nhịp không đổi. TASK-160: điểm vé đắt …01 đổi sang …05. */
    @Test
    void task159_tc10_tc11_lowBudget_prefersMealWithinCap() {
        PlaceService places = places(dining("0291", "Quán Đắt", near("0201", 100), 300_000L, null),
                dining("0292", "Quán Rẻ", near("0201", 900), 60_000L, null));
        OptionChoice choice = option(of("0201"), of("0204"), List.of());
        // 2 người, 1 ngày: trần = ngân sách × 40% ÷ 6.
        PipelineResult low = run(input(900_000L, 1, DA_NANG), places, choice);
        PipelineResult again = run(input(900_000L, 1, DA_NANG), places, choice);
        PipelineResult high = run(input(9_000_000L, 1, DA_NANG), places, choice);

        assertThat(dining(low.options().get(0))).containsExactly("l:Quán Rẻ*", "d:Quán Đắt*");
        assertThat(dining(high.options().get(0))).containsExactly("l:Quán Đắt*", "d:Quán Rẻ*");
        assertThat(low.options()).extracting(GeneratedOption::rank)
                .isEqualTo(high.options().stream().map(GeneratedOption::rank).toList());
        assertThat(low.options()).extracting(GeneratedOption::pace)
                .isEqualTo(high.options().stream().map(GeneratedOption::pace).toList());
        assertThat(low.options()).extracting(o -> activityIds(o)).containsExactly(of("0205", "0204"));
        assertThat(high.options()).extracting(o -> activityIds(o)).containsExactly(of("0201", "0204"));
        assertThat(again.options()).extracting(PlanPipelineDiningTest::dining)
                .isEqualTo(low.options().stream().map(PlanPipelineDiningTest::dining).toList());
    }

    static List<UUID> activityIds(GeneratedOption o) {
        return o.plan().days().stream().flatMap(d -> d.activities().stream()).map(a -> a.place().id()).toList();
    }
}
