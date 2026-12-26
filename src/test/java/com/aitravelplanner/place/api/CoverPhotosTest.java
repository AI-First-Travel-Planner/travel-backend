package com.aitravelplanner.place.api;

import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.api.dto.CoverPhotos;
import com.aitravelplanner.place.domain.Place;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-115 TC-09 · AC-T115-2 — điền ảnh hiện tại vào JSON đã lưu. */
class CoverPhotosTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String WITH_PHOTO = "01900000-0000-7000-8000-0000000e0301";
    private static final String WITHOUT_PHOTO = "01900000-0000-7000-8000-0000000e0302";

    private static Map<UUID, Place> places() {
        Map<UUID, Place> out = new HashMap<>();
        new MockPlaceSource().placesOf(UUID.fromString("01900000-0000-7000-8000-000000000003"))
                .forEach(p -> out.put(p.id(), p));
        return out;
    }

    @Test
    void fillsEveryStoredPlace_atAnyDepth() throws Exception {
        JsonNode tree = JSON.readTree("""
                {"days":[{"diningOptions":[{"place":{"id":"%1$s","name":"Tên đã lưu"}}]}],
                 "lodgingOptions":[{"choices":[{"place":{"id":"%1$s","coverPhoto":null}},
                   {"place":{"id":"%2$s","coverPhoto":{"url":"https://cũ"}}},
                   {"place":{"id":"01900000-0000-7000-8000-00000000dead"}}]}]}""".formatted(WITH_PHOTO, WITHOUT_PHOTO));

        CoverPhotos.fill(tree, places());

        JsonNode dining = tree.at("/days/0/diningOptions/0/place");
        assertThat(dining.path("coverPhoto").path("url").asText()).startsWith("https://");
        assertThat(dining.path("coverPhoto").path("author").asText()).isNotBlank();
        assertThat(dining.path("coverPhoto").path("width").asInt()).isEqualTo(320);
        assertThat(dining.path("name").asText()).isEqualTo("Tên đã lưu");
        assertThat(tree.at("/lodgingOptions/0/choices/0/place/coverPhoto/url").asText()).startsWith("https://");
        assertThat(tree.at("/lodgingOptions/0/choices/1/place").get("coverPhoto").isNull()).isTrue();
        assertThat(tree.at("/lodgingOptions/0/choices/2/place").get("coverPhoto").isNull()).isTrue();
    }

    @Test
    void nullTree_ignored() {
        CoverPhotos.fill(null, places());
    }
}
