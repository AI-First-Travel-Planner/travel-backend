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

/**
 * TASK-041 §10 TC-5 → TC-10, TASK-139 §10 TC-06 → TC-11 — gọi AI thêm tối đa một lần khi thiếu nhịp hoặc các phương án
 * dùng lại quá nửa địa điểm của nhau. Chuyến 1 ngày Đà Nẵng cần 4 + 2 = 6 địa điểm có thời lượng để làm khác; ở đây có 8:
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

    /** Ba phương án của {@link #SAME} sau khi cắt còn 4, 3, 2 nơi; 05 chỉ có ở lần gọi hai. */
    static void assertFirstReturned(PipelineResult r) {
        Set<UUID> same = Set.copyOf(of("0201", "0202", "0204", "0206"));
        assertThat(placeSets(r)).extracting(Set::size).containsExactlyInAnyOrder(4, 3, 2);
        assertThat(placeSets(r)).contains(same).allSatisfy(s -> assertThat(same).containsAll(s));
    }

    static void assertDiverseReturned(PipelineResult r) {
        assertThat(r.options()).hasSize(3);
        assertThat(placeSets(r)).containsExactlyInAnyOrder(Set.copyOf(of("0201", "0202", "0204", "0206")),
                Set.copyOf(of("0201", "0205", "0211")), Set.copyOf(of("0204", "0205")));
    }

    @Test
    void tc5_sameSets_secondCallDiverse_returnsSecond_previousOptionsSent() {
        Script ai = new Script(() -> SAME, () -> DIVERSE);
        List<PlanStage> stages = new ArrayList<>();

        PipelineResult r = ai.pipeline().run(input(9_000_000L, 1, DA_NANG), stages::add, ids());

        assertThat(ai.requests).hasSize(2);
        assertDiverseReturned(r);
        assertThat(ai.requests.get(0).previousOptions()).isEmpty();
        assertThat(ai.requests.get(1).previousOptions()).containsExactly(of("0201", "0202", "0204", "0206"),
                of("0202", "0201", "0204", "0206"), of("0204", "0202", "0201", "0206"));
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
        Script ai = new Script(() -> SAME, () -> DIVERSE);
        ai.nanosPerCall = 20 * SECOND + 1_000_000L;

        assertFirstReturned(ai.run());
        assertThat(ai.requests).hasSize(1);
    }

    @Test
    void tc6c_firstCallExactly20Seconds_secondCall() {
        Script ai = new Script(() -> SAME, () -> DIVERSE);
        ai.nanosPerCall = 20 * SECOND;

        assertDiverseReturned(ai.run());
        assertThat(ai.requests).hasSize(2);
    }

    @Test
    void tc7_secondCallFails_returnsFirst_outcomeOnFirstRow() {
        PlannerResponse sameWithForeign = options(of("0201", "0202", "0204", "0206", "0299"),
                of("0202", "0201", "0204", "0206"), of("0204", "0202", "0201", "0206"));
        Script ai = new Script(() -> sameWithForeign, PlanPipelineDiversityTest::fail);

        PipelineResult r = ai.run();

        assertFirstReturned(r);
        assertThat(ai.requests.get(1).previousOptions()).allSatisfy(o -> assertThat(o).doesNotContain(FOREIGN));
        List<Attempt> attempts = r.runLog().attempts();
        assertThat(attempts).extracting(Attempt::status).containsExactly(Status.SUCCEEDED, Status.FAILED);
        assertThat(attempts.get(0).rejected()).extracting(GenerationRunLog.Rejected::placeId).containsExactly(FOREIGN);
        assertThat(attempts.get(0).latencyMs()).containsKey("total");
        assertThat(attempts.get(1).error()).isEqualTo("http 503 UNAVAILABLE");
        assertThat(attempts.get(1).rejected()).isEmpty();
        assertThat(attempts.get(1).latencyMs()).doesNotContainKey("total");
    }

    @Test
    void tc7_secondCallMalformed_returnsFirst() {
        Script ai = new Script(() -> SAME, () -> new PlannerResponse(List.of()));

        PipelineResult r = ai.run();

        assertFirstReturned(r);
        assertThat(r.runLog().attempts()).extracting(Attempt::status).containsExactly(Status.SUCCEEDED, Status.FAILED);
    }

    @Test
    void tc8_secondMoreDiverseButFewerOptions_returnsFirst() {
        Script ai = new Script(() -> SAME, () -> options(of("0201", "0202"), of("0204", "0205")));

        PipelineResult r = ai.run();

        assertFirstReturned(r);
        assertThat(r.options()).hasSize(3);
        assertThat(r.runLog().attempts()).extracting(Attempt::status)
                .containsExactly(Status.SUCCEEDED, Status.SUCCEEDED);
        assertThat(r.runLog().attempts().get(0).latencyMs()).containsKey("total");
        assertThat(r.runLog().attempts().get(1).latencyMs()).doesNotContainKey("total");
    }

    @Test
    void tc8b_firstHasOneOption_secondHasThree_returnsSecond() {
        // Cặp 1–2 dùng lại quá nửa, nhưng lần 2 có nhiều nhịp hơn.
        Script ai = new Script(() -> options(of("0201", "0202")),
                () -> options(of("0201", "0202", "0204", "0206"), of("0201", "0202", "0204"), of("0205", "0206")));

        PipelineResult r = ai.run();

        assertThat(ai.requests).hasSize(2);
        assertThat(r.options()).hasSize(3);
        assertThat(r.runLog().attempts().get(1).latencyMs()).containsKey("total");
    }

    @Test
    void secondNotBetter_keepsFirst() {
        Script ai = new Script(() -> SAME,
                () -> options(of("0204", "0205", "0206"), of("0205", "0204", "0206"), of("0206", "0205", "0204")));

        assertFirstReturned(ai.run());
    }

    @Test
    void tc9_firstFails_retrySame_noThirdCall() {
        Script ai = new Script(PlanPipelineDiversityTest::fail, () -> SAME, () -> DIVERSE);

        assertFirstReturned(ai.run());
        assertThat(ai.requests).hasSize(2);
    }

    @Test
    void tc10_routeCalls_sameAsChosenOutputAlone() {
        RoutingFakes.CountingProvider twice = new RoutingFakes.CountingProvider(
                p -> RouteResult.available(600, 2_000, "poly"));
        RoutingFakes.CountingProvider once = new RoutingFakes.CountingProvider(
                p -> RouteResult.available(600, 2_000, "poly"));

        new PlanPipeline(placeServicePlus(3), new Script(() -> SAME, () -> DIVERSE), RoutingFakes.service(twice), 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());
        new PlanPipeline(placeServicePlus(3), new Script(() -> DIVERSE), RoutingFakes.service(once), 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(once.calls).isNotEmpty();
        assertThat(twice.calls).hasSameSizeAs(once.calls);
    }

    /** TC-06 · AC-T139-3. */
    @Test
    void task139_tc06_fewerPacesThanDataAllows_secondCallUsed() {
        Script ai = new Script(() -> TWO_EACH, () -> DIVERSE);

        PipelineResult r = ai.run();

        assertThat(ai.requests).hasSize(2);
        assertDiverseReturned(r);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactlyInAnyOrder(OptionPace.values());
    }

    /** TC-07 · AC-T139-2. */
    @Test
    void task139_tc07_threePacesButNested_enoughPlaces_secondCallUsed() {
        Script ai = new Script(() -> NESTED, () -> DIVERSE);

        assertDiverseReturned(ai.run());
        assertThat(ai.requests).hasSize(2);
    }

    /** TC-08 · AC-T139-4: 5 địa điểm < 6. */
    @Test
    void task139_tc08_nested_notEnoughPlaces_oneCall_keepsThreePaces() {
        Script ai = new Script(() -> NESTED);

        PipelineResult r = ai.pipeline(placeService()).run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(ai.requests).hasSize(1);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactlyInAnyOrder(OptionPace.values());
    }

    /** TC-09 · AC-T139-5. */
    @Test
    void task139_tc09_morePacesWins_evenWithMoreReuse_tieKeepsFirst() {
        PipelineResult more = new Script(() -> TWO_EACH, () -> NESTED).run();
        assertThat(more.options()).hasSize(3);
        assertThat(placeSets(more)).contains(Set.copyOf(of("0201", "0202", "0204", "0206")));

        PlannerResponse alsoNested = options(of("0205", "0211", "0212", "0213"), of("0205", "0211", "0212"),
                of("0205", "0212"));
        Script tie = new Script(() -> NESTED, () -> alsoNested);
        assertThat(placeSets(tie.run())).contains(Set.copyOf(of("0201", "0202", "0204", "0206")));
        assertThat(tie.requests).hasSize(2);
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

    /** §6.2: 2 ngày, ngày 1 giữ 2 nơi ⇒ cần 6 + 2 = 8 địa điểm chưa giữ. */
    @Test
    void ac3_retainedPlacesNotCounted_oneCall() {
        PlannerResponse nested = new PlannerResponse(List.of(
                twoDays(of("0204", "0205"), of("0206", "0211", "0212", "0213")),
                twoDays(of("0204"), of("0206", "0211", "0212")), twoDays(of(), of("0206", "0211"))));
        PlanningInput in = input(9_000_000L, 2, DA_NANG).withRetained(List.of(
                retained(1, "0201", "14:00", "14:45", true, false),
                retained(1, "0202", "16:00", "17:00", true, false)));

        Script seven = new Script(() -> nested);
        seven.pipeline(placeServicePlus(4)).run(in, s -> { }, ids());
        assertThat(seven.requests).hasSize(1);

        Script eight = new Script(() -> nested, () -> nested);
        eight.pipeline(placeServicePlus(5)).run(in, s -> { }, ids());
        assertThat(eight.requests).hasSize(2);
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
        Script ai = new Script(() -> SAME, () -> DIVERSE);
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
