package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.application.PlanPipeline.RejectReason;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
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
                "interests", "usePopularPlaces", "transportMode", "candidates", "retained", "previousOptions");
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

        PipelineResult r = new PlanPipeline(PipelineFixtures.placeServicePlus(4), req -> v5, 15).run(in, s -> { }, ids());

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

        // Buổi của (ngày, địa điểm) trong từng phương án AI trả.
        List<java.util.Map<List<Object>, java.time.LocalTime>> slotStarts = new java.util.ArrayList<>();
        for (PlannerModel.OptionChoice c : slots.options()) {
            java.util.Map<List<Object>, java.time.LocalTime> bound = new java.util.HashMap<>();
            for (PlannerModel.DayChoice d : c.days()) {
                d.morning().forEach(id -> bound.put(List.of(d.dayIndex(), id), java.time.LocalTime.MIN));
                d.afternoon().forEach(id -> bound.put(List.of(d.dayIndex(), id), java.time.LocalTime.of(12, 0)));
                d.evening().forEach(id -> bound.put(List.of(d.dayIndex(), id), java.time.LocalTime.of(17, 0)));
            }
            slotStarts.add(bound);
        }
        // Phương án 1 của AI có 5 nơi nên là nhịp vừa phải, phương án 2 là nhịp thư giãn.
        assertThat(r.options()).extracting(GeneratedOption::pace)
                .containsExactlyInAnyOrder(OptionPace.BALANCED, OptionPace.RELAXED);
        int[] checked = {0, 0};
        List<List<Object>> replacedByCode = new java.util.ArrayList<>();
        for (GeneratedOption o : r.options()) {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            assertThat(new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty();
            int source = o.pace() == OptionPace.BALANCED ? 1 : 2;
            for (var d : o.plan().days()) {
                for (var a : d.activities()) {
                    java.time.LocalTime min = slotStarts.get(source - 1).get(List.of(d.dayIndex(), a.place().id()));
                    if (min == null) {
                        replacedByCode.add(List.of(source, d.dayIndex(), a.place().id()));
                        continue;
                    }
                    assertThat(a.startTime()).as("phương án %d ngày %d %s", source, d.dayIndex(), a.place().id())
                            .isAfterOrEqualTo(min);
                    if (min.getHour() >= 12) {
                        checked[min.getHour() == 17 ? 1 : 0]++;
                    }
                }
            }
        }
        // TASK-144: chỉ nơi lặp …0206 sáng ngày 2 của phương án 2 được thay, nên không có buổi do AI chọn.
        assertThat(replacedByCode).containsExactly(List.of(2, 2, PipelineFixtures.place("0205")));
        assertThat(checked[0]).as("hoạt động buổi chiều đã kiểm").isPositive();
        assertThat(checked[1]).as("hoạt động buổi tối đã kiểm").isPositive();
    }

    /**
     * TASK-040 §10 EVAL (rule 07, EVAL-02): đầu ra AI cố định {@code eval-order.json}, 1 ngày Đà Nẵng, 4 điểm buổi sáng
     * theo thứ tự vòng vèo ⇒ phương án hợp lệ, đi theo thứ tự ngắn nhất, tổng haversine của ngày nhỏ hơn thứ tự AI.
     */
    @Test
    void evalOrder_zigzagMorning_reorderedShorter_allValid() throws IOException {
        PlannerResponse zigzag = JSON.readValue(Path.of("evals/fixtures/planner/eval-order.json").toFile(),
                PlannerResponse.class);
        PlanningInput in = input(9_000_000L, 1, DA_NANG);
        java.util.Map<UUID, com.aitravelplanner.place.domain.Place> places = new java.util.HashMap<>();
        placeService().placesOf(DA_NANG).forEach(p -> places.put(p.id(), p));

        PipelineResult r = new PlanPipeline(placeService(), req -> zigzag, 15).run(in, s -> { }, ids());

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            assertThat(new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty();
            java.util.List<UUID> done = o.plan().days().get(0).activities().stream()
                    .sorted(java.util.Comparator.comparing(a -> a.startTime())).map(a -> a.place().id()).toList();
            java.util.List<UUID> ai = zigzag.options().get(0).days().get(0).morning();
            assertThat(done).containsExactly(PipelineFixtures.place("0206"), PipelineFixtures.place("0204"),
                    PipelineFixtures.place("0202"), PipelineFixtures.place("0201"));
            assertThat(haversine(done, places)).isLessThan(haversine(ai, places));
        });
    }

    /**
     * TASK-041 §10 EVAL (rule 07, EVAL-02): {@code eval-diversity.json}, 1 ngày Đà Nẵng, ba phương án AI cùng một
     * bộ địa điểm ⇒ gọi AI một lần, code thay nơi trùng: ba phương án hợp lệ, không cặp nào dùng lại quá nửa (AC-BE-22.8,
     * 23.15; TASK-144 Q3 (a)). Cạnh mỗi nơi AI
     * chọn có hai nơi cùng thời lượng chưa dùng.
     */
    @Test
    void evalDiversity_sameSets_oneCall_returnsDiverseOptions_allValid() throws IOException {
        var calls = JSON.readTree(Path.of("evals/fixtures/planner/eval-diversity.json").toFile()).get("calls");
        PlanningInput in = input(9_000_000L, 1, DA_NANG);
        int[] n = {0};
        PlannerModel model = req -> JSON.convertValue(calls.get(Math.min(n[0]++, calls.size() - 1)),
                PlannerResponse.class);

        PipelineResult r = new PlanPipeline(daNangWithNeighbours("0201", "0202", "0204", "0206"), model, 15).run(in, s -> { }, ids());

        assertThat(n[0]).isEqualTo(1);
        assertThat(r.options()).hasSize(3).allSatisfy(o -> {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            assertThat(new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty();
        });
        assertNoPairReusesMoreThanHalf(r);
    }

    /** Dữ liệu mẫu Đà Nẵng, cộng hai địa điểm cách mỗi nơi {@code ddss} khoảng 100, 200 m, cùng thời lượng. */
    private static com.aitravelplanner.place.application.PlaceService daNangWithNeighbours(String... ddss) {
        java.util.List<com.aitravelplanner.place.domain.Place> all = new java.util.ArrayList<>(
                new com.aitravelplanner.integrations.places.MockPlaceSource().placesOf(DA_NANG).stream()
                        .filter(q -> q.type() == com.aitravelplanner.place.domain.Place.PlaceType.ATTRACTION).toList());
        int n = 20;
        for (String near : ddss) {
            var p = all.stream().filter(q -> q.id().equals(PipelineFixtures.place(near))).findFirst().orElseThrow();
            for (int k = 1; k <= 2; k++) {
                all.add(PlanPipelinePaceTest.attraction(PipelineFixtures.place("02" + ++n),
                        p.coordinates().lat().doubleValue() + 0.001 * k, p.coordinates().lng().doubleValue(),
                        p.visitDuration().minutes(),
                        p.interestTags()));
            }
        }
        return PlanPipelinePaceTest.placeServiceWith(all);
    }

    /**
     * TASK-042 §10 EVAL (rule 07, EVAL-02): {@code eval-gaps.json}, 2 ngày Đà Nẵng, Hội An, mỗi ngày trống 180 phút trước 12:00
     * và có địa điểm dự phòng vừa ⇒ phương án hợp lệ, không còn khoảng trống từ 120 phút (AC-BE-23.10).
     */
    @Test
    void evalGaps_extraFillsMorningGap_noGapFrom120Minutes_allValid() throws IOException {
        PlannerResponse gaps = JSON.readValue(Path.of("evals/fixtures/planner/eval-gaps.json").toFile(),
                PlannerResponse.class);
        PlanningInput in = input(9_000_000L, 2, DA_NANG, PipelineFixtures.HOI_AN);

        PipelineResult r = new PlanPipeline(placeService(), req -> gaps, 15).run(in, s -> { }, ids());

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            assertThat(new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty();
            assertThat(o.plan().days()).hasSize(2).allSatisfy(d -> {
                assertThat(d.activities()).hasSize(3);
                for (int i = 1; i < d.activities().size(); i++) {
                    long gap = java.time.Duration.between(d.activities().get(i - 1).endTime(),
                            d.activities().get(i).startTime()).toMinutes() - 15;
                    assertThat(gap).as("ngày %d, khoảng %d", d.dayIndex(), i).isLessThan(120);
                }
            });
        });
    }

    /**
     * TASK-104 §10 EVAL (rule 07, EVAL-02): {@code eval-day-end.json}, 2 ngày, mỗi ngày hết lịch lúc 13:30 và có địa điểm
     * dự phòng vừa ⇒ phương án hợp lệ, không ngày nào hết lịch trước 15:00 (AC-BE-23.11).
     */
    @Test
    void evalDayEnd_extraFillsAfternoon_noDayEndsBefore1500_allValid() throws IOException {
        PlannerResponse early = JSON.readValue(Path.of("evals/fixtures/planner/eval-day-end.json").toFile(),
                PlannerResponse.class);
        PlanningInput in = input(9_000_000L, 2, DA_NANG, PipelineFixtures.HOI_AN);

        PipelineResult r = new PlanPipeline(placeService(), req -> early, 15).run(in, s -> { }, ids());

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            assertThat(new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty();
            assertThat(o.plan().days()).hasSize(2).allSatisfy(d -> {
                assertThat(d.activities()).hasSize(4);
                assertThat(d.activities().get(3).endTime()).as("ngày %d", d.dayIndex())
                        .isAfterOrEqualTo(java.time.LocalTime.of(15, 0));
            });
        });
    }

    /**
     * BUG-012 EVAL (rule 07, EVAL-02): {@code eval-repeat.json}, 3 ngày, AI chọn một địa điểm cho cả 3 ngày ⇒ phương án
     * hợp lệ, không địa điểm nào lặp, ngày nào cũng có hoạt động.
     */
    @Test
    void evalRepeat_samePlaceEveryDay_noPlaceRepeated_allValid() throws IOException {
        PlannerResponse repeat = JSON.readValue(Path.of("evals/fixtures/planner/eval-repeat.json").toFile(),
                PlannerResponse.class);
        PlanningInput in = input(9_000_000L, 3, DA_NANG);

        PipelineResult r = new PlanPipeline(placeService(), req -> repeat, 15).run(in, s -> { }, ids());

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            assertThat(new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty();
            assertThat(o.plan().days()).hasSize(3).allSatisfy(d -> assertThat(d.activities()).isNotEmpty());
            assertThat(o.plan().days()).flatExtracting(d -> d.activities()).extracting(a -> a.place().id())
                    .doesNotHaveDuplicates();
        });
    }

    /**
     * TASK-105 §10 EVAL (rule 07, EVAL-02): {@code eval-catalog.json}, 2 ngày, địa điểm dự phòng AI đều trùng địa điểm đã
     * chọn ⇒ bù từ danh mục, phương án hợp lệ, không địa điểm lặp, không ngày nào hết lịch trước 15:00 (AC-BE-23.12).
     */
    @Test
    void evalCatalog_extrasAllUsed_filledFromCatalog_noDayEndsBefore1500_allValid() throws IOException {
        PlannerResponse few = JSON.readValue(Path.of("evals/fixtures/planner/eval-catalog.json").toFile(),
                PlannerResponse.class);
        PlanningInput in = input(9_000_000L, 2, DA_NANG, PipelineFixtures.HOI_AN);
        PlanPipeline pipeline = new PlanPipeline(placeService(), req -> few, 15);
        pipeline.setCatalogFill(true);

        PipelineResult r = pipeline.run(in, s -> { }, ids());

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            assertThat(new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty();
            assertThat(o.plan().days()).flatExtracting(d -> d.activities()).extracting(a -> a.place().id())
                    .doesNotHaveDuplicates();
            assertThat(o.plan().days()).hasSize(2).allSatisfy(d -> {
                assertThat(d.activities()).hasSize(4);
                assertThat(d.activities().get(3).endTime()).as("ngày %d", d.dayIndex())
                        .isAfterOrEqualTo(java.time.LocalTime.of(15, 0));
            });
        });
    }

    /**
     * TASK-138 §10 EVAL (rule 07, EVAL-02): {@code eval-pace.json}, 3 ngày, AI cho cả ba phương án 4 nơi mỗi ngày như đầu
     * ra v11 thật ⇒ ba phương án mang ba nhịp, không ngày nào vượt trần, tổng đạt mức tối thiểu, đều qua bộ kiểm.
     */
    @Test
    void evalPace_threeEquallyFullOptions_becomeThreePaces_allValid() throws IOException {
        var root = JSON.readTree(Path.of("evals/fixtures/planner/eval-pace.json").toFile());
        PlannerResponse full = new PlannerResponse(JSON.convertValue(root.get("options"),
                JSON.getTypeFactory().constructCollectionType(java.util.List.class, PlannerModel.OptionChoice.class)));
        PlanningInput in = input(9_000_000L, 3, DA_NANG);

        PipelineResult r = new PlanPipeline(PlanPipelinePaceTest.placeServiceWith(places(root)), req -> full, 15)
                .run(in, s -> { }, ids());

        java.util.Map<OptionPace, Integer> cap = java.util.Map.of(OptionPace.PACKED, 4, OptionPace.BALANCED, 3,
                OptionPace.RELAXED, 2);
        // §6.3, 3 ngày thường: packed từ 11 nơi, balanced từ 8 nơi.
        java.util.Map<OptionPace, Integer> least = java.util.Map.of(OptionPace.PACKED, 11, OptionPace.BALANCED, 8,
                OptionPace.RELAXED, 3);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactlyInAnyOrder(OptionPace.values());
        assertThat(r.options()).allSatisfy(o -> {
            var perDay = PlanPipelinePaceTest.perDay(o);
            assertThat(perDay).as(o.pace().value()).allMatch(n -> n <= cap.get(o.pace()));
            assertThat(perDay.stream().mapToInt(Integer::intValue).sum()).as(o.pace().value())
                    .isGreaterThanOrEqualTo(least.get(o.pace()));
            assertThat(new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty();
        });
    }

    /**
     * TASK-139 §10 EVAL (rule 07, EVAL-02): {@code eval-pace-reuse.json}, 3 ngày, đủ địa điểm. Đầu ra đủ ba nhịp nhưng
     * phương án 2, 3 nằm trọn trong phương án 1 ⇒ gọi AI một lần, code thay nơi trùng: ba nhịp, không cặp nào dùng lại
     * quá nửa, đều qua bộ kiểm (AC-BE-22.9, 23.15; TASK-144).
     */
    @Test
    void evalPaceReuse_sparserOptionsInsideDenser_oneCall_replacedByCode_allValid() throws IOException {
        var root = JSON.readTree(Path.of("evals/fixtures/planner/eval-pace-reuse.json").toFile());
        PlanningInput in = input(9_000_000L, 3, DA_NANG);
        int[] n = {0};
        PlannerModel model = req -> JSON.convertValue(root.get("calls").get(Math.min(n[0]++, 1)),
                PlannerResponse.class);

        PipelineResult r = new PlanPipeline(PlanPipelinePaceTest.placeServiceWith(places(root)), model, 15)
                .run(in, s -> { }, ids());

        assertThat(n[0]).isEqualTo(1);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactlyInAnyOrder(OptionPace.values());
        assertThat(r.options()).allSatisfy(o -> assertThat(
                new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty());
        assertNoPairReusesMoreThanHalf(r);
    }

    /**
     * TASK-140 §10 EVAL (rule 07, EVAL-02): {@code eval-pace-order.json}, 2 ngày, AI trả phương án thưa trước, dày sau;
     * phương án dày vượt ngân sách ⇒ {@code rank} vẫn theo nhịp, dày trước (AC-BE-32.10, AC-BE-32.11).
     */
    @Test
    void evalPaceOrder_sparseFirst_packedOverBudget_rankedByPace_allValid() throws IOException {
        var root = JSON.readTree(Path.of("evals/fixtures/planner/eval-pace-order.json").toFile());
        PlannerResponse sparseFirst = new PlannerResponse(JSON.convertValue(root.get("options"),
                JSON.getTypeFactory().constructCollectionType(List.class, PlannerModel.OptionChoice.class)));
        PlanningInput in = input(root.get("budgetVnd").asLong(), 2, DA_NANG);

        PipelineResult r = new PlanPipeline(PlanPipelinePaceTest.placeServiceWith(places(root)), req -> sparseFirst, 15)
                .run(in, s -> { }, ids());

        assertThat(r.options()).extracting(GeneratedOption::rank).containsExactly(1, 2, 3);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactly(OptionPace.values());
        assertThat(r.options()).extracting(o -> o.costEstimate().isOverBudget()).containsExactly(true, false, false);
        assertThat(r.options()).allSatisfy(o -> {
            assertThat(o.kind()).isEqualTo(GeneratedOption.Kind.VALID);
            assertThat(o.costEstimate().overBudgetVnd())
                    .isEqualTo(Math.max(0, o.costEstimate().totalVnd() - in.budgetVnd()));
            assertThat(new PlanValidator().validate(in.toFrame(), o.plan()).violations()).isEmpty();
        });
    }

    private static java.util.List<com.aitravelplanner.place.domain.Place> places(
            com.fasterxml.jackson.databind.JsonNode root) {
        java.util.List<com.aitravelplanner.place.domain.Place> places = new java.util.ArrayList<>();
        root.get("places").forEach(p -> {
            var place = PlanPipelinePaceTest.attraction(UUID.fromString(p.get("id").asText()),
                    p.get("lat").asDouble(), p.get("lng").asDouble(), p.get("visitMinutes").asInt(),
                    java.util.List.of(JSON.convertValue(p.get("interestTag"),
                            com.aitravelplanner.common.domain.Interest.class)));
            places.add(p.has("ticketVnd") ? PlanPipelineTest.priced(place, p.get("ticketVnd").asLong()) : place);
        });
        return places;
    }

    /** Số nơi chung của mỗi cặp không quá một nửa số nơi của phương án ít nơi hơn (TASK-139 FR-T139-3). */
    private static void assertNoPairReusesMoreThanHalf(PipelineResult r) {
        java.util.List<java.util.Set<UUID>> sets = r.options().stream()
                .map(o -> o.plan().days().stream().flatMap(d -> d.activities().stream()).map(a -> a.place().id())
                        .collect(java.util.stream.Collectors.toSet()))
                .toList();
        for (int i = 0; i < sets.size(); i++) {
            for (int j = i + 1; j < sets.size(); j++) {
                long common = sets.get(i).stream().filter(sets.get(j)::contains).count();
                assertThat(2 * common).as("cặp %d-%d", i + 1, j + 1)
                        .isLessThanOrEqualTo(Math.min(sets.get(i).size(), sets.get(j).size()));
            }
        }
    }

    /** Tổng quãng đường đường chim bay (mét) qua các địa điểm theo thứ tự. */
    static double haversine(java.util.List<UUID> ids, java.util.Map<UUID, com.aitravelplanner.place.domain.Place> places) {
        double total = 0;
        for (int i = 1; i < ids.size(); i++) {
            var a = places.get(ids.get(i - 1)).coordinates();
            var b = places.get(ids.get(i)).coordinates();
            double lat1 = Math.toRadians(a.lat().doubleValue());
            double lat2 = Math.toRadians(b.lat().doubleValue());
            double dLat = lat2 - lat1;
            double dLng = Math.toRadians(b.lng().doubleValue() - a.lng().doubleValue());
            double h = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin(dLng / 2), 2);
            total += 2 * 6_371_000 * Math.asin(Math.sqrt(h));
        }
        return total;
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

    /** Kết quả chạy {@code eval-own-place.json} và mọi yêu cầu đã gửi AI, dạng JSON còn nguyên id. */
    private record OwnPlaceRun(PipelineResult result, com.aitravelplanner.planner.domain.RetainedActivity own,
                               PlanningInput input, List<String> requests, com.fasterxml.jackson.databind.JsonNode place) {
    }

    private static OwnPlaceRun runOwnPlace() throws IOException {
        var fixture = JSON.readTree(Path.of("evals/fixtures/planner/eval-own-place.json").toFile());
        var p = fixture.get("place");
        var place = PipelineFixtures.ownPlace(1, com.aitravelplanner.place.domain.Place.PlaceType.ATTRACTION, DA_NANG,
                p.get("name").asText(), p.get("address").asText(), p.get("lat").asText(), p.get("lng").asText());
        assertThat(place.id()).hasToString(p.get("id").asText());
        var own = PipelineFixtures.retainedOwn(2, place, "18:00", "19:30");
        PlanningInput in = input(9_000_000L, 2, DA_NANG).withRetained(List.of(own));
        List<String> requests = new java.util.ArrayList<>();
        PlannerModel model = req -> {
            try {
                requests.add(JSON.writeValueAsString(req));
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
            return response(fixture.get("calls").get(requests.size() - 1));
        };
        return new OwnPlaceRun(new PlanPipeline(placeService(), model, 15).run(in, s -> { }, ids()), own, in, requests, p);
    }

    /** Mã không phải UUID thành {@code null}, như adapter đọc mã không có trong bảng (TASK-117). */
    private static PlannerResponse response(com.fasterxml.jackson.databind.JsonNode call) {
        return new PlannerResponse(call.get("options").valueStream().map(o -> new PlannerModel.OptionChoice(
                o.get("days").valueStream().map(d -> new PlannerModel.DayChoice(d.get("dayIndex").asInt(),
                        codes(d.get("morning")), codes(d.get("afternoon")), codes(d.get("evening")),
                        codes(d.get("extra")))).toList())).toList());
    }

    private static List<UUID> codes(com.fasterxml.jackson.databind.JsonNode slot) {
        List<UUID> out = new java.util.ArrayList<>();
        slot.forEach(x -> out.add(x.asText().startsWith("0190") ? UUID.fromString(x.asText()) : null));
        return out;
    }

    /**
     * TASK-179 TC-06 (rule 07, AC-AI-02.8): {@code eval-own-place.json}, tạo lại có nơi tự thêm và có gọi AI lần hai ⇒ không
     * yêu cầu nào chứa tên, địa chỉ, toạ độ, id của nơi đó; phương án vẫn có nơi đó.
     */
    @Test
    void evalOwnPlace_noRequestHasNameAddressCoordinatesOrId_optionKeepsPlace() throws IOException {
        OwnPlaceRun run = runOwnPlace();

        assertThat(run.requests()).hasSize(2).allSatisfy(json -> {
            assertThat(json).doesNotContain(run.place().get("name").asText(), "cô Ba", run.place().get("address").asText(),
                    run.place().get("lat").asText(), run.place().get("lng").asText(), run.place().get("id").asText());
            var retained = JSON.readTree(json).get("retained");
            assertThat(retained).hasSize(1);
            assertThat(retained.get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("dayIndex", "date",
                    "placeId", "startTime", "endTime", "label");
            assertThat(retained.get(0).get("placeId").isNull()).isTrue();
            assertThat(retained.get(0).get("label").asText()).isEqualTo("Nơi tự thêm");
            assertThat(retained.get(0).get("dayIndex").asInt()).isEqualTo(2);
            assertThat(retained.get(0).get("startTime").asText()).isEqualTo("18:00");
            assertThat(retained.get(0).get("endTime").asText()).isEqualTo("19:30");
        });
        assertThat(run.result().options()).isNotEmpty().allSatisfy(o -> assertThat(o.plan().days().get(1).activities())
                .filteredOn(run.own()::matches).hasSize(1));
    }

    /** TASK-179 TC-07 (rule 07, EVAL-03): AI trả nhãn chung như một nơi ⇒ loại như ID lạ, phần còn lại hợp lệ. */
    @Test
    void evalOwnPlace_labelReturnedAsPlace_rejected_restValid() throws IOException {
        OwnPlaceRun run = runOwnPlace();

        assertThat(run.result().rejected()).extracting(PlanPipeline.RejectedPlace::dayIndex).containsExactly(1, 2);
        assertThat(run.result().rejected()).extracting(PlanPipeline.RejectedPlace::reason)
                .containsOnly(RejectReason.UNKNOWN_PLACE);
        assertThat(run.result().options()).hasSize(1).allSatisfy(o -> {
            assertThat(new PlanValidator().validate(run.input().toFrame(), o.plan(), run.input().retained())
                    .violations()).isEmpty();
            assertThat(o.plan().days()).flatExtracting(d -> d.activities()).filteredOn(a -> !a.isRetained())
                    .extracting(a -> a.place().id()).containsExactly(PipelineFixtures.place("0201"),
                            PipelineFixtures.place("0205"), PipelineFixtures.place("0202"));
        });
    }
}
