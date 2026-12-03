package com.aitravelplanner.place.api;

import com.aitravelplanner.place.application.PlaceFile;
import com.aitravelplanner.place.application.PlaceLoadService;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.InputStream;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-021 · AC-T021-1, AC-T021-4 — tìm địa điểm khi {@code INTEGRATION_PLACES=real}. */
@WebLayerTest
@TestPropertySource(properties = "app.integration.places.mode=real")
class PlaceSearchRealIT {

    static final String HA_NOI = "01900000-0000-7000-8000-000000000001";
    static final String DA_NANG = "01900000-0000-7000-8000-000000000002";

    @Autowired
    MockMvc mvc;

    @Autowired
    PlaceLoadService loader;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void load() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/places/ha_noi-sample.json")) {
            loader.load(PlaceFile.read(in));
        }
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM place");
    }

    ResultActions search(String destinationId, String query) throws Exception {
        return mvc.perform(get("/api/app/v1/place/destinations/" + destinationId + "/places"
                + (query == null ? "" : "?" + query)).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A));
    }

    @Test
    void allPlacesOfDestination_fromDatabase() throws Exception {
        search(HA_NOI, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(4)))
                .andExpect(jsonPath("$.data[*].destinationId", contains(HA_NOI, HA_NOI, HA_NOI, HA_NOI)))
                .andExpect(jsonPath("$.pagination.total").value(4));
    }

    @Test
    void typeFilter_andSourcesPerGroup() throws Exception {
        search(HA_NOI, "type=attraction").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].name", contains("Văn Miếu – Quốc Tử Giám", "Hồ Hoàn Kiếm")))
                .andExpect(jsonPath("$.data[0].source").value("OSM"))
                .andExpect(jsonPath("$.data[0].openingHours.source").value("nhập tay"))
                .andExpect(jsonPath("$.data[0].price.source").value("nhập tay"))
                .andExpect(jsonPath("$.data[0].price.updatedAt").value("2026-12-02T00:00:00Z"))
                .andExpect(jsonPath("$.data[0].visitDuration.minutes").value(90))
                .andExpect(jsonPath("$.data[0].providerUrl").value("https://vanmieu.gov.vn/"))
                .andExpect(jsonPath("$.data[1].providerUrl").value(nullValue()))
                .andExpect(jsonPath("$.data[1].visitDuration.minutes").value(nullValue()))
                .andExpect(jsonPath("$.data[1].visitDuration.status").value("unknown"))
                .andExpect(jsonPath("$.data[1].price.amountVnd").value(nullValue()))
                .andExpect(jsonPath("$.data[1].openingHours.status").value("unknown"));
    }

    @Test
    void unaccentedQuery() throws Exception {
        search(HA_NOI, "q=ta hien").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].name", contains("Bia hơi Tạ Hiện")))
                .andExpect(jsonPath("$.data[0].dishes", contains("bia hơi", "nem chua rán")));
    }

    @Test
    void pagination() throws Exception {
        search(HA_NOI, "limit=3&offset=3").andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.pagination.total").value(4));
    }

    @Test
    void destinationNotLoaded_empty() throws Exception {
        search(DA_NANG, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(0));
    }
}
