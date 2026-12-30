package com.aitravelplanner.place.api;

import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-008 · FR-BE-40 (AC-BE-40.1 → 40.6) · {@code place-api.md} v0.1 §2.1, §3 — {@code GET /place/destinations/{id}/places}. */
@WebLayerTest
class PlaceSearchIT {

    static final String HOI_AN = "01900000-0000-7000-8000-000000000003";
    static final String BASE = "/api/app/v1/place/destinations/";

    static final Set<String> PLACE_KEYS = Set.of("id", "destinationId", "type", "name", "coordinates", "interestTags",
            "dishes", "openingHours", "visitDuration", "price", "rating", "ratingCount", "providerUrl", "source",
            "updatedAt", "address", "category", "diningCategory", "coverPhoto", "origin");

    @Autowired
    MockMvc mvc;

    static String placeId(String ddss) {
        return "01900000-0000-7000-8000-0000000e" + ddss;
    }

    MockHttpServletRequestBuilder search(String destinationId, String query) {
        return get(BASE + destinationId + "/places" + (query == null ? "" : "?" + query))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A);
    }

    ResultActions perform(String destinationId, String query) throws Exception {
        return mvc.perform(search(destinationId, query));
    }

    @Test
    void noQuery_returnsAllTenPlaces_fullShape_sortedByRatingCount() throws Exception {
        String body = perform(HOI_AN, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data", hasSize(10)))
                .andExpect(jsonPath("$.pagination.limit").value(20))
                .andExpect(jsonPath("$.pagination.offset").value(0))
                .andExpect(jsonPath("$.pagination.total").value(10))
                .andExpect(jsonPath("$.data[*].id").value(contains(
                        placeId("0301"), placeId("0306"), placeId("0310"), placeId("0304"), placeId("0307"),
                        placeId("0302"), placeId("0309"), placeId("0303"), placeId("0305"), placeId("0308"))))
                .andExpect(jsonPath("$.data[*].destinationId").value(everyItem(org.hamcrest.Matchers.is(HOI_AN))))
                .andReturn().getResponse().getContentAsString();

        List<Map<String, Object>> data = JsonPath.read(body, "$.data");
        assertThat(data).allSatisfy(p -> assertThat(p.keySet()).isEqualTo(PLACE_KEYS));

        Map<String, Object> full = data.stream().filter(p -> placeId("0301").equals(p.get("id"))).findFirst().orElseThrow();
        assertThat(full.get("type")).isEqualTo("attraction");
        assertThat(full.get("name")).isEqualTo("Điểm tham quan mẫu 03-01");
        assertThat(full.get("dishes")).isNull();
        assertThat(full.get("providerUrl")).isNull();
        assertThat(full.get("interestTags")).isEqualTo(List.of("culture_history", "photography"));
        assertThat(full.get("updatedAt")).isEqualTo("2026-10-20T00:00:00Z");
        assertThat(JsonPath.<Double>read(body, "$.data[0].rating")).isEqualTo(4.6);
        assertThat(JsonPath.<Integer>read(body, "$.data[0].ratingCount")).isEqualTo(12850);
        assertThat(JsonPath.<Double>read(body, "$.data[0].coordinates.lat")).isEqualTo(15.8811);
        assertThat(JsonPath.<Double>read(body, "$.data[0].coordinates.lng")).isEqualTo(108.339);
        assertThat(JsonPath.<String>read(body, "$.data[0].openingHours.status")).isEqualTo("known");
        assertThat(JsonPath.<List<Object>>read(body, "$.data[0].openingHours.weekly")).hasSize(7);
        assertThat(JsonPath.<Integer>read(body, "$.data[0].openingHours.weekly[0].dayOfWeek")).isEqualTo(1);
        assertThat(JsonPath.<Boolean>read(body, "$.data[0].openingHours.weekly[0].isClosed")).isFalse();
        assertThat(JsonPath.<String>read(body, "$.data[0].openingHours.weekly[0].periods[0].open")).isEqualTo("08:00");
        assertThat(JsonPath.<String>read(body, "$.data[0].openingHours.weekly[0].periods[0].close")).isEqualTo("17:00");
        assertThat(JsonPath.<List<Object>>read(body, "$.data[0].openingHours.closedDates")).isEmpty();
        assertThat(JsonPath.<Integer>read(body, "$.data[0].visitDuration.minutes")).isEqualTo(45);
        assertThat(JsonPath.<String>read(body, "$.data[0].visitDuration.status")).isEqualTo("known");
        assertThat(JsonPath.<String>read(body, "$.data[0].visitDuration.source")).isEqualTo("nhập tay");
        assertThat(JsonPath.<Integer>read(body, "$.data[0].price.amountVnd")).isEqualTo(120000);
        assertThat(JsonPath.<String>read(body, "$.data[0].price.unit")).isEqualTo("per_person");
        assertThat(JsonPath.<Boolean>read(body, "$.data[0].price.isEstimate")).isTrue();
        assertThat(JsonPath.<String>read(body, "$.data[0].price.status")).isEqualTo("known");

        // Thiếu dữ liệu: null + unknown, key vẫn có mặt (AC-BE-40.3)
        assertThat(JsonPath.<Object>read(body, "$.data[8].coordinates")).isNull(); // …0305
        assertThat(JsonPath.<Object>read(body, "$.data[7].visitDuration.minutes")).isNull(); // …0303
        assertThat(JsonPath.<String>read(body, "$.data[7].visitDuration.status")).isEqualTo("unknown");
        assertThat(JsonPath.<Object>read(body, "$.data[3].price.amountVnd")).isNull(); // …0304
        assertThat(JsonPath.<String>read(body, "$.data[3].price.status")).isEqualTo("unknown");
        assertThat(JsonPath.<Object>read(body, "$.data[5].openingHours.weekly")).isNull(); // …0302
        assertThat(JsonPath.<String>read(body, "$.data[5].openingHours.status")).isEqualTo("unknown");
        assertThat(JsonPath.<Boolean>read(body, "$.data[1].openingHours.weekly[0].isClosed")).isTrue(); // …0306
        assertThat(JsonPath.<Object>read(body, "$.data[9].rating")).isNull(); // …0308
        assertThat(JsonPath.<List<String>>read(body, "$.data[6].dishes")).containsExactly("Món mẫu A", "Món mẫu B");
        assertThat(body).doesNotContain("\"amountVnd\":0,").doesNotContain("\"minutes\":0,");
    }

    @Test
    void typeFilter() throws Exception {
        perform(HOI_AN, "type=lodging")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[*].type").value(everyItem(org.hamcrest.Matchers.is("lodging"))))
                .andExpect(jsonPath("$.data[*].price.unit").value(everyItem(org.hamcrest.Matchers.is("per_room_night"))))
                .andExpect(jsonPath("$.data[*].providerUrl").value(containsInAnyOrder(
                        "https://example.invalid/lodging/0307", "https://example.invalid/lodging/0308")))
                .andExpect(jsonPath("$.data[*].providerUrl").value(everyItem(not(containsString("?")))))
                .andExpect(jsonPath("$.pagination.total").value(2));
        perform(HOI_AN, "type=attraction")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(6)))
                .andExpect(jsonPath("$.data[*].providerUrl").value(everyItem(org.hamcrest.Matchers.nullValue())));
    }

    @Test
    void q_caseAndMarkInsensitive() throws Exception {
        perform(HOI_AN, "q=DIEM THAM QUAN MAU 03-01")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(placeId("0301"))));
        mvc.perform(search(HOI_AN, null).queryParam("q", "điểm tham quan mẫu 03-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(placeId("0301"))));
        perform(HOI_AN, "q=quan an")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(containsInAnyOrder(placeId("0309"), placeId("0310"))));
        perform(HOI_AN, "q=zzz")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(0));
    }

    @Test
    void pagination() throws Exception {
        String first = perform(HOI_AN, "limit=3&offset=0")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(3)))
                .andExpect(jsonPath("$.pagination.total").value(10))
                .andReturn().getResponse().getContentAsString();
        String second = perform(HOI_AN, "limit=3&offset=3")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(3)))
                .andExpect(jsonPath("$.pagination.limit").value(3))
                .andExpect(jsonPath("$.pagination.offset").value(3))
                .andExpect(jsonPath("$.pagination.total").value(10))
                .andReturn().getResponse().getContentAsString();
        List<String> a = JsonPath.read(first, "$.data[*].id");
        List<String> b = JsonPath.read(second, "$.data[*].id");
        assertThat(a).doesNotContainAnyElementsOf(b);
        perform(HOI_AN, "offset=10")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(10));
    }

    @Test
    void unknownDestination_404() throws Exception {
        for (String id : List.of(UUID.randomUUID().toString(), "abc", "01900000-0000-7000-8000-000000000007")) {
            perform(id, null)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.error.code").value("PLACE_DESTINATION_NOT_FOUND"))
                    .andExpect(jsonPath("$.error.messageVi").value("Không tìm thấy điểm đến."))
                    .andExpect(jsonPath("$.error.messageEn").value("Destination not found."));
        }
    }

    @Test
    void invalidQuery_422_withFieldErrors() throws Exception {
        Map<String, String> cases = Map.of(
                "q=a", "q",
                "q=" + "x".repeat(101), "q",
                "limit=0", "limit",
                "limit=51", "limit",
                "limit=abc", "limit",
                "offset=-1", "offset",
                "type=hotel", "type");
        for (Map.Entry<String, String> c : cases.entrySet()) {
            perform(HOI_AN, c.getKey())
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("PLACE_QUERY_INVALID"))
                    .andExpect(jsonPath("$.error.messageVi").value("Điều kiện tìm kiếm chưa hợp lệ."))
                    .andExpect(jsonPath("$.error.details.fieldErrors[*].field").value(contains(c.getValue())))
                    .andExpect(jsonPath("$.error.details.fieldErrors[0].code").value("PLACE_QUERY_INVALID"));
        }
        perform(HOI_AN, "q=a&limit=0")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field").value(containsInAnyOrder("q", "limit")));
    }

    @Test
    void auth_401_403() throws Exception {
        mvc.perform(get(BASE + HOI_AN + "/places"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
        mvc.perform(get(BASE + HOI_AN + "/places").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_GOOGLE_NEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }

    // TASK-170 TC-12 · AC-T170-7
    @Test
    void task170_tc12_catalogOnly() throws Exception {
        String body = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get(BASE + "01900000-0000-7000-8000-000000000002/places").param("limit", "50")
                        .header("Authorization", "Bearer mock:user-a"))
                .andReturn().getResponse().getContentAsString();

        assertThat((java.util.List<String>) JsonPath.read(body, "$.data[*].origin")).isNotEmpty()
                .containsOnly("catalog");
    }
}
