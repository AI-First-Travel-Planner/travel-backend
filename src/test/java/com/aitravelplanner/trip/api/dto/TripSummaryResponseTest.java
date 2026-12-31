package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.trip.domain.Trip;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-006 · {@code TripSummary} ({@code trip-api.md} §3.5) và response xoá (§2.6) — đúng tập field. */
@JsonTest
class TripSummaryResponseTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HOI_AN = UUID.fromString("01900000-0000-7000-8000-000000000003");

    @Autowired
    ObjectMapper mapper;

    static Trip trip() {
        return new Trip(UUID.fromString("01900000-0000-7000-8000-0000000b0001"),
                UUID.fromString("01900000-0000-7000-8000-0000000a0001"), 4,
                List.of(new Trip.Stop(DA_NANG, "Đà Nẵng", 1), new Trip.Stop(HOI_AN, "Hội An", 2)),
                LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-03"), "Asia/Ho_Chi_Minh", 10_000_000L,
                null, null, 3, null, null, false, List.of(),
                Instant.parse("2026-10-26T07:00:00Z"), Instant.parse("2026-10-26T08:00:00Z"));
    }

    @Test
    void summary_hasExactlyTwelveFields() throws Exception {
        JsonNode json = mapper.valueToTree(TripSummaryResponse.from(trip()));

        List<String> keys = new ArrayList<>();
        json.fieldNames().forEachRemaining(keys::add);
        assertThat(keys).containsExactlyInAnyOrder("id", "destinations", "startDate", "endDate", "calendarDays",
                "budgetVnd", "hasItinerary", "itineraryMismatch", "planning", "myRole", "memberCount",
                "updatedAt");
        assertThat(json.has("planning")).isTrue();
        assertThat(json.get("planning").isNull()).isTrue();
        assertThat(json.get("id").asText()).isEqualTo("01900000-0000-7000-8000-0000000b0001");
        assertThat(json.get("calendarDays").asInt()).isEqualTo(3);
        assertThat(json.get("startDate").asText()).isEqualTo("2026-12-01");
        assertThat(json.get("endDate").asText()).isEqualTo("2026-12-03");
        assertThat(json.get("budgetVnd").asLong()).isEqualTo(10_000_000L);
        assertThat(json.get("hasItinerary").asBoolean()).isFalse();
        assertThat(json.get("itineraryMismatch").asBoolean()).isFalse();
        assertThat(json.get("updatedAt").asText()).isEqualTo("2026-10-26T08:00:00Z");
        assertThat(json.get("destinations").get(0).get("order").asInt()).isEqualTo(1);
        assertThat(json.get("destinations").get(1).get("order").asInt()).isEqualTo(2);
        assertThat(json.get("destinations").get(1).get("name").asText()).isEqualTo("Hội An");
        assertThat(json.get("destinations").get(1).get("destinationId").asText()).isEqualTo(HOI_AN.toString());
    }

    @Test
    void deleted_hasIdAndDeletedAtOnly() throws Exception {
        UUID id = UUID.fromString("01900000-0000-7000-8000-0000000b0001");
        JsonNode json = mapper.valueToTree(new TripDeletedResponse(id, Instant.parse("2026-11-09T10:00:00.123Z")));

        List<String> keys = new ArrayList<>();
        json.fieldNames().forEachRemaining(keys::add);
        assertThat(keys).containsExactlyInAnyOrder("id", "deletedAt");
        assertThat(json.get("id").asText()).isEqualTo(id.toString());
        assertThat(json.get("deletedAt").asText()).isEqualTo("2026-11-09T10:00:00.123Z");
    }
}
