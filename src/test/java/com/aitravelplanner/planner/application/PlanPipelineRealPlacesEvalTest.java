package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.MockPlannerModel;
import com.aitravelplanner.place.application.PlaceFile;
import com.aitravelplanner.place.application.PlaceLoadService;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.persistence.DbPlaceSource;
import com.aitravelplanner.place.persistence.PlaceStore;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.trip.application.DestinationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Eval tất định TASK-021 (rule 07, EVAL-07 phần dữ liệu mẫu Hà Nội) · AC-T021-5: dữ liệu mẫu trong CSDL có đủ thời
 * lượng + AI mock ⇒ ≥1 phương án, mọi địa điểm trong phương án thuộc CSDL.
 */
@WebLayerTest
class PlanPipelineRealPlacesEvalTest {

    static final UUID HA_NOI = UUID.fromString("01900000-0000-7000-8000-000000000001");

    @Autowired
    PlaceLoadService loader;

    @Autowired
    PlaceStore store;

    @Autowired
    DestinationService destinations;

    @Autowired
    JdbcTemplate jdbc;

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM place");
    }

    /** Tệp mẫu, thêm thời lượng cho Hồ Hoàn Kiếm để hai điểm tham quan đều xếp được giờ. */
    static PlaceFile sampleWithDurations() throws Exception {
        ObjectMapper json = new ObjectMapper();
        ObjectNode root;
        try (InputStream in = PlanPipelineRealPlacesEvalTest.class.getResourceAsStream("/places/ha_noi-sample.json")) {
            root = (ObjectNode) json.readTree(in);
        }
        ((ObjectNode) root.get("places").get(1)).set("visitDuration", json.createObjectNode().put("minutes", 60)
                .set("source", json.createObjectNode().put("name", "nhập tay").put("url", "https://example.vn/ho-guom")));
        return PlaceFile.read(new ByteArrayInputStream(json.writeValueAsBytes(root)));
    }

    @Test
    void eval07_sampleData_atLeastOneOption_onlyDatabasePlaces() throws Exception {
        loader.load(sampleWithDurations());
        Set<UUID> inDb = new HashSet<>(jdbc.queryForList("SELECT id FROM place", UUID.class));
        PlaceService places = new PlaceService(new DbPlaceSource(store), destinations);

        PipelineResult r = new PlanPipeline(places, new MockPlannerModel(), 15)
                .run(input(9_000_000L, 1, HA_NOI), s -> { }, ids());

        assertThat(r.options()).isNotEmpty();
        assertThat(r.options()).flatExtracting(o -> o.plan().days())
                .flatExtracting(d -> d.activities())
                .isNotEmpty()
                .extracting(a -> a.place().id())
                .allMatch(inDb::contains);
    }
}
