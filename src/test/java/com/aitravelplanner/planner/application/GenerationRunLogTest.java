package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.MockPlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerModelException;
import com.aitravelplanner.planner.application.GenerationRunLog.Attempt;
import com.aitravelplanner.planner.application.GenerationRunLog.Status;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static com.aitravelplanner.planner.application.PlanPipelineTest.day;
import static com.aitravelplanner.planner.application.PlanPipelineTest.oneOption;
import static com.aitravelplanner.planner.application.PlanPipelineTest.pipeline;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** TASK-037 · FR-T037-1 → 3 · TC-01 → TC-04: pipeline gom bản ghi cho từng lần gọi AI. */
class GenerationRunLogTest {

    @Test
    void tc01_firstCallSucceeds_oneSucceededAttemptWithModelPromptCandidatesOutputAndLatency() {
        PipelineResult r = pipeline(new MockPlannerModel()).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());

        assertThat(r.runLog().attempts()).hasSize(1);
        Attempt a = r.runLog().attempts().get(0);
        assertThat(a.attempt()).isEqualTo(1);
        assertThat(a.status()).isEqualTo(Status.SUCCEEDED);
        assertThat(a.promptVersion()).isEqualTo("mock");
        assertThat(a.modelId()).isEqualTo("mock");
        assertThat(a.candidatePlaceIds()).isNotEmpty().contains(place("0201"));
        assertThat(a.rawOutput()).isNotNull();
        assertThat(a.rawOutput().options()).hasSize(3);
        assertThat(a.error()).isNull();
        assertThat(a.latencyMs()).containsKeys("model", "loadingPlaceData", "validatingAndCosting", "total");
        assertThat(a.latencyMs().values()).allSatisfy(ms -> assertThat(ms).isNotNegative());
    }

    @Test
    void tc02_firstCallFailsRetryable_thenSucceeds_twoAttemptsFailedThenSucceeded() {
        MockPlannerModel real = new MockPlannerModel();
        AtomicInteger calls = new AtomicInteger();
        PlannerModel flaky = req -> {
            if (calls.incrementAndGet() == 1) {
                throw new PlannerModelException("http 503 UNAVAILABLE");
            }
            return real.plan(req);
        };

        PipelineResult r = pipeline(flaky).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());

        List<Attempt> attempts = r.runLog().attempts();
        assertThat(attempts).extracting(Attempt::attempt).containsExactly(1, 2);
        assertThat(attempts.get(0).status()).isEqualTo(Status.FAILED);
        assertThat(attempts.get(0).error()).isEqualTo("http 503 UNAVAILABLE");
        assertThat(attempts.get(0).rawOutput()).isNull();
        assertThat(attempts.get(0).latencyMs()).containsKey("model").doesNotContainKey("total");
        assertThat(attempts.get(1).status()).isEqualTo(Status.SUCCEEDED);
        assertThat(attempts.get(1).rawOutput()).isNotNull();
    }

    @Test
    void tc03_unknownPlaceId_recordedInRejectedOfSucceededAttempt() {
        UUID stranger = UUID.fromString("01900000-0000-7000-8000-0000000eff99");
        PlannerModel model = req -> oneOption(
                day(1, List.of(place("0201"), stranger), List.of()),
                day(2, List.of(place("0205")), List.of()));

        PipelineResult r = pipeline(model).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());

        // Ít nhịp hơn dữ liệu cho phép nên gọi thêm lần hai (TASK-139); ID bị loại nằm ở lần gọi được dùng.
        Attempt used = r.runLog().attempts().stream().filter(a -> a.latencyMs().containsKey("total")).findFirst()
                .orElseThrow();
        assertThat(used.rejected()).extracting(GenerationRunLog.Rejected::placeId).contains(stranger);
        assertThat(used.rejected()).filteredOn(x -> x.placeId().equals(stranger))
                .extracting(GenerationRunLog.Rejected::reason).containsExactly("unknown_place");
    }

    @Test
    void tc04_noValidOption_exceptionCarriesRunLog() {
        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class,
                () -> pipeline(new MockPlannerModel()).run(input(1_000_002L, 2, DA_NANG), s -> { }, ids()));

        assertThat(e.runLog()).isNotNull();
        // Lịch rỗng: không ra nhịp nào nên gọi thêm một lần (TASK-139 FR-T139-4).
        assertThat(e.runLog().attempts()).hasSize(2);
        assertThat(e.runLog().attempts().get(0).status()).isEqualTo(Status.SUCCEEDED);
    }

    @Test
    void tc04_aiDownEveryAttempt_exceptionCarriesAllFailedAttempts() {
        PlannerModel down = req -> {
            throw new PlannerModelException("io SocketTimeoutException");
        };

        PlanGenerationException e = catchThrowableOfType(PlanGenerationException.class,
                () -> pipeline(down).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids()));

        assertThat(e.failure()).isEqualTo(PlanGenerationException.Failure.AI_UNAVAILABLE);
        assertThat(e.runLog().attempts()).hasSize(2)
                .allSatisfy(a -> {
                    assertThat(a.status()).isEqualTo(Status.FAILED);
                    assertThat(a.error()).isEqualTo("io SocketTimeoutException");
                    assertThat(a.rawOutput()).isNull();
                });
    }
}
