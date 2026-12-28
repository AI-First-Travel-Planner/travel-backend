package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerModelException;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.planner.application.GenerationRunLog.Attempt;
import com.aitravelplanner.planner.application.GenerationRunLog.Status;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.PlanStage;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.routing.application.RoutingFakes;
import org.junit.jupiter.api.Test;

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
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TASK-041 §10 TC-5 → TC-10 — gọi AI thêm tối đa một lần khi các phương án quá giống nhau (FR-T041-2 → 6).
 * Chuyến 1 ngày Đà Nẵng: 5 địa điểm có thời lượng (…01, 02, 04, 05, 06) ≥ 2 × 1 + 2.
 */
class PlanPipelineDiversityTest {

    static final long SECOND = 1_000_000_000L;
    static final UUID FOREIGN = place("0299");

    /** Ba phương án cùng bộ {01, 02, 04, 06}, khác thứ tự. */
    static final PlannerResponse SAME = options(of("0201", "0202", "0204", "0206"), of("0202", "0201", "0204", "0206"),
            of("0204", "0202", "0201", "0206"));
    /** Mỗi cặp khác nhau từ 3 địa điểm; 4, 3, 2 nơi nên đủ ba nhịp đi mà không bị cắt (TASK-138). */
    static final PlannerResponse DIVERSE = options(of("0201", "0202", "0204", "0206"), of("0201", "0202", "0205"),
            of("0204", "0205"));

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
            return new PlanPipeline(placeService(), this, null, 15, 0L, Thread::sleep, () -> now);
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
                Set.copyOf(of("0201", "0202", "0205")), Set.copyOf(of("0204", "0205")));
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
        // Cặp 1–2 khác nhau 1 địa điểm ⇒ quá giống, nhưng lần 2 có nhiều phương án hợp lệ hơn.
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

        new PlanPipeline(placeService(), new Script(() -> SAME, () -> DIVERSE), RoutingFakes.service(twice), 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());
        new PlanPipeline(placeService(), new Script(() -> DIVERSE), RoutingFakes.service(once), 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(once.calls).isNotEmpty();
        assertThat(twice.calls).hasSameSizeAs(once.calls);
    }

    @Test
    void ac3_twoDaysFivePlaces_notEnough_oneCall() {
        DayChoice day2 = new DayChoice(2, of("0206"), List.of(), List.of());
        PlannerResponse same = new PlannerResponse(List.of(
                new OptionChoice(List.of(new DayChoice(1, of("0201", "0202"), List.of(), List.of()), day2)),
                new OptionChoice(List.of(new DayChoice(1, of("0202", "0201"), List.of(), List.of()), day2))));
        Script ai = new Script(() -> same);

        ai.run(input(9_000_000L, 2, DA_NANG));

        assertThat(ai.requests).hasSize(1);
    }

    @Test
    void ac3_retainedPlacesNotCounted_oneCall() {
        // 5 địa điểm trừ 2 đang giữ = 3 < 4.
        Script ai = new Script(() -> options(of("0204"), of("0205")));

        ai.run(input(9_000_000L, 1, DA_NANG).withRetained(List.of(
                retained(1, "0201", "14:00", "14:45", true, false),
                retained(1, "0202", "16:00", "17:00", true, false))));

        assertThat(ai.requests).hasSize(1);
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
