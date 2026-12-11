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
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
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
                "interests", "usePopularPlaces", "transportMode", "candidates", "retained");
    }

    /**
     * TASK-023 (rule 07, eval tất định): cùng đầu ra AI cố định, chuyến đi có hoạt động giữ lại. AI chọn lại địa điểm
     * đã giữ (…0201 ngày 1, …0205 ngày 2) và một ID lạ ⇒ ID trùng và ID lạ bị loại, mọi phương án còn nguyên hoạt động
     * giữ lại.
     */
    @Test
    void evalRegenerate_duplicateAndForeignIdsRejected_retainedIntactInEveryOption() {
        var pinned = retained(1, "0201", "15:00", "15:45", true, false);
        var edited = retained(2, "0205", "13:00", "14:00", false, true);
        PlanningInput in = input(9_000_000L, 2, DA_NANG).withRetained(java.util.List.of(pinned, edited));

        PipelineResult r = new PlanPipeline(placeService(), req -> fixture, 15).run(in, s -> { }, ids());

        assertThat(r.rejected()).extracting(PlanPipeline.RejectedPlace::reason)
                .containsOnly(RejectReason.UNKNOWN_PLACE, RejectReason.DUPLICATE_RETAINED)
                .contains(RejectReason.UNKNOWN_PLACE, RejectReason.DUPLICATE_RETAINED);
        assertThat(r.options()).hasSize(2).allSatisfy(o -> {
            var all = o.plan().days().stream().flatMap(d -> d.activities().stream()).toList();
            assertThat(all).filteredOn(pinned::matches).hasSize(1);
            assertThat(all).filteredOn(edited::matches).hasSize(1);
            assertThat(all).extracting(a -> a.place().id()).doesNotContain(FOREIGN);
            assertThat(all).filteredOn(a -> a.place().id().equals(pinned.placeId())).hasSize(1);
            assertThat(all).filteredOn(a -> a.place().id().equals(edited.placeId())).hasSize(1);
        });
    }

    /**
     * TASK-024 TC-10 (rule 07, EVAL-02): đầu ra AI làm đúng prompt v5 ({@code eval-regenerate.json}) ⇒ 3 phương án
     * hợp lệ, mỗi phương án còn nguyên hoạt động giữ lại, không địa điểm nào bị loại vì trùng.
     */
    @Test
    void evalRegenerate_aiFollowsV5_threeValidOptions_noDuplicateRejected() throws IOException {
        PlannerResponse v5 = JSON.readValue(Path.of("evals/fixtures/planner/eval-regenerate.json").toFile(),
                PlannerResponse.class);
        var pinned = retained(1, "0201", "09:00", "09:45", true, false);
        PlanningInput in = input(9_000_000L, 2, DA_NANG).withRetained(java.util.List.of(pinned));

        PipelineResult r = new PlanPipeline(placeService(), req -> v5, 15).run(in, s -> { }, ids());

        assertThat(r.rejected()).extracting(PlanPipeline.RejectedPlace::reason)
                .doesNotContain(RejectReason.DUPLICATE_RETAINED);
        assertThat(r.options()).hasSize(3).allSatisfy(o -> {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            var all = o.plan().days().stream().flatMap(d -> d.activities().stream()).toList();
            assertThat(all).filteredOn(pinned::matches).hasSize(1);
            assertThat(all).filteredOn(a -> a.place().id().equals(pinned.placeId())).hasSize(1);
        });
    }

    /**
     * TASK-039 §10 EVAL (rule 07, EVAL-02): đầu ra AI cố định {@code eval-slots.json}, 2 ngày Đà Nẵng có địa điểm ở cả
     * ba buổi ⇒ mọi phương án hợp lệ; hoạt động buổi chiều bắt đầu từ 12:00, buổi tối từ 17:00 (AC-BE-23.8).
     */
    @Test
    void evalSlots_afternoonFrom1200_eveningFrom1700_allValid() throws IOException {
        PlannerResponse slots = JSON.readValue(Path.of("evals/fixtures/planner/eval-slots.json").toFile(),
                PlannerResponse.class);
        PlanningInput in = input(9_000_000L, 2, DA_NANG);

        PipelineResult r = new PlanPipeline(placeService(), req -> slots, 15).run(in, s -> { }, ids());

        // Buổi của (ngày, địa điểm) theo fixture; fixture giữ một buổi cho mỗi cặp ở mọi phương án.
        java.util.Map<java.util.List<Object>, java.time.LocalTime> bound = new java.util.HashMap<>();
        for (PlannerModel.OptionChoice c : slots.options()) {
            for (PlannerModel.DayChoice d : c.days()) {
                d.afternoon().forEach(id -> bound.put(java.util.List.of(d.dayIndex(), id),
                        java.time.LocalTime.of(12, 0)));
                d.evening().forEach(id -> bound.put(java.util.List.of(d.dayIndex(), id),
                        java.time.LocalTime.of(17, 0)));
            }
        }
        assertThat(r.options()).hasSize(2);
        int[] checked = {0, 0};
        for (GeneratedOption o : r.options()) {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            assertThat(new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty();
            for (var d : o.plan().days()) {
                for (var a : d.activities()) {
                    java.time.LocalTime min = bound.get(java.util.List.of(d.dayIndex(), a.place().id()));
                    if (min != null) {
                        assertThat(a.startTime()).as("ngày %d %s", d.dayIndex(), a.place().id())
                                .isAfterOrEqualTo(min);
                        checked[min.getHour() == 17 ? 1 : 0]++;
                    }
                }
            }
        }
        assertThat(checked[0]).as("hoạt động buổi chiều đã kiểm").isPositive();
        assertThat(checked[1]).as("hoạt động buổi tối đã kiểm").isPositive();
    }

    /**
     * TASK-024 TC-11 (rule 07): mock biết hoạt động giữ lại ⇒ không chọn lại địa điểm đã giữ, không còn lý do
     * {@code DUPLICATE_RETAINED}; mọi phương án còn nguyên hai hoạt động giữ lại và có địa điểm AI chọn.
     */
    @Test
    void evalRegenerate_mockAwareOfRetained_noDuplicateRejected() {
        var pinned = retained(1, "0201", "09:00", "09:45", true, false);
        var edited = retained(2, "0204", "14:00", "15:30", false, true);
        PlanningInput in = input(9_000_000L, 2, DA_NANG).withRetained(java.util.List.of(pinned, edited));

        PipelineResult r = new PlanPipeline(placeService(), new com.aitravelplanner.integrations.ai.MockPlannerModel(),
                15).run(in, s -> { }, ids());

        assertThat(r.rejected()).extracting(PlanPipeline.RejectedPlace::reason)
                .doesNotContain(RejectReason.DUPLICATE_RETAINED);
        assertThat(r.options()).isNotEmpty().allSatisfy(o -> {
            var all = o.plan().days().stream().flatMap(d -> d.activities().stream()).toList();
            assertThat(all).filteredOn(pinned::matches).hasSize(1);
            assertThat(all).filteredOn(edited::matches).hasSize(1);
            assertThat(all).filteredOn(a -> !a.isRetained()).isNotEmpty();
        });
    }
}
