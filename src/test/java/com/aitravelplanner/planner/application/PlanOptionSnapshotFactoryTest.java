package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.MockPlannerModel;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.GeneratedOption;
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
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-015 §5b · bản chụp {@code plan_option.snapshot} theo {@code itinerary-api.md} §3.2 → §3.5, §3.8. */
class PlanOptionSnapshotFactoryTest {

    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Test
    void snapshot_hasPlanOptionFieldsInContractShape() throws Exception {
        PlanningInput in = input(9_000_000L, 2, DA_NANG);
        GeneratedOption option = new PlanPipeline(placeService(), new MockPlannerModel(), 15)
                .run(in, s -> { }, ids()).options().get(0);
        Map<UUID, Place> places = new LinkedHashMap<>();
        new MockPlaceSource().placesOf(DA_NANG).forEach(p -> places.put(p.id(), p));

        JsonNode root = JSON.readTree(new PlanOptionSnapshotFactory(JSON).toJson(option, in, places));

        assertThat(root.fieldNames()).toIterable().containsExactlyInAnyOrder("violations", "calendarDays",
                "timezone", "days", "unscheduledSuggestions", "lodgingOptions", "costEstimate");
        assertThat(root.get("violations").isEmpty()).isTrue();
        assertThat(root.get("calendarDays").asInt()).isEqualTo(2);
        assertThat(root.get("lodgingOptions").isEmpty()).isTrue();

        JsonNode day = root.get("days").get(0);
        assertThat(day.fieldNames()).toIterable().containsExactlyInAnyOrder("date", "dayIndex", "destinationId",
                "isIntercityTravelDay", "activities", "legs", "diningOptions");
        assertThat(day.get("date").asText()).isEqualTo("2026-12-08");
        assertThat(day.get("dayIndex").asInt()).isEqualTo(1);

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
        assertThat(cost.get("notIncluded").toString()).contains("\"lodging\"").contains("\"dining\"");
        JsonNode lodging = cost.get("categories").get(0);
        assertThat(lodging.get("category").asText()).isEqualTo("lodging");
        assertThat(lodging.get("status").asText()).isEqualTo("unknown");
        assertThat(lodging.get("amountVnd").isNull()).isTrue();
        assertThat(cost.get("calculatedAt").asText()).isEqualTo("2026-12-01T02:00:00Z");
    }
}
