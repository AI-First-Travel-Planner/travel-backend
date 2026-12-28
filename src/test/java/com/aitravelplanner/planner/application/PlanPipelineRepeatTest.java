package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteProvider;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.routing.application.RoutingFakes;
import com.aitravelplanner.trip.application.DestinationService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeServicePlus;
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static com.aitravelplanner.planner.application.PlanPipelineGapTest.of;
import static com.aitravelplanner.planner.application.PlanPipelineGapTest.run;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * BUG-012 — AI chọn lại địa điểm đã có ở ngày trước: bỏ lần lặp, thay bằng địa điểm dự phòng nếu vừa, và không làm mất
 * phương án nào. TASK-144: hết địa điểm dự phòng thì lấy trong danh mục, kể cả khi bù từ danh mục tắt. Chuyến 2 ngày
 * Đà Nẵng; 01 45 phút, 02 và 05 60 phút, 04 90 phút, 06 120 phút (đóng cửa 17:00).
 */
class PlanPipelineRepeatTest {

    static final PlanningInput TWO_DAYS = input(9_000_000L, 2, DA_NANG);

    static DayChoice day(int index, List<UUID> morning, List<UUID> afternoon, List<UUID> evening, List<UUID> extra) {
        return new DayChoice(index, morning, afternoon, evening, extra);
    }

    static OptionChoice option(DayChoice... days) {
        return new OptionChoice(List.of(days));
    }

    static List<String> acts(GeneratedOption o, int dayIndex) {
        return o.plan().days().get(dayIndex - 1).activities().stream()
                .map(a -> a.place().id().toString().substring(32) + " " + a.startTime() + "-" + a.endTime()).toList();
    }

    /** Danh mục Đà Nẵng chỉ còn các địa điểm này, để hết nơi thay. */
    static PlaceService catalogOnly(String... ddss) {
        PlaceService all = placeService();
        return new PlaceService(d -> all.placesOf(d).stream().filter(p -> of(ddss).contains(p.id())).toList(),
                mock(DestinationService.class));
    }

    @Test
    void repeatOnLaterDay_replacedByExtraInSameSlot() {
        PipelineResult r = run(TWO_DAYS, option(
                day(1, of("0201", "0202"), of("0204"), of(), of()),
                day(2, of("0201"), of("0205"), of(), of("0206"))));

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(acts(o, 1)).containsExactly("0201 08:00-08:45", "0202 09:00-10:00", "0204 12:00-13:30");
            assertThat(acts(o, 2)).containsExactly("0206 08:00-10:00", "0205 12:00-13:00");
            assertThat(new PlanValidator().validate(TWO_DAYS.toFrame(), o.plan()).violations()).isEmpty();
        });
    }

    @Test
    void repeatOnLaterDay_noExtra_replacedFromCatalog_droppedWhenNoneLeft() {
        OptionChoice option = option(
                day(1, of("0201", "0202"), of("0204"), of(), of()),
                day(2, of("0201"), of("0205"), of(), of()));

        assertThat(run(TWO_DAYS, option).options()).singleElement()
                .satisfies(o -> assertThat(acts(o, 2)).containsExactly("0206 08:00-10:00", "0205 12:00-13:00"));
        assertThat(run(catalogOnly("0201", "0202", "0204", "0205"), TWO_DAYS, option).options()).singleElement()
                .satisfies(o -> assertThat(acts(o, 2)).containsExactly("0205 12:00-13:00"));
    }

    @Test
    void repeatIsOnlyActivityOfDay_noExtra_replacedFromCatalog_keptWhenNoneLeft() {
        OptionChoice option = option(
                day(1, of("0201", "0202"), of("0204"), of(), of()),
                day(2, of("0201"), of(), of(), of()));

        assertThat(run(TWO_DAYS, option).options()).singleElement()
                .satisfies(o -> assertThat(acts(o, 2)).containsExactly("0206 08:00-10:00"));
        assertThat(run(catalogOnly("0201", "0202"), TWO_DAYS, option).options()).singleElement()
                .satisfies(o -> assertThat(acts(o, 2)).containsExactly("0201 08:00-08:45"));
    }

    @Test
    void droppingWouldEqualAnotherOption_replacedFromCatalog_keptWhenNoneLeft_bothOptionsSurvive() {
        OptionChoice[] options = {
                option(day(1, of("0201", "0202", "0205"), of(), of(), of()),
                        day(2, of("0202"), of("0204"), of(), of())),
                option(day(1, of("0201", "0202", "0205"), of(), of(), of()), day(2, of(), of("0204"), of(), of()))};

        assertThat(run(TWO_DAYS, options).options()).hasSize(2)
                .anySatisfy(o -> assertThat(acts(o, 2)).containsExactly("0206 08:00-10:00", "0204 12:00-13:30"))
                .anySatisfy(o -> assertThat(acts(o, 2)).containsExactly("0204 12:00-13:30"));
        assertThat(run(catalogOnly("0201", "0202", "0204", "0205"), TWO_DAYS, options).options()).hasSize(2)
                .anySatisfy(o -> assertThat(acts(o, 2)).containsExactly("0202 08:00-09:00", "0204 12:00-13:30"));
    }

    @Test
    void firstChoiceCouldNotBeScheduled_laterDayKeepsPlace() {
        // 06 đóng cửa 17:00 nên không xếp được buổi tối ngày 1 ⇒ ngày 2 không phải lặp.
        PipelineResult r = run(TWO_DAYS, option(
                day(1, of("0201"), of(), of("0206"), of()),
                day(2, of("0206"), of("0204"), of(), of())));

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(acts(o, 1)).containsExactly("0201 08:00-08:45");
            assertThat(acts(o, 2)).containsExactly("0206 08:00-10:00", "0204 12:00-13:30");
        });
    }

    @Test
    void samePlaceTwiceInOneDay_secondReplacedFromCatalog_droppedWhenNoneLeft() {
        OptionChoice option = option(
                day(1, of("0201", "0202"), of("0201"), of(), of()),
                day(2, of("0205"), of("0204"), of(), of()));

        assertThat(run(TWO_DAYS, option).options()).singleElement().satisfies(o -> assertThat(acts(o, 1))
                .containsExactly("0201 08:00-08:45", "0202 09:00-10:00", "0206 12:00-14:00"));
        assertThat(run(catalogOnly("0201", "0202", "0204", "0205"), TWO_DAYS, option).options()).singleElement()
                .satisfies(o -> assertThat(acts(o, 1)).containsExactly("0201 08:00-08:45", "0202 09:00-10:00"));
    }

    @Test
    void extraMakesOptionsTooSimilar_notUsedAsReplacement() {
        // {01, 02, 04} nằm trọn trong {01, 02, 04, 05, 06}; thêm 05 thì dùng lại nhiều hơn nữa. 11 địa điểm: đủ để làm
        // khác cho 2 ngày (TASK-139 §6.2).
        // TASK-144: 05 bị loại nên nơi lặp 01 lấy 11 trong danh mục; {01, 02, 11, 04} vẫn chung 3 nơi với phương án kia
        // nên 04 thay bằng 12.
        PipelineResult r = run(placeServicePlus(6), TWO_DAYS,
                option(day(1, of("0201", "0202"), of(), of(), of()), day(2, of("0201"), of("0204"), of(), of("0205"))),
                option(day(1, of("0205", "0202", "0206"), of(), of(), of()),
                        day(2, of("0201"), of("0204"), of(), of())));

        assertThat(r.options()).hasSize(2);
        assertThat(r.options()).filteredOn(o -> acts(o, 1).contains("0201 08:00-08:45")).singleElement()
                .satisfies(o -> assertThat(acts(o, 2)).containsExactly("0211 08:00-09:00", "0212 12:00-13:00"));
    }

    /** TASK-139 TC-12 · AC-T139-6: {01, 02, 04} và {02, 05, 11}; thay bằng 05 ⇒ chung 2 trong 3 địa điểm. */
    @Test
    void task139_tc12_firstReplacementWouldReuseMoreThanHalf_nextUsed_unlessNotEnoughPlaces() {
        OptionChoice[] options = {
                option(day(1, of("0201", "0202"), of(), of(), of()),
                        day(2, of("0201"), of("0204"), of(), of("0205", "0206"))),
                option(day(1, of("0205", "0202"), of(), of(), of()), day(2, of("0211"), of(), of(), of()))};

        assertThat(run(placeServicePlus(6), TWO_DAYS, options).options())
                .filteredOn(o -> acts(o, 1).contains("0201 08:00-08:45")).singleElement()
                .satisfies(o -> assertThat(acts(o, 2)).containsExactly("0206 08:00-10:00", "0204 12:00-13:30"));
        // 10 địa điểm < 11
        assertThat(run(placeServicePlus(5), TWO_DAYS, options).options())
                .filteredOn(o -> acts(o, 1).contains("0201 08:00-08:45")).singleElement()
                .satisfies(o -> assertThat(acts(o, 2)).containsExactly("0205 08:00-09:00", "0204 12:00-13:30"));
    }

    @Test
    void retainedActivityUntouched_repeatReplacedFromCatalog_droppedWhenNoneLeft() {
        PlanningInput in = TWO_DAYS.withRetained(List.of(retained(2, "0205", "15:00", "16:00", true, false)));
        OptionChoice option = option(
                day(1, of("0201"), of("0204"), of(), of()),
                day(2, of("0201"), of(), of(), of()));

        assertThat(run(in, option).options()).singleElement().satisfies(o -> {
            assertThat(acts(o, 2)).containsExactly("0202 08:00-09:00", "0205 15:00-16:00");
            assertThat(o.plan().days().get(1).activities()).extracting(Activity::pinned).containsExactly(false, true);
        });
        assertThat(run(catalogOnly("0201", "0204", "0205"), in, option).options()).singleElement().satisfies(o -> {
            assertThat(acts(o, 2)).containsExactly("0205 15:00-16:00");
            assertThat(o.plan().days().get(1).activities()).allMatch(Activity::pinned);
        });
    }

    /** Tuyến theo số thứ tự địa điểm Đà Nẵng mẫu; {@code slow} (vd "4-6") mất 150 phút hai chiều, còn lại 10 phút trừ khi đặt khác. */
    static final class SlowLegRoutes implements RouteProvider {
        final Set<String> asked = new HashSet<>();
        private final String slow;
        int otherSeconds = 400;

        SlowLegRoutes(String slow) {
            this.slow = slow;
        }

        @Override
        public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                                 RouteProfile profile) {
            int a = number(fromLat);
            int b = number(toLat);
            String leg = Math.min(a, b) + "-" + Math.max(a, b);
            asked.add(leg);
            // × 1,5 giờ nội thành (RoutingFakes.service)
            return RouteResult.available(leg.equals(slow) ? 6_000 : otherSeconds, 5_000, "poly");
        }

        private static int number(BigDecimal lat) {
            return lat.subtract(new BigDecimal("16.0544")).movePointRight(3).intValueExact();
        }

        @Override
        public String dataVersion() {
            return "v1";
        }

        @Override
        public Instant sourceUpdatedAt() {
            return Instant.EPOCH;
        }
    }

    static GeneratedOption runWithRoutes(SlowLegRoutes routes, boolean catalogFill, OptionChoice option) {
        return runWithRoutes(TWO_DAYS, routes, catalogFill, option);
    }

    static GeneratedOption runWithRoutes(PlanningInput in, SlowLegRoutes routes, boolean catalogFill,
                                         OptionChoice option) {
        return runWithRoutes(placeService(), in, routes, catalogFill, option);
    }

    static GeneratedOption runWithRoutes(PlaceService places, PlanningInput in, SlowLegRoutes routes,
                                         boolean catalogFill, OptionChoice option) {
        PlanPipeline pipeline = new PlanPipeline(places, req -> new PlannerResponse(List.of(option)),
                RoutingFakes.service(routes), 15);
        pipeline.setCatalogFill(catalogFill);
        PipelineResult r = pipeline.run(in, s -> { }, ids());
        assertThat(r.options()).hasSize(1);
        return r.options().get(0);
    }

    static List<String> places(GeneratedOption o, int dayIndex) {
        return acts(o, dayIndex).stream().map(a -> a.substring(0, 4)).toList();
    }

    @Test
    void replacementFitsBufferButRealRouteWouldPushOutActivity_nextExtraUsed() {
        // 06 đóng cửa 17:00. Thay bằng 04: đệm 15 phút thì 06 vừa, tuyến thật 150 phút thì 06 bị đẩy ra ngoài.
        SlowLegRoutes routes = new SlowLegRoutes("4-6");
        GeneratedOption o = runWithRoutes(routes, false, option(
                day(1, of("0201"), of(), of(), of()),
                day(2, of(), of("0201", "0206"), of(), of("0204", "0202"))));

        assertThat(routes.asked).contains("4-6");
        assertThat(places(o, 2)).containsExactlyInAnyOrder("0202", "0206");
    }

    @Test
    void replacementFromCatalog_realRouteWouldPushOutActivity_nextPlaceUsed() {
        SlowLegRoutes routes = new SlowLegRoutes("2-6");
        GeneratedOption o = runWithRoutes(routes, true, option(
                day(1, of("0201"), of(), of(), of()),
                day(2, of(), of("0201", "0206"), of(), of())));

        assertThat(routes.asked).contains("2-6");
        assertThat(places(o, 2)).contains("0204", "0206").doesNotContain("0201", "0202");
    }

    @Test
    void extraDoesNotFitRealRoute_catalogUsed_repeatDroppedWhenNoneFits_otherActivityKept() {
        OptionChoice option = option(
                day(1, of("0201"), of(), of(), of()),
                day(2, of(), of("0201", "0206"), of(), of("0204")));

        assertThat(acts(runWithRoutes(new SlowLegRoutes("4-6"), false, option), 2))
                .containsExactly("0202 12:00-13:00", "0206 13:10-15:10");
        assertThat(acts(runWithRoutes(catalogOnly("0201", "0204", "0206"), TWO_DAYS, new SlowLegRoutes("4-6"), false,
                option), 2)).containsExactly("0206 12:00-14:00");
    }

    /** Ngày 2 có hoạt động giữ lại xong lúc 14:55; 06 cần 120 phút và đóng cửa 17:00, nên phải bắt đầu trước 15:00. */
    static final PlanningInput RETAINED_UNTIL_1455 =
            TWO_DAYS.withRetained(List.of(retained(2, "0202", "14:00", "14:55", true, false)));

    @Test
    void replacementFitsRealRouteButNotBuffer_used() {
        // Đệm 15 phút: 15:10–17:10, quá giờ đóng cửa. Tuyến thật 5 phút: 15:00–17:00.
        SlowLegRoutes routes = new SlowLegRoutes("");
        routes.otherSeconds = 200;
        GeneratedOption o = runWithRoutes(RETAINED_UNTIL_1455, routes, false, option(
                day(1, of("0201"), of(), of(), of()),
                day(2, of(), of("0201"), of(), of("0206"))));

        assertThat(acts(o, 2)).containsExactly("0202 14:00-14:55", "0206 15:00-17:00");
    }

    @Test
    void preferredExtraFitsRealRouteButNotBuffer_usedBeforeNextExtra() {
        SlowLegRoutes routes = new SlowLegRoutes("");
        routes.otherSeconds = 200;
        GeneratedOption o = runWithRoutes(RETAINED_UNTIL_1455, routes, false, option(
                day(1, of("0201"), of(), of(), of()),
                day(2, of(), of("0201"), of(), of("0206", "0204"))));

        assertThat(places(o, 2)).containsExactly("0202", "0206");
    }
}
