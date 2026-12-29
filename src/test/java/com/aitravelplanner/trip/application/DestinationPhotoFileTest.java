package com.aitravelplanner.trip.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-174 TC-09, TC-10 · AC-T174-2, 7 — kiểm tệp ảnh điểm đến. */
class DestinationPhotoFileTest {

    static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> CODES = Set.of("ha_noi", "da_nang", "hoi_an", "da_lat", "tp_hcm", "vung_tau");
    private static final Path COMMITTED = Path.of("data", "destinations", "photos.json");

    static ObjectNode photo(String destination, String name) {
        return JSON.createObjectNode().put("destination", destination)
                .put("imageUrl", "https://upload.wikimedia.org/wikipedia/commons/a/ab/" + name)
                .put("author", "Tác giả " + name).put("license", "CC BY-SA 4.0")
                .put("licenseUrl", "https://creativecommons.org/licenses/by-sa/4.0")
                .put("sourceUrl", "https://commons.wikimedia.org/wiki/File:" + name);
    }

    static DestinationPhotoFile file(ObjectNode... photos) throws IOException {
        ObjectNode root = JSON.createObjectNode();
        ArrayNode list = root.putArray("photos");
        List.of(photos).forEach(list::add);
        return DestinationPhotoFile.read(new ByteArrayInputStream(JSON.writeValueAsBytes(root)));
    }

    private static List<String> issuesAfter(Consumer<ObjectNode> change) throws IOException {
        ObjectNode photo = photo("ha_noi", "A.jpg");
        change.accept(photo);
        return file(photo).validate(CODES);
    }

    private static void assertOneIssue(String field, Consumer<ObjectNode> change) throws IOException {
        assertThat(issuesAfter(change)).as(field).singleElement().asString().contains(" · " + field + " · ");
    }

    @Test
    void validFile_noIssue() throws IOException {
        assertThat(file(photo("ha_noi", "A.jpg"), photo("ha_noi", "B.jpg"), photo("hoi_an", "A.jpg"))
                .validate(CODES)).isEmpty();
        for (String license : List.of("CC0", "Public domain", "CC BY 2.0", "CC BY-SA 3.0 vn")) {
            assertThat(issuesAfter(p -> p.put("license", license))).as(license).isEmpty();
        }
        assertThat(issuesAfter(p -> p.put("license", "Public domain").putNull("licenseUrl"))).isEmpty();
    }

    @Test
    void eachRule_reportsItsField() throws IOException {
        assertOneIssue("destination", p -> p.put("destination", "ha_long"));
        assertOneIssue("destination", p -> p.remove("destination"));
        assertOneIssue("author", p -> p.put("author", " "));
        assertOneIssue("author", p -> p.put("author", "a".repeat(256)));
        assertOneIssue("sourceUrl", p -> p.remove("sourceUrl"));
        assertOneIssue("sourceUrl", p -> p.put("sourceUrl", "https://maps.google.com/x"));
        assertOneIssue("licenseUrl", p -> p.putNull("licenseUrl"));
        assertOneIssue("imageUrl", p -> p.put("imageUrl", "https://example.com/a.jpg"));
        assertOneIssue("imageUrl", p -> p.put("imageUrl", "http://upload.wikimedia.org/a.jpg"));
        for (String license : List.of("CC BY-NC 4.0", "CC BY-ND 4.0", "All rights reserved", "GFDL", "")) {
            assertOneIssue("license", p -> p.put("license", license));
        }
    }

    @Test
    void duplicatesAndLimit() throws IOException {
        assertThat(file(photo("ha_noi", "A.jpg"), photo("ha_noi", "A.jpg")).validate(CODES)).singleElement()
                .asString().contains("imageUrl");
        ObjectNode[] five = Stream.of("1", "2", "3", "4", "5").map(n -> photo("ha_noi", n + ".jpg"))
                .toArray(ObjectNode[]::new);
        assertThat(file(five).validate(CODES)).singleElement().asString().contains("quá 4 ảnh");
        assertThat(file(java.util.Arrays.copyOf(five, 4)).validate(CODES)).isEmpty();
    }

    @Test
    void unknownField_orBrokenJson_orNoList() throws IOException {
        assertThatThrownBy(() -> file(photo("ha_noi", "A.jpg").put("licence", "x"))).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> DestinationPhotoFile.read(new ByteArrayInputStream("{".getBytes())))
                .isInstanceOf(IOException.class);
        assertThat(DestinationPhotoFile.read(new ByteArrayInputStream("{}".getBytes())).validate(CODES)).hasSize(1);
    }

    @Test
    void committedFile_valid_everyDestinationHasTwoToFourPhotos() throws IOException {
        DestinationPhotoFile file;
        try (InputStream in = Files.newInputStream(COMMITTED)) {
            file = DestinationPhotoFile.read(in);
        }
        assertThat(file.validate(CODES)).isEmpty();
        Map<String, Long> counts = file.photos().stream()
                .collect(Collectors.groupingBy(DestinationPhotoFile.Entry::destination, Collectors.counting()));
        assertThat(counts.keySet()).isEqualTo(CODES);
        assertThat(counts.values()).allSatisfy(n -> assertThat(n).isBetween(2L, 4L));
    }
}
