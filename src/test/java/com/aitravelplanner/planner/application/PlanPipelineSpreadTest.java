package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteProvider;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlacePrice;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.planner.domain.ScheduledPlan;
import com.aitravelplanner.routing.application.RouteService;
import com.aitravelplanner.routing.application.RoutingFakes;
import com.aitravelplanner.trip.application.DestinationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.NOW;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.assertAllValid;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.attraction;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.fiftySpots;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.fourPerDay;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.of;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.perDay;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.spot;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** TASK-161 §10 TC-09 → TC-12, TC-19, TC-20 — rải giờ trong pipeline, bật bằng {@code app.planner.day-spread}. */
@ExtendWith(OutputCaptureExtension.class)
class PlanPipelineSpreadTest {

    private static final PlanningInput THREE_DAYS = input(9_000_000L, 3, DA_NANG);

    private static PipelineResult threeOptions(Boolean daySpread) {
        PlanPipeline pipeline = new PlanPipeline(fiftySpots(), req -> new PlannerResponse(List.of(fourPerDay(3, 1),
                fourPerDay(3, 13), fourPerDay(3, 25))), 15);
        if (daySpread != null) {
            pipeline.setDaySpread(daySpread);
        }
        return pipeline.run(THREE_DAYS, s -> { }, ids());
    }

    /** Điểm …{@code n} mở {@code opens}–{@code closes}, các điểm cách nhau khoảng 11 m. */
    private static Place at(int n, int minutes, String opens, String closes, long ticketVnd) {
        Place p = attraction(spot(n), 16.04 + 0.0001 * n, 108.20, minutes, List.of());
        List<Place.DayHours> weekly = IntStream.rangeClosed(1, 7).mapToObj(d -> new Place.DayHours(d, false,
                List.of(new Place.Period(LocalTime.parse(opens), LocalTime.parse(closes))))).toList();
        return new Place(p.id(), p.destinationId(), p.type(), p.name(), p.coordinates(), p.interestTags(), p.dishes(),
                new Place.OpeningHours(DataStatus.KNOWN, weekly, List.of(), "thử", NOW), p.visitDuration(),
                new PlacePrice(ticketVnd, DataStatus.KNOWN, PriceUnit.PER_PERSON, true, "thử", NOW), p.rating(),
                p.ratingCount(), p.providerUrl(), p.source(), p.updatedAt());
    }

    private static OptionChoice oneDay(List<UUID> morning, List<UUID> afternoon, List<UUID> evening) {
        return new OptionChoice(List.of(new DayChoice(1, morning, afternoon, evening, List.of())));
    }

    private static ScheduledPlan.Day run(PlanningInput in, RouteService routes, OptionChoice option, Place... places) {
        return runDays(in, routes, option, places).get(0);
    }

    private static List<ScheduledPlan.Day> runDays(PlanningInput in, RouteService routes, OptionChoice option,
                                                   Place... places) {
        PlaceService service = new PlaceService(d -> DA_NANG.equals(d) ? List.of(places) : List.of(),
                mock(DestinationService.class));
        PlanPipeline pipeline = new PlanPipeline(service, req -> new PlannerResponse(List.of(option)), routes, 15);
        pipeline.setDaySpread(true);
        PipelineResult r = pipeline.run(in, s -> { }, ids());
        assertAllValid(in, r);
        return r.options().get(0).plan().days();
    }

    private static List<String> times(ScheduledPlan.Day day) {
        return day.activities().stream().map(a -> (a.place().id().getLeastSignificantBits() & 0xff) - 0x10 + " "
                + a.startTime() + "-" + a.endTime()).toList();
    }

    private static List<UUID> placesOf(ScheduledPlan.Day day) {
        return day.activities().stream().map(a -> a.place().id()).toList();
    }

    private static boolean isFree(ScheduledPlan.Day day, String from, String to) {
        LocalTime free = LocalTime.parse(from);
        LocalTime end = LocalTime.parse(to);
        for (ScheduledPlan.Activity a : day.activities()) {
            if (Duration.between(free, a.startTime().isBefore(end) ? a.startTime() : end).toMinutes() >= 60) {
                return true;
            }
            free = a.endTime().isAfter(free) ? a.endTime() : free;
        }
        return Duration.between(free, end).toMinutes() >= 60;
    }

    @Test
    void tc09_flagOff_sameAsBefore() {
        PipelineResult off = threeOptions(false);

        assertThat(off).isEqualTo(threeOptions(null));
        assertThat(of(off, OptionPace.PACKED).plan().days()).allSatisfy(d -> assertThat(d.activities())
                .extracting(ScheduledPlan.Activity::startTime).containsExactly(LocalTime.of(8, 0),
                        LocalTime.of(9, 15), LocalTime.of(12, 0), LocalTime.of(13, 15)));
    }

    @Test
    void tc10_flagOn_onlyTimesChange() {
        PipelineResult off = threeOptions(false);
        PipelineResult on = threeOptions(true);

        assertAllValid(THREE_DAYS, on);
        assertThat(on.options()).extracting(GeneratedOption::rank).containsExactly(1, 2, 3);
        assertThat(on.options()).extracting(GeneratedOption::pace).containsExactly(OptionPace.values());
        for (OptionPace pace : OptionPace.values()) {
            assertThat(perDay(of(on, pace))).isEqualTo(perDay(of(off, pace)));
            assertThat(of(on, pace).plan().days()).extracting(PlanPipelineSpreadTest::placesOf)
                    .isEqualTo(of(off, pace).plan().days().stream().map(PlanPipelineSpreadTest::placesOf).toList());
            assertThat(of(on, pace).plan().days()).allSatisfy(d -> {
                assertThat(isFree(d, "11:00", "14:00")).isTrue();
                assertThat(isFree(d, "17:00", "21:00")).isTrue();
                assertThat(d.activities().get(d.activities().size() - 1).endTime())
                        .isAfterOrEqualTo(LocalTime.of(17, 0));
            });
        }
    }

    @Test
    void tc12_sameInput_sameResult() {
        assertThat(threeOptions(true)).isEqualTo(threeOptions(true));
    }

    /** Điểm 2 đóng cửa lúc 14:00: giữ thứ tự thì hết giờ ăn trưa, đi điểm 2 trước thì đủ. */
    private static ScheduledPlan.Day mustReorder(int secondsFromSecondToFirst) {
        Place first = at(1, 180, "08:00", "21:00", 0);
        Place second = at(2, 150, "08:00", "14:00", 0);
        return run(input(9_000_000L, 1, DA_NANG), routes(secondsFromSecondToFirst, 300),
                oneDay(List.of(spot(1), spot(2)), List.of(), List.of()), first, second);
    }

    /** Các điểm xếp theo vĩ độ tăng dần: {@code back} giây khi đi về điểm số nhỏ hơn. */
    private static RouteService routes(int back, int forth) {
        return RoutingFakes.service(new RouteProvider() {
            @Override
            public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                                     RouteProfile profile) {
                return RouteResult.available(fromLat.compareTo(toLat) > 0 ? back : forth, 1_000, "x");
            }

            @Override
            public String dataVersion() {
                return "v1";
            }

            @Override
            public Instant sourceUpdatedAt() {
                return Instant.EPOCH;
            }
        });
    }

    /** Giữa hai hoạt động giữ lại, tuyến thật mất 55 phút nên không đủ giờ ăn trưa: bữa trưa phải dời ra sau 14:00. */
    @Test
    void lunchRoomBetweenRetained_usesRealRoute() {
        PlanningInput in = input(9_000_000L, 1, DA_NANG).withRetained(List.of(
                retained(1, "0218", "09:00", "11:00", true, false), retained(1, "0219", "12:45", "14:00", true, false)));

        ScheduledPlan.Day day = run(in, routes(3_300, 3_300), oneDay(List.of(), List.of(spot(1)), List.of()),
                at(8, 60, "08:00", "21:00", 0), at(9, 60, "08:00", "21:00", 0), at(1, 60, "08:00", "21:00", 0));

        assertThat(placesOf(day)).containsExactly(spot(8), spot(9), spot(1));
        assertThat(day.activities().get(2).startTime()).isAfterOrEqualTo(LocalTime.of(15, 30));
    }

    /** Điểm 1 lặp ở buổi tối ngày 2. Điểm 5 chỉ vừa khi bắt đầu lúc 16:30 nên không được thay vào. */
    @Test
    void ac9_repeatedEveningPlace_notReplacedByPlaceBeforeEvening() {
        DayChoice first = new DayChoice(1, List.of(), List.of(), List.of(spot(1)), List.of());
        DayChoice second = new DayChoice(2, List.of(), List.of(), List.of(spot(1)), List.of());

        List<ScheduledPlan.Day> days = runDays(input(9_000_000L, 2, DA_NANG), null,
                new OptionChoice(List.of(first, second)), at(1, 45, "08:00", "21:00", 0),
                at(5, 60, "16:30", "17:45", 0));

        assertThat(days).allSatisfy(d -> assertThat(d.activities()).singleElement()
                .satisfies(a -> assertThat(a.startTime()).isAfterOrEqualTo(LocalTime.of(17, 0))));
    }

    @Test
    void ac8_dayWithOnlyRetainedActivity_missingLunchCounted(CapturedOutput output) {
        PlanningInput in = input(9_000_000L, 2, DA_NANG)
                .withRetained(List.of(retained(1, "0219", "10:00", "16:00", true, false)));

        runDays(in, null, new OptionChoice(List.of(new DayChoice(1, List.of(), List.of(), List.of(), List.of()),
                new DayChoice(2, List.of(spot(1)), List.of(), List.of(), List.of()))),
                at(9, 60, "08:00", "21:00", 0), at(1, 60, "08:00", "21:00", 0));

        assertThat(output).contains("spreadDays=1 reorderedDays=0 keptDays=0 daysWithoutLunch=1 daysWithoutDinner=0");
    }

    @Test
    void keptOrderHasNoRoomForLunch_reordered() {
        ScheduledPlan.Day day = mustReorder(300);

        assertThat(placesOf(day)).containsExactly(spot(2), spot(1));
        assertThat(isFree(day, "11:00", "14:00")).isTrue();
    }

    @Test
    void tc11_realRouteLongerThanEstimate_oldTimesAndOrderKept() {
        ScheduledPlan.Day day = mustReorder(10 * 3600);

        assertThat(placesOf(day)).containsExactly(spot(1), spot(2));
        assertThat(day.activities().get(0).startTime()).isEqualTo(LocalTime.of(8, 0));
    }

    /** Giữ 11:00–14:00 nên bữa trưa dời ra 14:15–15:15. Điểm 5 miễn phí, chỉ mở 14:00–15:30 nên lấn vào bữa trưa. */
    @Test
    void tc19_cheaperPlaceTakesMovedLunch_rejected() {
        List<RetainedActivity> kept = List.of(retained(1, "0219", "11:00", "14:00", true, false));

        ScheduledPlan.Day day = run(input(1L, 1, DA_NANG).withRetained(kept), null,
                oneDay(List.of(), List.of(spot(1), spot(2)), List.of()), at(9, 60, "08:00", "21:00", 0),
                at(1, 60, "08:00", "21:00", 500_000), at(2, 45, "08:00", "18:00", 0),
                at(5, 60, "14:00", "15:30", 0));

        assertThat(times(day)).containsExactly("9 11:00-14:00", "1 15:30-16:30", "2 16:45-17:30");
    }

    /** Điểm 1 buổi tối, vé đắt. Điểm 5 miễn phí nhưng chỉ vừa khi bắt đầu lúc 16:00; điểm 6 mở đúng buổi tối. */
    @Test
    void tc20_cheaperPlaceOnlyFitsBeforeEvening_nextOneTried() {
        PlanningInput in = input(1L, 1, DA_NANG)
                .withRetained(List.of(retained(1, "0219", "19:00", "20:00", true, false)));
        OptionChoice option = oneDay(List.of(), List.of(), List.of(spot(1)));
        Place kept = at(9, 60, "08:00", "21:00", 0);
        Place expensive = at(1, 60, "17:00", "18:00", 500_000);
        Place early = at(5, 60, "16:00", "17:00", 0);

        assertThat(times(run(in, null, option, kept, expensive, early)))
                .containsExactly("1 17:00-18:00", "9 19:00-20:00");
        assertThat(times(run(in, null, option, kept, expensive, early, at(6, 60, "17:00", "18:00", 0))))
                .containsExactly("6 17:00-18:00", "9 19:00-20:00");
    }

    @Test
    void tc20_cheaperPlaceOnlyFitsBeforeNoon_afternoonPlaceKept() {
        PlanningInput in = input(1L, 1, DA_NANG)
                .withRetained(List.of(retained(1, "0219", "14:00", "15:00", true, false)));

        assertThat(times(run(in, null, oneDay(List.of(), List.of(spot(1)), List.of()), at(9, 60, "08:00", "21:00", 0),
                at(1, 60, "12:00", "13:00", 500_000), at(5, 60, "11:00", "12:00", 0))))
                .containsExactly("1 12:00-13:00", "9 14:00-15:00");
    }
}
