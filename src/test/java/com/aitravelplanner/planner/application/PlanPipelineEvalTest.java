package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.application.PlanPipeline.RejectReason;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.TRIP;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Eval tất định TASK-011 (rule 07): EVAL-02, EVAL-03, AC-BE-22.7, AC-AI-02.1. Đầu ra AI cố định đọc từ
 * {@code evals/fixtures/planner/eval-foreign-id.json}.
 */
class PlanPipelineEvalTest {

    static final UUID FOREIGN = UUID.fromString("01900000-0000-7000-8000-0000000e0299");
    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    static PlannerResponse fixture;

    @BeforeAll
    static void load() throws IOException {
        fixture = JSON.readValue(Path.of("evals/fixtures/planner/eval-foreign-id.json").toFile(),
                PlannerResponse.class);
    }

    static PipelineResult run(PlannerModel model) {
        return new PlanPipeline(placeService(), model, 15).run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());
    }

    @Test
    void eval03_foreignIdRejectedWithReason_neverInAnyOption() {
        PipelineResult r = run(req -> fixture);

        assertThat(r.rejected()).singleElement().satisfies(x -> {
            assertThat(x.placeId()).isEqualTo(FOREIGN);
            assertThat(x.dayIndex()).isEqualTo(1);
            assertThat(x.reason()).isEqualTo(RejectReason.UNKNOWN_PLACE);
        });
        assertThat(r.options()).isNotEmpty();
        assertThat(r.options()).flatExtracting(o -> o.plan().days())
                .flatExtracting(d -> d.activities())
                .extracting(a -> a.place().id())
                .doesNotContain(FOREIGN);
    }

    @Test
    void eval03_malformedIdFromModel_rejected_restKept() {
        UUID known = UUID.fromString("01900000-0000-7000-8000-0000000e0201");
        PlannerModel.DayChoice day1 = new PlannerModel.DayChoice(1, java.util.Arrays.asList(null, known),
                java.util.List.of(), java.util.List.of());
        PlannerModel.DayChoice day2 = new PlannerModel.DayChoice(2, java.util.List.of(known), java.util.List.of(),
                java.util.List.of());
        PipelineResult r = run(req -> new PlannerResponse(java.util.List.of(
                new PlannerModel.OptionChoice(java.util.List.of(day1, day2)))));

        assertThat(r.rejected()).singleElement()
                .satisfies(x -> assertThat(x.reason()).isEqualTo(RejectReason.UNKNOWN_PLACE));
        assertThat(r.options()).hasSize(1);
    }

    @Test
    void nonRetryableModelError_calledOnce() {
        int[] calls = {0};

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> run(req -> {
            calls[0]++;
            throw new PlannerModel.PlannerModelException("http 403", false);
        })).isInstanceOf(PlanGenerationException.class);
        assertThat(calls[0]).isEqualTo(1);
    }

    @Test
    void eval02_everyValidOptionHasNoViolation_aiSelfReportedFlagIgnored() {
        PlanningInput in = input(9_000_000L, 2, DA_NANG);
        PipelineResult r = run(req -> fixture);

        assertThat(r.options()).allSatisfy(o -> {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            PlanValidator.ValidationResult v = new PlanValidator().validate(in.toFrame(), o.plan());
            assertThat(v.violations()).isEmpty();
            assertThat(v.isValid()).isTrue();
        });
    }

    @Test
    void sameInputSameAiOutput_identicalOptions() {
        assertThat(run(req -> fixture)).isEqualTo(run(req -> fixture));
    }

    @Test
    void requestToAi_hasNoPersonalOrAccountData() throws IOException {
        PlannerRequest[] captured = new PlannerRequest[1];
        run(req -> {
            captured[0] = req;
            return fixture;
        });

        String json = JSON.writeValueAsString(captured[0]);
        assertThat(json).doesNotContain(TRIP.toString()).doesNotContain("@").doesNotContainIgnoringCase("email")
                .doesNotContainIgnoringCase("account").doesNotContain("\"age\"").doesNotContain("travelStyle");
        assertThat(JSON.readTree(json).fieldNames()).toIterable().containsExactlyInAnyOrder(
                "destinations", "startDate", "endDate", "calendarDays", "days", "budgetVnd", "travelerCount",
                "interests", "usePopularPlaces", "transportMode", "candidates");
    }
}
