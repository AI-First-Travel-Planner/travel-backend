package com.aitravelplanner.place.api;

import com.aitravelplanner.place.application.PlaceFile;
import com.aitravelplanner.place.application.PlaceLoadService;
import com.aitravelplanner.support.WebLayerTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-106 · AC-T106-1, 2, 3, 7 — chi tiết và nơi gần khi {@code INTEGRATION_PLACES=real}. */
@WebLayerTest
@TestPropertySource(properties = "app.integration.places.mode=real")
class PlaceDetailRealIT {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String VAN_MIEU = "osm:way/23164428";

    @Autowired
    MockMvc mvc;

    @Autowired
    PlaceLoadService loader;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void load() throws Exception {
        ObjectNode file = sample();
        ObjectNode vanMieu = (ObjectNode) file.get("places").get(0);
        assertThat(vanMieu.get("sourceRef").asText()).isEqualTo(VAN_MIEU);
        vanMieu.put("address", "  58 Quốc Tử Giám, Hà Nội ");
        vanMieu.put("category", "landmark");
        vanMieu.putObject("introduction").put("text", " Trường đại học đầu tiên của Việt Nam. ")
                .put("sourceUrl", "https://vanmieu.gov.vn/");
        load(file);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM place");
    }

    private static ObjectNode sample() throws Exception {
        try (InputStream in = PlaceDetailRealIT.class.getResourceAsStream("/places/ha_noi-sample.json")) {
            return (ObjectNode) JSON.readTree(in);
        }
    }

    private void load(ObjectNode file) throws Exception {
        loader.load(PlaceFile.read(new ByteArrayInputStream(JSON.writeValueAsBytes(file))));
    }

    private String id(String sourceRef) {
        return jdbc.queryForObject("SELECT id FROM place WHERE source_ref = ?", UUID.class, sourceRef).toString();
    }

    private ResultActions call(String path) throws Exception {
        return mvc.perform(get("/api/app/v1/place/places/" + path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A));
    }

    @Test
    void tc09_detailFieldsStored_thenClearedByReload() throws Exception {
        String vanMieu = id(VAN_MIEU);
        call(vanMieu).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.place.address").value("58 Quốc Tử Giám, Hà Nội"))
                .andExpect(jsonPath("$.data.place.category").value("landmark"))
                .andExpect(jsonPath("$.data.introduction.text").value("Trường đại học đầu tiên của Việt Nam."))
                .andExpect(jsonPath("$.data.introduction.sourceUrl").value("https://vanmieu.gov.vn/"));

        load(sample());

        assertThat(id(VAN_MIEU)).isEqualTo(vanMieu);
        call(vanMieu).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.place.address").value(nullValue()))
                .andExpect(jsonPath("$.data.place.category").value(nullValue()))
                .andExpect(jsonPath("$.data.introduction").value(nullValue()));
    }

    /** TASK-108 TC-03 · AC-T108-4. */
    @Test
    void diningCategoryAndPhone_stored_thenClearedByReload() throws Exception {
        ObjectNode file = sample();
        ((ObjectNode) file.get("places").get(2)).put("diningCategory", "street_food").put("phone", "+84912345678");
        load(file);
        String taHien = id("manual:bia-hoi-ta-hien");
        call(taHien).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.place.diningCategory").value("street_food"))
                .andExpect(jsonPath("$.data.phone").value("+84912345678"));

        load(sample());

        assertThat(id("manual:bia-hoi-ta-hien")).isEqualTo(taHien);
        call(taHien).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.place.diningCategory").value(nullValue()))
                .andExpect(jsonPath("$.data.phone").value(nullValue()));
    }

    /** Văn Miếu ở vĩ độ 21,0293; 0,1340° ≈ 14.900 m, 0,1358° ≈ 15.100 m về phía bắc. */
    @Test
    void tc10_radius15km_acrossDestinations() throws Exception {
        load((ObjectNode) JSON.readTree("""
                {"destination":"da_nang","bounds":{"minLat":21.0,"minLng":105.0,"maxLat":22.0,"maxLng":106.0},
                 "places":[
                  {"sourceRef":"manual:trong-15km","type":"attraction","name":"Trong 15 km",
                   "coordinates":{"lat":21.1633,"lng":105.8355},"interestTags":[],"source":{"name":"OSM"}},
                  {"sourceRef":"manual:ngoai-15km","type":"attraction","name":"Ngoài 15 km",
                   "coordinates":{"lat":21.1651,"lng":105.8355},"interestTags":[],"source":{"name":"OSM"}}]}"""));

        call(id(VAN_MIEU) + "/nearby?type=attraction").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].place.name").value(contains("Hồ Hoàn Kiếm", "Trong 15 km")))
                .andExpect(jsonPath("$.data[1].distanceMeters").value(14900))
                .andExpect(jsonPath("$.pagination.total").value(2));
    }

    @Test
    void tc11_retiredPlace_404_andNotNearby() throws Exception {
        String hoanKiem = id("osm:node/1001");
        call(hoanKiem).andExpect(status().isOk());
        jdbc.update("UPDATE place SET retired_at = now() WHERE id = ?::uuid", hoanKiem);

        call(hoanKiem).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("PLACE_NOT_FOUND"));
        call(hoanKiem + "/nearby").andExpect(status().isNotFound());
        call(id(VAN_MIEU) + "/nearby?type=attraction").andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.total").value(0));
    }
}
