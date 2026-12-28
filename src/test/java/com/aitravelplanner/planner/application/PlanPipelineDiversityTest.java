package com.aitravelplanner.planner.application;

import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerModelException;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.ai.PlannerModel.TargetPlaces;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.planner.application.GenerationRunLog.Attempt;
import com.aitravelplanner.planner.application.GenerationRunLog.Status;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.PlanStage;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.routing.application.RoutingFakes;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeServicePlus;
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * TASK-041 §10 TC-5 → TC-10, TASK-139 §10 TC-06 → TC-11 — gọi AI thêm tối đa một lần, chỉ khi lần đầu không ra phương
 * án nào; thiếu nhịp hay trùng địa điểm thì không gọi thêm (TASK-144 Q3 (a)). Chuyến 1 ngày Đà Nẵng cần 4 + 2 = 6 địa điểm có thời lượng để làm khác; ở đây có 8:
 * …01, 02, 04, 05, 06, 11, 12, 13.
 */
class PlanPipelineDiversityTest {

    static final long SECOND = 1_000_000_000L;
    static final UUID FOREIGN = place("0299");

    /** Ba phương án cùng bộ {01, 02, 04, 06}, khác thứ tự. */
    static final PlannerResponse SAME = options(of("0201", "0202", "0204", "0206"), of("0202", "0201", "0204", "0206"),
            of("0204", "0202", "0201", "0206"));
    /** Mỗi cặp chung một địa điểm; 4, 3, 2 nơi nên đủ ba nhịp đi mà không bị cắt (TASK-138). */
    static final PlannerResponse DIVERSE = options(of("0201", "0202", "0204", "0206"), of("0201", "0205", "0211"),
            of("0204", "0205"));
    /** Đủ ba nhịp nhưng phương án thưa hơn nằm trọn trong phương án dày hơn. */
    static final PlannerResponse NESTED = options(of("0201", "0202", "0204", "0206"), of("0201", "0202", "0204"),
            of("0201", "0204"));
    /** Mỗi phương án 2 nơi, không chung địa điểm: chỉ đủ nhịp thưa. */
    static final PlannerResponse TWO_EACH = options(of("0201", "0202"), of("0204", "0205"), of("0211", "0212"));

    /** Chỉ có id lạ: đúng schema nhưng không xếp được phương án nào. */
    static final PlannerResponse NONE = options(of("0299"));

    static List<UUID> of(String... ddss) {
        return Arrays.stream(ddss).map(PipelineFixtures::place).toList();
    }

    @SafeVarargs
    static PlannerResponse options(List<UUID>... mornings) {
        return new PlannerResponse(Arrays.stream(mornings)
                .map(m -> new OptionChoice(List.of(new DayChoice(1, m, List.of(), List.of())))).toList());
    }

    /** Mô hình giả trả lần lượt các đầu ra; mỗi lần gọi tốn {@code nanosPerCall} theo đồng hồ giả. */
    static final class Script implements PlannerModel {
        final List<PlannerRequest> requests = new ArrayList<>();
        final List<Supplier<PlannerResponse>> replies;
        long now;
        long nanosPerCall;

        @SafeVarargs
        Script(Supplier<PlannerResponse>... replies) {
            this.replies = List.of(replies);
        }

        @Override
        public PlannerResponse plan(PlannerRequest request) {
            requests.add(request);
            now += nanosPerCall;
            return replies.get(requests.size() - 1).get();
        }

        PlanPipeline pipeline() {
            return pipeline(placeServicePlus(3));
        }

        PlanPipeline pipeline(PlaceService places) {
            return new PlanPipeline(places, this, null, 15, 0L, Thread::sleep, () -> now);
        }

        PipelineResult run() {
            return run(input(9_000_000L, 1, DA_NANG));
        }

        PipelineResult run(PlanningInput in) {
            return pipeline().run(in, s -> { }, ids());
        }
    }

    static PlannerResponse fail() {
        throw new PlannerModelException("http 503 UNAVAILABLE");
    }

    static Set<Set<UUID>> placeSets(PipelineResult r) {
        return r.options().stream().map(o -> o.plan().days().stream().flatMap(d -> d.activities().stream())
                .map(a -> a.place().id()).collect(Collectors.toSet())).collect(Collectors.toSet());
    }

    /** Một lần gọi, ba phương án 4, 3, 2 nơi dựng từ {@link #SAME}; code thay được một nơi bằng 05 (TASK-144). */
    static void assertFirstReturned(Script ai, PipelineResult r) {
        assertThat(ai.requests).hasSize(1);
        assertSameSwapped(r);
    }

    static void assertSameSwapped(PipelineResult r) {
        assertThat(placeSets(r)).containsExactlyInAnyOrder(Set.copyOf(of("0201", "0204", "0205", "0206")),
                Set.copyOf(of("0201", "0202", "0204")), Set.copyOf(of("0201", "0202")));
    }

    /** Không ra phương án nào; trả bản ghi các lần gọi AI. */
    static List<Attempt> assertNoOption(Script ai) {
        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class, ai::run);
        assertThat(e.failure()).isEqualTo(PlanGenerationException.Failure.NO_OPTION);
        return e.runLog().attempts();
    }

    static void assertDiverseReturned(PipelineResult r) {
        assertThat(r.options()).hasSize(3);
        assertThat(placeSets(r)).containsExactlyInAnyOrder(Set.copyOf(of("0201", "0202", "0204", "0206")),
                Set.copyOf(of("0201", "0205", "0211")), Set.copyOf(of("0204", "0205")));
    }

    @Test
    void tc5_sameSets_oneCall_duplicatesReplacedByCode() {
        Script ai = new Script(() -> SAME, () -> DIVERSE);
        List<PlanStage> stages = new ArrayList<>();

        PipelineResult r = ai.pipeline().run(input(9_000_000L, 1, DA_NANG), stages::add, ids());

        assertFirstReturned(ai, r);
        assertThat(ai.requests.get(0).previousOptions()).isEmpty();
        assertThat(stages).containsExactly(PlanStage.ANALYZING_REQUEST, PlanStage.LOADING_PLACE_DATA,
                PlanStage.GENERATING_CANDIDATES, PlanStage.VALIDATING_AND_COSTING);
    }

    /** TASK-144 Q3 (a): lần đầu không ra phương án nào ⇒ vẫn gọi thêm, gửi bộ địa điểm lần trước, đã bỏ id lạ. */
    @Test
    void task144_noOptionFirst_secondCallUsed_previousOptionsSent() {
        PlannerResponse foreignOnly = options(of("0299"), of("0299", "0299"));
        Script ai = new Script(() -> foreignOnly, () -> DIVERSE);
        List<PlanStage> stages = new ArrayList<>();

        PipelineResult r = ai.pipeline().run(input(9_000_000L, 1, DA_NANG), stages::add, ids());

        assertThat(ai.requests).hasSize(2);
        assertDiverseReturned(r);
        assertThat(ai.requests.get(0).previousOptions()).isEmpty();
        assertThat(ai.requests.get(1).previousOptions()).containsExactly(List.of(), List.of());
        assertThat(ai.requests.get(1).candidates()).isEqualTo(ai.requests.get(0).candidates());
        assertThat(stages).containsExactly(PlanStage.ANALYZING_REQUEST, PlanStage.LOADING_PLACE_DATA,
                PlanStage.GENERATING_CANDIDATES, PlanStage.VALIDATING_AND_COSTING);
    }

    @Test
    void tc6_diverseFirst_oneCall() {
        Script ai = new Script(() -> DIVERSE);

        assertDiverseReturned(ai.run());
        assertThat(ai.requests).hasSize(1);
    }

    @Test
    void tc6b_firstCallOver20Seconds_noSecondCall() {
        Script ai = new Script(() -> NONE, () -> DIVERSE);
        ai.nanosPerCall = 20 * SECOND + 1_000_000L;

        assertThat(assertNoOption(ai)).hasSize(1);
        assertThat(ai.requests).hasSize(1);
    }

    @Test
    void tc6c_firstCallExactly20Seconds_secondCall() {
        Script ai = new Script(() -> NONE, () -> DIVERSE);
        ai.nanosPerCall = 20 * SECOND;

        assertDiverseReturned(ai.run());
        assertThat(ai.requests).hasSize(2);
    }

    @Test
    void tc7_secondCallFails_keepsFirst_outcomeOnFirstRow() {
        Script ai = new Script(() -> NONE, PlanPipelineDiversityTest::fail);

        List<Attempt> attempts = assertNoOption(ai);

        assertThat(ai.requests.get(1).previousOptions()).allSatisfy(o -> assertThat(o).doesNotContain(FOREIGN));
        assertThat(attempts).extracting(Attempt::status).containsExactly(Status.SUCCEEDED, Status.FAILED);
        assertThat(attempts.get(0).rejected()).extracting(GenerationRunLog.Rejected::placeId).containsExactly(FOREIGN);
        assertThat(attempts.get(0).latencyMs()).containsKey("total");
        assertThat(attempts.get(1).error()).isEqualTo("http 503 UNAVAILABLE");
        assertThat(attempts.get(1).rejected()).isEmpty();
        assertThat(attempts.get(1).latencyMs()).doesNotContainKey("total");
    }

    @Test
    void tc7_secondCallMalformed_keepsFirst() {
        List<Attempt> attempts = assertNoOption(new Script(() -> NONE, () -> new PlannerResponse(List.of())));

        assertThat(attempts).extracting(Attempt::status).containsExactly(Status.SUCCEEDED, Status.FAILED);
        assertThat(attempts.get(0).latencyMs()).containsKey("total");
    }

    @Test
    void tc8_sameSets_moreDiverseOutputNotAskedFor_threeOptionsKept() {
        Script ai = new Script(() -> SAME, () -> options(of("0201", "0202"), of("0204", "0205")));

        PipelineResult r = ai.run();

        assertFirstReturned(ai, r);
        assertThat(r.options()).hasSize(3);
        assertThat(r.runLog().attempts()).extracting(Attempt::status).containsExactly(Status.SUCCEEDED);
        assertThat(r.runLog().attempts().get(0).latencyMs()).containsKey("total");
    }

    @Test
    void tc8b_firstHasOneOption_oneCall_optionReturned() {
        // Lần 2 có ba phương án nhưng không được hỏi tới (TASK-144 Q3 (a)).
        Script ai = new Script(() -> options(of("0201", "0202")),
                () -> options(of("0201", "0202", "0204", "0206"), of("0201", "0202", "0204"), of("0205", "0206")));

        PipelineResult r = ai.run();

        assertThat(ai.requests).hasSize(1);
        assertThat(placeSets(r)).containsExactly(Set.copyOf(of("0201", "0202")));
        assertThat(r.runLog().attempts()).singleElement()
                .satisfies(a -> assertThat(a.latencyMs()).containsKey("total"));
    }

    @Test
    void secondAlsoNoOption_keepsFirst() {
        Script ai = new Script(() -> NONE, () -> options(of("0298")));

        List<Attempt> attempts = assertNoOption(ai);

        assertThat(ai.requests).hasSize(2);
        assertThat(attempts.get(0).rejected()).extracting(GenerationRunLog.Rejected::placeId).containsExactly(FOREIGN);
        assertThat(attempts.get(0).latencyMs()).containsKey("total");
        assertThat(attempts.get(1).rejected()).isEmpty();
        assertThat(attempts.get(1).latencyMs()).doesNotContainKey("total");
    }

    @Test
    void tc9_firstFails_retryUsed_noThirdCall() {
        Script same = new Script(PlanPipelineDiversityTest::fail, () -> SAME, () -> DIVERSE);
        assertSameSwapped(same.run());
        assertThat(same.requests).hasSize(2);

        Script none = new Script(PlanPipelineDiversityTest::fail, () -> NONE, () -> DIVERSE);
        assertNoOption(none);
        assertThat(none.requests).hasSize(2);
    }

    @Test
    void tc10_routeCalls_sameAsChosenOutputAlone() {
        RoutingFakes.CountingProvider twice = new RoutingFakes.CountingProvider(
                p -> RouteResult.available(600, 2_000, "poly"));
        RoutingFakes.CountingProvider once = new RoutingFakes.CountingProvider(
                p -> RouteResult.available(600, 2_000, "poly"));

        new PlanPipeline(placeServicePlus(3), new Script(() -> NONE, () -> DIVERSE), RoutingFakes.service(twice), 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());
        new PlanPipeline(placeServicePlus(3), new Script(() -> DIVERSE), RoutingFakes.service(once), 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(once.calls).isNotEmpty();
        assertThat(twice.calls).hasSameSizeAs(once.calls);
    }

    /** TC-06 sửa theo TASK-144 AC-T144-7: thiếu nhịp thì trả các nhịp có được, không gọi thêm. */
    @Test
    void task139_tc06_fewerPacesThanDataAllows_oneCall() {
        Script ai = new Script(() -> TWO_EACH, () -> DIVERSE);

        PipelineResult r = ai.run();

        assertThat(ai.requests).hasSize(1);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactly(OptionPace.RELAXED);
    }

    /** TC-07 sửa theo TASK-144 FR-T144-5: phương án thưa nằm trọn trong phương án dày cũng không gọi thêm. */
    @Test
    void task139_tc07_threePacesButNested_enoughPlaces_oneCall_duplicatesReplacedByCode() {
        Script ai = new Script(() -> NESTED, () -> DIVERSE);

        PipelineResult r = ai.run();

        assertThat(ai.requests).hasSize(1);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactlyInAnyOrder(OptionPace.values());
        assertThat(placeSets(r)).isNotEqualTo(Set.of(Set.copyOf(of("0201", "0202", "0204", "0206")),
                Set.copyOf(of("0201", "0202", "0204")), Set.copyOf(of("0201", "0204"))));
    }

    /** TC-08 · AC-T139-4: 5 địa điểm < 6. */
    @Test
    void task139_tc08_nested_notEnoughPlaces_oneCall_keepsThreePaces() {
        Script ai = new Script(() -> NESTED);

        PipelineResult r = ai.pipeline(placeService()).run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(ai.requests).hasSize(1);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactlyInAnyOrder(OptionPace.values());
    }

    /** TC-09 sửa theo TASK-144 Q3 (a): lần đầu đã có phương án thì không gọi thêm, dù thiếu nhịp hay trùng nhau. */
    @Test
    void task139_tc09_fewerPacesOrReuse_oneCall_keepsFirst() {
        Script fewer = new Script(() -> TWO_EACH, () -> NESTED);
        assertThat(fewer.run().options()).extracting(GeneratedOption::pace).containsExactly(OptionPace.RELAXED);
        assertThat(fewer.requests).hasSize(1);

        PlannerResponse alsoNested = options(of("0205", "0211", "0212", "0213"), of("0205", "0211", "0212"),
                of("0205", "0212"));
        Script nested = new Script(() -> NESTED, () -> alsoNested);
        assertThat(nested.run()).isEqualTo(new Script(() -> NESTED).run());
        assertThat(nested.requests).hasSize(1);
    }

    /** TC-10. */
    @Test
    void task139_tc10_secondCallFailsOrMalformed_keepsFirst() {
        assertThat(placeSets(new Script(() -> NESTED, PlanPipelineDiversityTest::fail).run()))
                .contains(Set.copyOf(of("0201", "0202", "0204")));
        assertThat(placeSets(new Script(() -> NESTED, () -> new PlannerResponse(List.of())).run()))
                .contains(Set.copyOf(of("0201", "0202", "0204")));
    }

    /** TC-11: chỉ 2 địa điểm có thời lượng nên dữ liệu chỉ cho nhịp thưa. */
    @Test
    void task139_tc11_dataAllowsOnlyRelaxed_oneCall() {
        PlaceService twoPlaces = PlanPipelinePaceTest.placeServiceWith(List.of(
                PlanPipelinePaceTest.attraction(place("0211"), 16.05, 108.2, 60, List.of()),
                PlanPipelinePaceTest.attraction(place("0212"), 16.06, 108.2, 60, List.of())));
        Script ai = new Script(() -> options(of("0211", "0212"), of("0212", "0211"), of("0211")));

        PipelineResult r = ai.pipeline(twoPlaces).run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(ai.requests).hasSize(1);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactly(OptionPace.RELAXED);
    }

    /** §6.2: 2 ngày, ngày 1 giữ 2 nơi ⇒ cần 6 + 2 = 8 địa điểm chưa giữ thì code mới thay nơi chung (TASK-144). */
    @Test
    void ac3_retainedPlacesNotCounted_replacedOnlyWhenEnough() {
        PlannerResponse nested = new PlannerResponse(List.of(
                twoDays(of("0204", "0205"), of("0206", "0211", "0212", "0213")),
                twoDays(of("0204"), of("0206", "0211", "0212")), twoDays(of(), of("0206", "0211"))));
        PlanningInput in = input(9_000_000L, 2, DA_NANG).withRetained(List.of(
                retained(1, "0201", "14:00", "14:45", true, false),
                retained(1, "0202", "16:00", "17:00", true, false)));

        Script seven = new Script(() -> nested, () -> nested);
        PipelineResult ofSeven = seven.pipeline(placeServicePlus(4)).run(in, s -> { }, ids());
        assertThat(seven.requests).hasSize(1);
        assertThat(allPlaces(ofSeven)).doesNotContain(place("0214"));

        Script eight = new Script(() -> nested, () -> nested);
        PipelineResult ofEight = eight.pipeline(placeServicePlus(5)).run(in, s -> { }, ids());
        assertThat(eight.requests).hasSize(1);
        assertThat(allPlaces(ofEight)).containsAnyOf(place("0214"), place("0215"));
    }

    private static Set<UUID> allPlaces(PipelineResult r) {
        return placeSets(r).stream().flatMap(Set::stream).collect(Collectors.toSet());
    }

    static OptionChoice twoDays(List<UUID> day1, List<UUID> day2) {
        return new OptionChoice(List.of(new DayChoice(1, day1, List.of(), List.of()),
                new DayChoice(2, day2, List.of(), List.of())));
    }

    /** TASK-139 TC-05 · AC-T139-1: ngày thường, ngày giữ 3 nơi, ngày không còn giờ để xếp. */
    @Test
    void task139_tc05_targetPlacesSentPerDay_retainedSubtracted() {
        Script ai = new Script(() -> DIVERSE, () -> DIVERSE);
        PlanningInput in = input(9_000_000L, 3, DA_NANG).withRetained(List.of(
                retained(2, "0201", "09:00", "09:45", true, false), retained(2, "0202", "11:00", "12:00", true, false),
                retained(2, "0204", "14:00", "15:30", false, true)));
        PlanningInput noTimeOnDay3 = new PlanningInput(in.tripId(), in.destinations(), in.startDate(), in.endDate(),
                in.timezone(), in.budgetVnd(), in.departureTime(), LocalTime.of(8, 0), in.createdAt(),
                in.createdAtLocal(), in.travelerCountUsed(), in.isTravelerCountAssumed(), in.interests(),
                in.usePopularPlaces(), in.transportMode()).withRetained(in.retained());

        assertThatThrownBy(() -> ai.run(noTimeOnDay3)); // đầu ra 1 ngày cho chuyến 3 ngày: chỉ xem dữ liệu đã gửi

        assertThat(ai.requests.get(0).days()).extracting(PlannerModel.Day::targetPlaces)
                .containsExactly(new TargetPlaces(4, 3, 2), new TargetPlaces(1, 0, 0), new TargetPlaces(0, 0, 0));
    }

    @Test
    void jobStoppedBeforeSecondCall_notCalled_errorPropagates() {
        Script ai = new Script(() -> NONE, () -> DIVERSE);
        int[] checks = {0};

        assertThatThrownBy(() -> ai.pipeline().run(input(9_000_000L, 1, DA_NANG), s -> { }, ids(), () -> {
            if (++checks[0] == 2) {
                throw new IllegalStateException("job stopped");
            }
        })).isInstanceOf(IllegalStateException.class).hasMessage("job stopped");
        assertThat(ai.requests).hasSize(1);
    }

    @Test
    void ac_be_22_7_sameOutputsTwice_sameResult() {
        assertThat(new Script(() -> SAME, () -> DIVERSE).run()).isEqualTo(new Script(() -> SAME, () -> DIVERSE).run());
    }
}
