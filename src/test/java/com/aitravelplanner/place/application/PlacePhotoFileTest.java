package com.aitravelplanner.place.application;

import com.aitravelplanner.place.application.PlaceFileValidator.Issue;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-115 TC-03, TC-12 · AC-T115-3, 7 — kiểm tệp ảnh địa điểm. */
class PlacePhotoFileTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final String REF = "osm:way/23164428";
    private static final Set<String> CODES = Set.of("ha_noi");
    private static final Path PHOTOS = Path.of("data", "places", "photos");

    static ObjectNode photo(String sourceRef, String name) {
        return JSON.createObjectNode().put("sourceRef", sourceRef)
                .put("imageUrl", "https://upload.wikimedia.org/wikipedia/commons/a/ab/" + name)
                .put("author", "Tác giả " + name).put("license", "CC BY-SA 4.0")
                .put("licenseUrl", "https://creativecommons.org/licenses/by-sa/4.0")
                .put("sourceUrl", "https://commons.wikimedia.org/wiki/File:" + name);
    }

    static PlacePhotoFile file(ObjectNode... photos) throws Exception {
        ObjectNode root = JSON.createObjectNode().put("destination", "ha_noi");
        ArrayNode list = root.putArray("photos");
        List.of(photos).forEach(list::add);
        return PlacePhotoFile.read(new ByteArrayInputStream(JSON.writeValueAsBytes(root)));
    }

    private static List<String> fieldsAfter(Consumer<ObjectNode> change) throws Exception {
        ObjectNode photo = photo(REF, "A.jpg");
        change.accept(photo);
        return file(photo).validate(CODES).stream().map(Issue::field).toList();
    }

    @Test
    void validFile_noIssue() throws Exception {
        assertThat(file(photo(REF, "A.jpg"), photo(REF, "B.jpg")).validate(CODES)).isEmpty();
        for (String license : List.of("CC0", "Public domain", "CC BY 2.0", "CC BY-SA 3.0 vn", "CC BY-SA 2.5")) {
            assertThat(fieldsAfter(p -> p.put("license", license))).as(license).isEmpty();
        }
        assertThat(fieldsAfter(p -> p.put("license", "Public domain").putNull("licenseUrl"))).isEmpty();
    }

    @Test
    void eachRule_reportsItsField() throws Exception {
        assertThat(fieldsAfter(p -> p.remove("author"))).containsExactly("author");
        assertThat(fieldsAfter(p -> p.put("author", " "))).containsExactly("author");
        assertThat(fieldsAfter(p -> p.put("author", "a".repeat(256)))).containsExactly("author");
        assertThat(fieldsAfter(p -> p.remove("sourceUrl"))).containsExactly("sourceUrl");
        assertThat(fieldsAfter(p -> p.put("sourceUrl", "https://maps.google.com/x"))).containsExactly("sourceUrl");
        assertThat(fieldsAfter(p -> p.putNull("licenseUrl"))).containsExactly("licenseUrl");
        assertThat(fieldsAfter(p -> p.put("licenseUrl", "javascript:alert(1)"))).containsExactly("licenseUrl");
        assertThat(fieldsAfter(p -> p.put("imageUrl", "https://example.com/a.jpg"))).containsExactly("imageUrl");
        assertThat(fieldsAfter(p -> p.put("imageUrl", "http://upload.wikimedia.org/a.jpg")))
                .containsExactly("imageUrl");
        assertThat(fieldsAfter(p -> p.remove("sourceRef"))).containsExactly("sourceRef");
        for (String license : List.of("CC BY-NC 4.0", "CC BY-ND 4.0", "CC BY-NC-SA 2.0", "All rights reserved", "GFDL",
                "")) {
            assertThat(fieldsAfter(p -> p.put("license", license))).as(license).containsExactly("license");
        }
    }

    @Test
    void duplicatesAndLimit() throws Exception {
        assertThat(file(photo(REF, "A.jpg"), photo(REF, "A.jpg")).validate(CODES)).extracting(Issue::field)
                .containsExactly("imageUrl");
        ObjectNode[] six = Stream.of("1", "2", "3", "4", "5", "6").map(n -> photo(REF, n + ".jpg"))
                .toArray(ObjectNode[]::new);
        assertThat(file(six).validate(CODES)).extracting(Issue::field).containsExactly("photos");
        assertThat(file(photo(REF, "A.jpg")).validate(Set.of("da_nang"))).extracting(Issue::field)
                .containsExactly("destination");
    }

    @Test
    void unknownField_parseError() {
        assertThatThrownBy(() -> file(photo(REF, "A.jpg").put("licence", "x")))
                .isInstanceOf(PlaceFile.ParseException.class);
    }

    @TestFactory
    Stream<DynamicTest> committedFiles_validAndPlacesExist() throws IOException {
        List<Path> files;
        try (Stream<Path> list = Files.list(PHOTOS)) {
            files = list.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        assertThat(files).isNotEmpty();
        Set<String> codes = PlaceDataFilesTest.destinationCodes();
        return files.stream().map(p -> DynamicTest.dynamicTest(p.getFileName().toString(), () -> {
            PlacePhotoFile photos;
            try (InputStream in = Files.newInputStream(p)) {
                photos = PlacePhotoFile.read(in);
            }
            assertThat(p.getFileName()).hasToString(photos.destination() + ".json");
            assertThat(photos.validate(codes)).isEmpty();
            PlaceFile places;
            try (InputStream in = Files.newInputStream(Path.of("data", "places", photos.destination() + ".json"))) {
                places = PlaceFile.read(in);
            }
            Set<String> refs = places.places().stream().map(PlaceFile.Entry::sourceRef).collect(Collectors.toSet());
            assertThat(refs).containsAll(photos.photos().stream().map(PlacePhotoFile.Entry::sourceRef).toList());
        }));
    }
}
