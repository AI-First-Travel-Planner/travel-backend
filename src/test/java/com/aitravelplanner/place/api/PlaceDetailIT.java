package com.aitravelplanner.place.api;

import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-106 · FR-BE-58 · {@code place-api.md} v0.2 §2.2, §2.3 trên dữ liệu mẫu (§5). */
@WebLayerTest
class PlaceDetailIT {

    static final String BASE = "/api/app/v1/place/places/";

    @Autowired
    MockMvc mvc;

    static String placeId(String ddss) {
        return "01900000-0000-7000-8000-0000000e" + ddss;
    }

    ResultActions call(String path) throws Exception {
        return mvc.perform(get(BASE + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A));
    }

    @Test
    void tc01_detail_fullShape() throws Exception {
        String body = call(placeId("0301")).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.place.id").value(placeId("0301")))
                .andExpect(jsonPath("$.data.place.name").value("Điểm tham quan mẫu 03-01"))
                .andExpect(jsonPath("$.data.place.category").value("landmark"))
                .andExpect(jsonPath("$.data.place.address").isNotEmpty())
                .andExpect(jsonPath("$.data.introduction.text").isNotEmpty())
                .andExpect(jsonPath("$.data.introduction.sourceUrl").value("https://example.invalid/places/0301"))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Map<String, Object>>read(body, "$.data").keySet())
                .isEqualTo(Set.of("place", "introduction", "phone", "photos"));
        assertThat(JsonPath.<Map<String, Object>>read(body, "$.data.place").keySet())
                .isEqualTo(PlaceSearchIT.PLACE_KEYS);
    }

    @Test
    void tc02_detail_missingParts_areNullNotAbsent() throws Exception {
        String body = call(placeId("0302")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Map<String, Object>>read(body, "$.data")).containsEntry("introduction", null)
                .containsEntry("phone", null);
        assertThat(JsonPath.<Map<String, Object>>read(body, "$.data.place"))
                .containsEntry("address", null).containsEntry("category", null).containsEntry("diningCategory", null);
    }

    /** TASK-115 TC-01. */
    @Test
    void photos_coverIsThumbnailOfFirst_missingIsNullAndEmpty() throws Exception {
        String body = call(placeId("0301")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.photos", hasSize(1)))
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> cover = JsonPath.read(body, "$.data.place.coverPhoto");
        Map<String, Object> first = JsonPath.read(body, "$.data.photos[0]");
        assertThat(cover).containsEntry("width", 320).containsEntry("height", 320);
        assertThat(first).containsEntry("width", 1920).containsEntry("height", 1280);
        assertThat(cover.get("url")).isNotEqualTo(first.get("url"));
        assertThat(List.of("author", "license", "licenseUrl", "sourceUrl"))
                .allSatisfy(k -> assertThat(cover.get(k)).isEqualTo(first.get(k)));
        assertThat(cover.keySet()).isEqualTo(Set.of("url", "width", "height", "author", "license", "licenseUrl",
                "sourceUrl"));
        assertThat(cover.values()).doesNotContainNull();
        assertThat((String) cover.get("url")).startsWith("https://");

        String none = call(placeId("0302")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.photos", hasSize(0)))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Map<String, Object>>read(none, "$.data.place")).containsEntry("coverPhoto", null);
    }

    /** TASK-108 TC-01. */
    @Test
    void diningDetail_hasDiningCategoryAndPhone() throws Exception {
        call(placeId("0309")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.place.diningCategory").value("restaurant"))
                .andExpect(jsonPath("$.data.place.category").isEmpty())
                .andExpect(jsonPath("$.data.phone").value("+842412345678"));
    }

    @Test
    void tc03_unknownOrMalformedId_404() throws Exception {
        for (String id : List.of(UUID.randomUUID().toString(), "abc")) {
            for (String path : List.of(id, id + "/nearby", id + "/nearby?limit=0")) {
                call(path).andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.error.code").value("PLACE_NOT_FOUND"))
                        .andExpect(jsonPath("$.error.messageVi").value("Không tìm thấy địa điểm."))
                        .andExpect(jsonPath("$.error.messageEn").value("Place not found."));
            }
        }
    }

    @Test
    void tc04_nearby_nearestFirst_withoutSelfAndPlacesWithoutCoordinates() throws Exception {
        String body = call(placeId("0301") + "/nearby").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].place.id").value(contains(placeId("0302"), placeId("0303"),
                        placeId("0304"), placeId("0306"), placeId("0307"), placeId("0308"), placeId("0309"),
                        placeId("0310"))))
                .andExpect(jsonPath("$.pagination.limit").value(10))
                .andExpect(jsonPath("$.pagination.offset").value(0))
                .andExpect(jsonPath("$.pagination.total").value(8))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Map<String, Object>>read(body, "$.data[0]").keySet())
                .isEqualTo(Set.of("place", "distanceMeters"));
        assertThat(JsonPath.<Map<String, Object>>read(body, "$.data[0].place").keySet())
                .isEqualTo(PlaceSearchIT.PLACE_KEYS);
        List<Integer> meters = JsonPath.read(body, "$.data[*].distanceMeters");
        assertThat(meters).isSorted();
        // 0,001° vĩ độ và 0,001° kinh độ ở vĩ độ 15,88
        assertThat(meters.get(0)).isBetween(153, 156);
    }

    @Test
    void tc05_nearby_typeAndPaging() throws Exception {
        call(placeId("0301") + "/nearby?type=dining").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].place.id").value(contains(placeId("0309"), placeId("0310"))))
                .andExpect(jsonPath("$.pagination.total").value(2));
        call(placeId("0301") + "/nearby?limit=3&offset=3").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].place.id").value(contains(placeId("0306"), placeId("0307"),
                        placeId("0308"))))
                .andExpect(jsonPath("$.pagination.total").value(8));
        call(placeId("0301") + "/nearby?offset=100").andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(8));
    }

    @Test
    void tc06_nearby_centerWithoutCoordinates_empty() throws Exception {
        call(placeId("0305") + "/nearby").andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(0));
    }

    @Test
    void tc07_nearby_invalidQuery_422() throws Exception {
        Map<String, String> cases = Map.of("type=hotel", "type", "limit=0", "limit", "limit=31", "limit",
                "limit=abc", "limit", "offset=-1", "offset");
        for (Map.Entry<String, String> c : cases.entrySet()) {
            call(placeId("0301") + "/nearby?" + c.getKey()).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("PLACE_QUERY_INVALID"))
                    .andExpect(jsonPath("$.error.details.fieldErrors[*].field").value(contains(c.getValue())));
        }
        call(placeId("0301") + "/nearby?limit=30").andExpect(status().isOk());
    }

    @Test
    void tc08_auth_401_403() throws Exception {
        for (String path : List.of(placeId("0301"), placeId("0301") + "/nearby")) {
            mvc.perform(get(BASE + path)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
            mvc.perform(get(BASE + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_GOOGLE_NEW))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
        }
    }
}
