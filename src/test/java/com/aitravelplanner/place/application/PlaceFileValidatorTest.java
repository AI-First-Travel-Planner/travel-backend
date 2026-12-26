package com.aitravelplanner.place.application;

import com.aitravelplanner.place.application.PlaceFileValidator.Issue;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-020 · kiểm tệp (AC-T020-2, AC-T020-6) và độ phủ (AC-T020-5). */
class PlaceFileValidatorTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> CODES = Set.of("ha_noi", "da_nang");

    static ObjectNode sample() throws Exception {
        try (InputStream in = PlaceFileValidatorTest.class.getResourceAsStream("/places/ha_noi-sample.json")) {
            return (ObjectNode) JSON.readTree(in);
        }
    }

    static PlaceFile parse(ObjectNode node) throws Exception {
        return PlaceFile.read(new ByteArrayInputStream(JSON.writeValueAsBytes(node)));
    }

    private static List<Issue> errorsAfter(Consumer<ObjectNode> change) throws Exception {
        ObjectNode node = sample();
        change.accept(node);
        return PlaceFileValidator.validate(parse(node), CODES).errors();
    }

    private static ObjectNode place(ObjectNode root, int i) {
        return (ObjectNode) root.get("places").get(i);
    }

    @Test
    void sampleIsValid() throws Exception {
        assertThat(PlaceFileValidator.validate(parse(sample()), CODES).errors()).isEmpty();
    }

    @Test
    void brokenJson_parseError() {
        assertThatThrownBy(() -> PlaceFile.read(new ByteArrayInputStream("{\"destination\": ".getBytes(
                StandardCharsets.UTF_8)))).isInstanceOf(PlaceFile.ParseException.class);
    }

    @Test
    void unknownField_parseErrorWithPath() throws Exception {
        ObjectNode node = sample();
        place(node, 1).put("rating", 4.5);
        assertThatThrownBy(() -> parse(node)).isInstanceOf(PlaceFile.ParseException.class)
                .satisfies(e -> assertThat(((PlaceFile.ParseException) e).location()).isEqualTo("$.places[1].rating"));
    }

    @Test
    void wrongType_parseError() throws Exception {
        ObjectNode node = sample();
        ((ObjectNode) place(node, 0).get("visitDuration")).put("minutes", "chín mươi");
        assertThatThrownBy(() -> parse(node)).isInstanceOf(PlaceFile.ParseException.class);
    }

    @Test
    void unknownDestination() throws Exception {
        assertThat(errorsAfter(n -> n.put("destination", "sa_pa")))
                .extracting(Issue::field).containsExactly("destination");
    }

    @Test
    void duplicateSourceRef() throws Exception {
        assertThat(errorsAfter(n -> place(n, 1).put("sourceRef", "osm:way/23164428")))
                .contains(new Issue("osm:way/23164428", "sourceRef", "trùng trong tệp"));
    }

    @Test
    void badSourceRef() throws Exception {
        assertThat(errorsAfter(n -> place(n, 1).put("sourceRef", "google:abc")))
                .extracting(Issue::field).containsExactly("sourceRef");
    }

    @Test
    void coordinatesOutsideBounds() throws Exception {
        assertThat(errorsAfter(n -> ((ObjectNode) place(n, 1).get("coordinates")).put("lat", 16.05)))
                .containsExactly(new Issue("osm:node/1001", "coordinates", "nằm ngoài bounds"));
    }

    @Test
    void sameNameWithin50m() throws Exception {
        List<Issue> errors = errorsAfter(n -> {
            place(n, 1).put("name", "văn miếu – quốc tử giám ");
            ((ObjectNode) place(n, 1).get("coordinates")).put("lat", 21.0296).put("lng", 105.8355);
        });
        assertThat(errors).extracting(Issue::field).containsExactly("name");
    }

    @Test
    void sameNameFarAway_ok() throws Exception {
        assertThat(errorsAfter(n -> place(n, 1).put("name", "Văn Miếu – Quốc Tử Giám"))).isEmpty();
    }

    @Test
    void missingSourceOfValue() throws Exception {
        assertThat(errorsAfter(n -> ((ObjectNode) place(n, 0).get("price")).remove("source")))
                .containsExactly(new Issue("osm:way/23164428", "price.source", "thiếu nguồn"));
    }

    @Test
    void manualSourceWithoutUrl() throws Exception {
        assertThat(errorsAfter(n -> ((ObjectNode) place(n, 0).get("openingHours").get("source")).remove("url")))
                .containsExactly(new Issue("osm:way/23164428", "openingHours.source.url", "nguồn nhập tay phải có url"));
    }

    @Test
    void missingDay() throws Exception {
        assertThat(errorsAfter(n -> ((ArrayNode) place(n, 0).get("openingHours").get("weekly")).remove(6)))
                .extracting(Issue::field).containsExactly("openingHours.weekly");
    }

    @Test
    void overlappingPeriods() throws Exception {
        List<Issue> errors = errorsAfter(n -> {
            ArrayNode periods = (ArrayNode) place(n, 2).get("openingHours").get("weekly").get(5).get("periods");
            ((ObjectNode) periods.get(0)).put("close", "18:00");
        });
        assertThat(errors).containsExactly(new Issue("manual:bia-hoi-ta-hien", "openingHours.weekly[6].periods",
                "các ca chồng nhau"));
    }

    @Test
    void openEqualsClose() throws Exception {
        List<Issue> errors = errorsAfter(n -> ((ObjectNode) place(n, 0).get("openingHours").get("weekly").get(0)
                .get("periods").get(0)).put("close", "08:00"));
        assertThat(errors).extracting(Issue::reason).containsExactly("open trùng close: 08:00");
    }

    @Test
    void closedDayWithPeriods() throws Exception {
        List<Issue> errors = errorsAfter(n -> ((ObjectNode) place(n, 0).get("openingHours").get("weekly").get(0))
                .put("isClosed", true));
        assertThat(errors).extracting(Issue::field).containsExactly("openingHours.weekly[1].periods");
    }

    @Test
    void overnightPeriodValid_andCounted() throws Exception {
        PlaceFileValidator.Result r = PlaceFileValidator.validate(parse(sample()), CODES);
        assertThat(r.errors()).isEmpty();
        assertThat(r.coverage().overnightPeriods()).isEqualTo(6);
    }

    @Test
    void durationZero_andOnNonAttraction() throws Exception {
        List<Issue> errors = errorsAfter(n -> {
            ((ObjectNode) place(n, 0).get("visitDuration")).put("minutes", 0);
            place(n, 3).set("visitDuration", JSON.createObjectNode().put("minutes", 60)
                    .set("source", JSON.createObjectNode().put("name", "OSM")));
        });
        assertThat(errors).containsExactlyInAnyOrder(
                new Issue("osm:way/23164428", "visitDuration.minutes", "số nguyên 1–1440"),
                new Issue("osm:relation/2002", "visitDuration", "chỉ dành cho attraction"));
    }

    @Test
    void negativePrice() throws Exception {
        assertThat(errorsAfter(n -> ((ObjectNode) place(n, 3).get("price")).put("amountVnd", -1)))
                .containsExactly(new Issue("osm:relation/2002", "price.amountVnd", "số nguyên ≥ 0"));
    }

    @Test
    void dishesOnlyDining_andTrackingUrl() throws Exception {
        List<Issue> errors = errorsAfter(n -> {
            place(n, 1).set("dishes", JSON.createArrayNode().add("phở"));
            place(n, 0).put("providerUrl", "https://vanmieu.gov.vn/?utm_source=x");
        });
        assertThat(errors).extracting(Issue::field).containsExactlyInAnyOrder("dishes", "providerUrl");
    }

    @Test
    void unknownInterestTag() throws Exception {
        assertThat(errorsAfter(n -> ((ArrayNode) place(n, 1).get("interestTags")).add("nightlife")))
                .extracting(Issue::field).containsExactly("interestTags");
    }

    @Test
    void manyErrors_allListed() throws Exception {
        List<Issue> errors = errorsAfter(n -> {
            n.put("destination", "sa_pa");
            place(n, 0).put("type", "museum");
            place(n, 1).put("name", " ");
            ((ObjectNode) place(n, 3).get("price")).put("amountVnd", -5);
        });
        assertThat(errors).extracting(Issue::field)
                .containsExactlyInAnyOrder("destination", "type", "name", "price.amountVnd");
    }

    @Test
    void coverage() throws Exception {
        PlaceFileValidator.Coverage c = PlaceFileValidator.validate(parse(sample()), CODES).coverage();
        assertThat(c.attractions()).isEqualTo(2);
        assertThat(c.dinings()).isEqualTo(1);
        assertThat(c.lodgings()).isEqualTo(1);
        assertThat(c.durationPct()).isEqualTo(50.0);
        assertThat(c.openingHoursPct()).isEqualTo(50.0);
        assertThat(c.pricePct()).isEqualTo(50.0);
        assertThat(c.ratingPct()).isZero();
        assertThat(c.taggedPct()).isEqualTo(66.7);
        assertThat(c.untaggedNames()).containsExactly("Bia hơi Tạ Hiện");
        assertThat(String.join("\n", c.lines())).contains("Thiếu nhãn (1): Bia hơi Tạ Hiện");
    }

    /** TASK-106 TC-12 · AC-BE-44.8. Phần tử 0 là điểm tham quan, 2 là quán ăn. */
    @Test
    void detailFields_atLimit_valid() throws Exception {
        assertThat(errorsAfter(n -> {
            place(n, 0).put("address", "a".repeat(255)).put("category", "temple_church");
            place(n, 0).putObject("introduction").put("text", "b".repeat(1000)).put("sourceUrl", "https://example.org/a");
            place(n, 2).put("address", "Phố Tạ Hiện, Hà Nội");
        })).isEmpty();
    }

    @Test
    void detailFields_invalid() throws Exception {
        assertThat(errorsAfter(n -> place(n, 0).put("address", "a".repeat(256))))
                .extracting(Issue::field).containsExactly("address");
        assertThat(errorsAfter(n -> place(n, 0).put("address", "  ")))
                .extracting(Issue::field).containsExactly("address");
        assertThat(errorsAfter(n -> place(n, 0).put("category", "karaoke")))
                .extracting(Issue::field).containsExactly("category");
        assertThat(errorsAfter(n -> place(n, 2).put("category", "landmark")))
                .extracting(Issue::field).containsExactly("category");
        assertThat(errorsAfter(n -> place(n, 0).putObject("introduction").put("text", "b".repeat(1001))
                .put("sourceUrl", "https://example.org/a")))
                .extracting(Issue::field).containsExactly("introduction.text");
        assertThat(errorsAfter(n -> place(n, 0).putObject("introduction")))
                .extracting(Issue::field).containsExactly("introduction.text", "introduction.sourceUrl");
        assertThat(errorsAfter(n -> place(n, 0).putObject("introduction").put("text", "b")
                .put("sourceUrl", "http://example.org/a")))
                .extracting(Issue::field).containsExactly("introduction.sourceUrl");
    }

    /** TASK-108 TC-04 · AC-BE-44.9. */
    @Test
    void diningCategoryAndPhone_valid() throws Exception {
        for (String category : List.of("restaurant", "cafe", "street_food", "seafood", "dessert_drinks", "bar")) {
            assertThat(errorsAfter(n -> place(n, 2).put("diningCategory", category))).as(category).isEmpty();
        }
        for (String phone : List.of("+84312345678", "+84912345678", "+842438223652", "18001234", "1900123456")) {
            assertThat(errorsAfter(n -> place(n, 0).put("phone", phone))).as(phone).isEmpty();
        }
    }

    /** TASK-108 TC-05 · AC-BE-44.9. */
    @Test
    void diningCategoryAndPhone_invalid() throws Exception {
        assertThat(errorsAfter(n -> place(n, 2).put("diningCategory", "karaoke")))
                .extracting(Issue::field).containsExactly("diningCategory");
        assertThat(errorsAfter(n -> place(n, 0).put("diningCategory", "cafe")))
                .extracting(Issue::field).containsExactly("diningCategory");
        for (String phone : List.of("", "+84 912 345 678", "0912345678", "+8491234567", "+841265206103",
                "+84439342253", "+8424382236520", "1900123", "+84912345678;+84912345679")) {
            assertThat(errorsAfter(n -> place(n, 0).put("phone", phone))).as(phone)
                    .extracting(Issue::field).containsExactly("phone");
        }
    }
}
