package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.MockPlannerModel;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-015 §5b · bản chụp {@code plan_option.snapshot} theo {@code itinerary-api.md} §3.2 → §3.5, §3.8. */
class PlanOptionSnapshotFactoryTest {

    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Test
    void snapshot_hasPlanOptionFieldsInContractShape() throws Exception {
        PlanningInput in = input(9_000_000L, 2, DA_NANG);
        // Phương án đầu của mock (bắt đầu từ 0201); hạng của nó đổi theo số nơi của các phương án khác (TASK-138).
        GeneratedOption option = new PlanPipeline(placeService(), new MockPlannerModel(), 15)
                .run(in, s -> { }, ids()).options().stream()
                .filter(o -> o.plan().days().get(0).activities().get(0).place().id()
                        .equals(PipelineFixtures.place("0201"))).findFirst().orElseThrow();
        Map<UUID, Place> places = new LinkedHashMap<>();
        new MockPlaceSource().placesOf(DA_NANG).forEach(p -> places.put(p.id(), p));

        JsonNode root = JSON.readTree(new PlanOptionSnapshotFactory(JSON).toJson(option, in, places));

        assertThat(root.fieldNames()).toIterable().containsExactlyInAnyOrder("violations", "calendarDays",
                "timezone", "days", "unscheduledSuggestions", "lodgingOptions", "costEstimate", "pace");
        // TASK-115 TC-10: có nơi mẫu 0201 (có ảnh) nhưng bản chụp không giữ ảnh.
        assertThat(root.findValues("coverPhoto")).isNotEmpty().allMatch(JsonNode::isNull);
        assertThat(root.get("violations").isEmpty()).isTrue();
        assertThat(root.get("calendarDays").asInt()).isEqualTo(2);
        // TASK-028: lưu trú theo điểm đến (mock Đà Nẵng: 0207 rating 4.3 trước 0208 chưa có rating).
        JsonNode lodgingOptions = root.get("lodgingOptions");
        assertThat(lodgingOptions).hasSize(1);
        assertThat(lodgingOptions.get(0).get("destinationId").asText()).isEqualTo(DA_NANG.toString());
        JsonNode choices = lodgingOptions.get(0).get("choices");
        assertThat(choices).hasSize(2);
        assertThat(choices.get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("rank", "place", "distance",
                "isUsedForCost");
        assertThat(choices.get(0).get("rank").asInt()).isEqualTo(1);
        assertThat(choices.get(0).get("place").get("id").asText()).isEqualTo("01900000-0000-7000-8000-0000000e0207");
        assertThat(choices.get(0).get("isUsedForCost").asBoolean()).isTrue();
        assertThat(choices.get(1).get("place").get("id").asText()).isEqualTo("01900000-0000-7000-8000-0000000e0208");
        assertThat(choices.get(1).get("isUsedForCost").asBoolean()).isFalse();
        assertThat(choices.get(0).get("distance").get("meters").isNull()).isTrue();
        assertThat(choices.get(0).get("distance").get("status").asText()).isEqualTo("unknown");

        JsonNode day = root.get("days").get(0);
        assertThat(day.fieldNames()).toIterable().containsExactlyInAnyOrder("date", "dayIndex", "destinationId",
                "isIntercityTravelDay", "activities", "legs", "diningOptions");
        assertThat(day.get("date").asText()).isEqualTo("2026-12-08");
        assertThat(day.get("dayIndex").asInt()).isEqualTo(1);
        // TASK-141: 0209 (có giá) là trưa, 0210 (chưa có giá) là tối; hạng tính trong từng bữa; cả hai dùng tính tiền.
        JsonNode dining = day.get("diningOptions");
        assertThat(dining).hasSize(2);
        assertThat(dining.get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("meal", "rank", "isSelected",
                "place", "isUsedForCost");
        assertThat(dining.get(0).get("meal").asText()).isEqualTo("lunch");
        assertThat(dining.get(0).get("place").get("id").asText()).isEqualTo("01900000-0000-7000-8000-0000000e0209");
        assertThat(dining.get(0).get("isSelected").asBoolean()).isTrue();
        assertThat(dining.get(0).get("isUsedForCost").asBoolean()).isTrue();
        assertThat(dining.get(1).get("meal").asText()).isEqualTo("dinner");
        assertThat(dining.get(1).get("rank").asInt()).isEqualTo(1);
        assertThat(dining.get(1).get("isUsedForCost").asBoolean()).isTrue();

        JsonNode act = day.get("activities").get(0);
        assertThat(act.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "date", "startTime", "endTime",
                "place", "isPinned", "isManuallyEdited", "warnings");
        assertThat(act.get("startTime").asText()).isEqualTo("08:00");
        assertThat(act.get("isPinned").asBoolean()).isFalse();
        assertThat(act.get("place").get("id").asText()).isEqualTo("01900000-0000-7000-8000-0000000e0201");

        // Địa điểm 02 chưa biết giờ mở cửa ⇒ cảnh báo opening_hours_unknown trên hoạt động của nó.
        JsonNode second = day.get("activities").get(1);
        assertThat(second.get("warnings").get(0).get("type").asText()).isEqualTo("opening_hours_unknown");
        assertThat(second.get("warnings").get(0).get("relatedActivityId").isNull()).isTrue();

        // Địa điểm 03 thiếu thời lượng ⇒ gợi ý chưa xếp giờ, date = null.
        JsonNode unscheduled = root.get("unscheduledSuggestions").get(0);
        assertThat(unscheduled.get("reason").asText()).isEqualTo("visit_duration_unknown");
        assertThat(unscheduled.get("date").isNull()).isTrue();
        assertThat(unscheduled.get("place").get("id").asText()).isEqualTo("01900000-0000-7000-8000-0000000e0203");

        JsonNode cost = root.get("costEstimate");
        assertThat(cost.fieldNames()).toIterable().containsExactlyInAnyOrder("isEstimate", "totalVnd", "budgetVnd",
                "isOverBudget", "overBudgetVnd", "isIncomplete", "notIncluded", "travelerCountUsed",
                "isTravelerCountAssumed", "categories", "calculatedAt");
        // TASK-028: lưu trú hạng 1 có giá 600.000/phòng/đêm, 2 người = 1 phòng, 1 đêm; quán tối chưa có giá.
        assertThat(cost.get("notIncluded").toString()).doesNotContain("\"lodging\"").contains("\"dining\"");
        JsonNode lodging = cost.get("categories").get(0);
        assertThat(lodging.get("category").asText()).isEqualTo("lodging");
        assertThat(lodging.get("status").asText()).isEqualTo("known");
        assertThat(lodging.get("amountVnd").asLong()).isEqualTo(600_000L);
        assertThat(lodging.get("basedOnTopChoice").asBoolean()).isTrue();
        assertThat(cost.get("calculatedAt").asText()).isEqualTo("2026-12-01T02:00:00Z");
    }

    /** TASK-140 TC-03 · FR-T140-2: bản chụp lưu nhịp đi; phương án thay thế có khoá {@code pace} là {@code null}. */
    @Test
    void task140_tc03_paceStored_alternativeNull() throws Exception {
        PlanningInput in = input(9_000_000L, 1, DA_NANG);
        GeneratedOption balanced = new PlanPipeline(placeService(), new MockPlannerModel(), 15)
                .run(in, s -> { }, ids()).options().stream().filter(o -> o.pace() == OptionPace.BALANCED)
                .findFirst().orElseThrow();
        GeneratedOption alternative = new GeneratedOption(1, GeneratedOption.Kind.ALTERNATIVE, null, balanced.plan(),
                balanced.costEstimate(), balanced.warnings(), balanced.stayChoices(), balanced.intracityLegs());
        Map<UUID, Place> places = new LinkedHashMap<>();
        new MockPlaceSource().placesOf(DA_NANG).forEach(p -> places.put(p.id(), p));
        PlanOptionSnapshotFactory factory = new PlanOptionSnapshotFactory(JSON);

        assertThat(JSON.readTree(factory.toJson(balanced, in, places)).path("pace").asText()).isEqualTo("balanced");
        JsonNode root = JSON.readTree(factory.toJson(alternative, in, places));
        assertThat(root.has("pace")).isTrue();
        assertThat(root.get("pace").isNull()).isTrue();
    }

    /** TASK-012 FR-T012-6 · {@code itinerary-api.md} v0.3 §3.6: ngày liên tỉnh có một chặng intercity, phương tiện null. */
    @Test
    void intercityDay_hasOneIntercityLeg_transportModeNull_unknownMetrics() throws Exception {
        PlanningInput in = input(9_000_000L, 3, DA_NANG, PipelineFixtures.HOI_AN);
        GeneratedOption option = new PlanPipeline(placeService(), new MockPlannerModel(), 15)
                .run(in, s -> { }, ids()).options().get(0);
        Map<UUID, Place> places = new LinkedHashMap<>();
        new MockPlaceSource().placesOf(DA_NANG).forEach(p -> places.put(p.id(), p));
        new MockPlaceSource().placesOf(PipelineFixtures.HOI_AN).forEach(p -> places.put(p.id(), p));

        JsonNode root = JSON.readTree(new PlanOptionSnapshotFactory(JSON).toJson(option, in, places));

        assertThat(root.get("days").get(0).get("legs").isEmpty()).isTrue();
        assertThat(root.get("days").get(1).get("legs").isEmpty()).isTrue();
        JsonNode day3 = root.get("days").get(2);
        assertThat(day3.get("isIntercityTravelDay").asBoolean()).isTrue();
        assertThat(day3.get("legs")).hasSize(1);
        JsonNode leg = day3.get("legs").get(0);
        assertThat(leg.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "scope", "fromActivityId",
                "toActivityId", "fromDestinationId", "toDestinationId", "transportMode", "duration", "distance",
                "cost", "source", "routeStatus");
        assertThat(leg.get("scope").asText()).isEqualTo("intercity");
        assertThat(leg.get("fromActivityId").isNull()).isTrue();
        assertThat(leg.get("toActivityId").isNull()).isTrue();
        assertThat(leg.get("fromDestinationId").asText()).isEqualTo(DA_NANG.toString());
        assertThat(leg.get("toDestinationId").asText()).isEqualTo(PipelineFixtures.HOI_AN.toString());
        assertThat(leg.get("transportMode").isNull()).isTrue();
        assertThat(leg.get("duration").get("minutes").isNull()).isTrue();
        assertThat(leg.get("duration").get("status").asText()).isEqualTo("unknown");
        assertThat(leg.get("distance").get("meters").isNull()).isTrue();
        assertThat(leg.get("distance").get("status").asText()).isEqualTo("unknown");
        assertThat(leg.get("cost").get("amountVnd").isNull()).isTrue();
        assertThat(leg.get("cost").get("status").asText()).isEqualTo("unknown");
        assertThat(leg.get("source").get("name").asText()).isEqualTo("Chưa có dữ liệu tuyến");
        assertThat(leg.get("source").get("isEstimate").asBoolean()).isTrue();
        assertThat(leg.get("source").get("updatedAt").isNull()).isTrue();
        assertThat(leg.get("routeStatus").asText()).isEqualTo("unavailable");
    }

    /** TASK-023 FR-T023-5: hoạt động giữ lại mang đúng hai cờ; hoạt động AI chọn ⇒ cả hai {@code false}. */
    @Test
    void snapshot_retainedActivitiesKeepFlags_aiActivitiesFalse() throws Exception {
        PlanningInput in = input(9_000_000L, 2, DA_NANG).withRetained(java.util.List.of(
                retained(1, "0201", "14:00", "14:45", true, false),
                retained(2, "0205", "09:00", "10:00", false, true)));
        GeneratedOption option = new PlanPipeline(placeService(), new MockPlannerModel(), 15)
                .run(in, s -> { }, ids()).options().get(0);
        Map<UUID, Place> places = new LinkedHashMap<>();
        new MockPlaceSource().placesOf(DA_NANG).forEach(p -> places.put(p.id(), p));

        JsonNode root = JSON.readTree(new PlanOptionSnapshotFactory(JSON).toJson(option, in, places));

        int pinned = 0;
        int edited = 0;
        for (JsonNode day : root.get("days")) {
            for (JsonNode act : day.get("activities")) {
                String placeId = act.get("place").get("id").asText();
                boolean p = act.get("isPinned").asBoolean();
                boolean e = act.get("isManuallyEdited").asBoolean();
                if (placeId.endsWith("0201") && day.get("dayIndex").asInt() == 1) {
                    assertThat(p).isTrue();
                    assertThat(e).isFalse();
                    assertThat(act.get("startTime").asText()).isEqualTo("14:00");
                    pinned++;
                } else if (placeId.endsWith("0205") && day.get("dayIndex").asInt() == 2) {
                    assertThat(p).isFalse();
                    assertThat(e).isTrue();
                    assertThat(act.get("endTime").asText()).isEqualTo("10:00");
                    edited++;
                } else {
                    assertThat(p).isFalse();
                    assertThat(e).isFalse();
                }
            }
        }
        assertThat(pinned).isEqualTo(1);
        assertThat(edited).isEqualTo(1);
    }

    /** TASK-179 §6.1: nơi tự thêm mang điểm đến của ngày sau khi chia, không phải của lịch cũ. */
    @Test
    void ownPlace_destinationIsThatOfItsDay() throws Exception {
        Place own = PipelineFixtures.ownPlace(1, Place.PlaceType.ATTRACTION, DA_NANG);
        PlanningInput in = input(9_000_000L, 2, PipelineFixtures.HOI_AN)
                .withRetained(java.util.List.of(PipelineFixtures.retainedOwn(1, own, "18:00", "19:30")));
        GeneratedOption option = new PlanPipeline(placeService(), new MockPlannerModel(), 15)
                .run(in, s -> { }, ids()).options().get(0);
        Map<UUID, Place> places = new LinkedHashMap<>();
        new MockPlaceSource().placesOf(PipelineFixtures.HOI_AN).forEach(p -> places.put(p.id(), p));
        places.put(own.id(), own);

        JsonNode root = JSON.readTree(new PlanOptionSnapshotFactory(JSON).toJson(option, in, places));

        JsonNode place = null;
        for (JsonNode act : root.get("days").get(0).get("activities")) {
            if (act.get("place").get("id").asText().equals(own.id().toString())) {
                place = act.get("place");
            }
        }
        assertThat(place).isNotNull();
        assertThat(place.get("destinationId").asText()).isEqualTo(PipelineFixtures.HOI_AN.toString());
        assertThat(place.get("origin").asText()).isEqualTo("user_pinned");
        assertThat(place.get("name").asText()).isEqualTo("Nhà cô Ba");
    }
}
