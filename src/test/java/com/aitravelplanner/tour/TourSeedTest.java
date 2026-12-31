package com.aitravelplanner.tour;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-218 — bộ tour mẫu ở V59: đủ sáu điểm đến, mã địa điểm có thật trong {@code data/places} và có ảnh. */
class TourSeedTest {

    static final List<String> CODES = List.of("ha_noi", "da_nang", "hoi_an", "da_lat", "tp_hcm", "vung_tau");
    static final Pattern ROW = Pattern.compile("\\('01900000-0000-7000-8000-0000000d(\\d{2})\\d{2}'.*?\\]\\)", Pattern.DOTALL);
    static final Pattern REF = Pattern.compile("'((?:osm|manual):[^']+)'");

    @Test
    void sampleTours_pointToRealPlacesWithPhotos() throws Exception {
        String sql = Files.readString(Path.of("src/main/resources/db/migration/V59__tour.sql"));
        Map<String, Integer> count = new TreeMap<>();
        Matcher row = ROW.matcher(sql);
        while (row.find()) {
            String code = CODES.get(Integer.parseInt(row.group(1)) - 1);
            count.merge(code, 1, Integer::sum);
            Set<String> places = refs("data/places/" + code + ".json", "places");
            Set<String> withPhoto = refs("data/places/photos/" + code + ".json", "photos");
            Set<String> used = new HashSet<>();
            Matcher ref = REF.matcher(row.group());
            while (ref.find()) {
                used.add(ref.group(1));
            }
            assertThat(used).as(row.group()).isNotEmpty().isSubsetOf(places).isSubsetOf(withPhoto);
        }
        assertThat(count).containsOnlyKeys(CODES).allSatisfy((code, n) -> assertThat(n).isEqualTo(4));
    }

    private static Set<String> refs(String file, String array) throws Exception {
        Set<String> out = new HashSet<>();
        for (JsonNode n : new ObjectMapper().readTree(Path.of(file).toFile()).get(array)) {
            out.add(n.get("sourceRef").asText());
        }
        return out;
    }
}
