package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.itinerary.api.dto.AddActivityRequest;
import com.aitravelplanner.itinerary.application.ItineraryAddService.NewPlace;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.PlaceOrigin;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** TASK-172 §10 TC-03 — dữ liệu nơi người dùng tự thêm (§6.1). */
class CustomPlaceInputTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final String AT = "{\"lat\":16.0471234,\"lng\":108.2067891}";
    static final String PLACE_ID = "01900000-0000-7000-8000-0000000e0204";

    /** Body đúng, {@code custom} chỉ có loại; ca test thêm tên, địa chỉ, toạ độ. */
    static ObjectNode body(String source) {
        ObjectNode body = JSON.createObjectNode().put("itineraryVersion", 1).put("source", source)
                .put("date", "2026-12-20");
        body.putObject("custom").put("name", "Nhà cô Ba").put("kind", "dining");
        return body;
    }

    static ObjectNode custom(ObjectNode body) {
        return (ObjectNode) body.get("custom");
    }

    static CustomPlaceInput read(ObjectNode body) {
        return new AddActivityRequest(body).toNewPlace().custom();
    }

    static CustomPlaceInput named(String name) {
        ObjectNode body = body("manual");
        custom(body).put("name", name);
        return read(body);
    }

    static CustomPlaceInput at(String source, String coordinates) throws Exception {
        ObjectNode body = body(source);
        if (coordinates != null) {
            custom(body).set("coordinates", JSON.readTree(coordinates));
        }
        return read(body);
    }

    static void assertInvalid(CustomPlaceInput input, String... fields) {
        assertThat(input.errors()).extracting(FieldErrorItem::field).containsExactly(fields);
        assertThat(input.errors()).allSatisfy(e -> {
            assertThat(e.code()).isEqualTo("ITINERARY_CUSTOM_PLACE_INVALID");
            assertThat(e.messageVi()).isEqualTo(ErrorCode.ITINERARY_CUSTOM_PLACE_INVALID.messageVi());
        });
    }

    static List<String> commonErrors(ObjectNode body) {
        ApiException e = catchThrowableOfType(ApiException.class, () -> new AddActivityRequest(body).toNewPlace());
        assertThat(e.code()).isEqualTo(ErrorCode.COMMON_VALIDATION_FAILED);
        @SuppressWarnings("unchecked")
        List<FieldErrorItem> errors = (List<FieldErrorItem>) e.details().get(ApiError.DETAIL_FIELD_ERRORS);
        return errors.stream().map(FieldErrorItem::field).toList();
    }

    @Test
    void tc03_name_keptAsReceived() {
        CustomPlaceInput input = named(" Nhà cô Ba ");

        assertThat(input.errors()).isEmpty();
        assertThat(input.name()).isEqualTo(" Nhà cô Ba ");
        assertThat(input.kind()).isEqualTo(PlaceType.DINING);
        assertThat(input.origin()).isEqualTo(PlaceOrigin.USER_MANUAL);
        assertThat(input.address()).isNull();
        assertThat(input.lat()).isNull();
        assertThat(input.lng()).isNull();
    }

    @Test
    void tc03_nameLength_countedByCodePoint() {
        assertThat(named("ế".repeat(100)).errors()).isEmpty();
        assertInvalid(named("ế".repeat(101)), "custom.name");
        assertThat(named("🏠".repeat(100)).errors()).isEmpty();
        assertInvalid(named("🏠".repeat(101)), "custom.name");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "   ", "\n", "\r\n\t", "\u00a0", " \u00a0\u202f\u2007\u3000 "})
    void tc03_blankName(String name) {
        assertInvalid(named(name), "custom.name");
    }

    /** PostgreSQL không lưu được ký tự rỗng và nửa cặp thay thế. */
    @ParameterizedTest
    @ValueSource(strings = {"\\u0000", "Nhà\\u0000cô Ba", "Nhà \\ud83d", "\\udfe0 Nhà"})
    void tc03_textTheDatabaseCannotStore(String escaped) throws Exception {
        ObjectNode body = body("manual");
        custom(body).set("name", JSON.readTree("\"" + escaped + "\""));
        custom(body).set("address", JSON.readTree("\"" + escaped + "\""));

        assertInvalid(read(body), "custom.name", "custom.address");
    }

    @Test
    void tc03_nameMissingOrNotText() throws Exception {
        for (String name : List.of("null", "12", "[\"Nhà\"]", "{}", "true")) {
            ObjectNode body = body("manual");
            custom(body).set("name", JSON.readTree(name));
            assertInvalid(read(body), "custom.name");
        }
        ObjectNode missing = body("manual");
        custom(missing).remove("name");
        assertInvalid(read(missing), "custom.name");
    }

    @Test
    void tc03_address() {
        ObjectNode body = body("manual");
        custom(body).putNull("address");
        assertThat(read(body).errors()).isEmpty();
        assertThat(read(body).address()).isNull();
        custom(body).put("address", "đ".repeat(200));
        assertThat(read(body).errors()).isEmpty();
        assertThat(read(body).address()).isEqualTo("đ".repeat(200));
        custom(body).put("address", "đ".repeat(201));
        assertInvalid(read(body), "custom.address");
        custom(body).put("address", 12);
        assertInvalid(read(body), "custom.address");
    }

    @Test
    void tc03_pinned_coordinatesKept() throws Exception {
        CustomPlaceInput input = at("pinned", AT);

        assertThat(input.errors()).isEmpty();
        assertThat(input.origin()).isEqualTo(PlaceOrigin.USER_PINNED);
        assertThat(input.lat()).isEqualTo(16.0471234);
        assertThat(input.lng()).isEqualTo(108.2067891);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"lat\":0,\"lng\":0}", "{\"lat\":-90,\"lng\":-180}", "{\"lat\":90,\"lng\":180}"})
    void tc03_pinned_edgesAccepted(String coordinates) throws Exception {
        assertThat(at("pinned", coordinates).errors()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "{\"lat\":16.05}", "{\"lng\":108.2}", "{\"lat\":91,\"lng\":108.2}",
            "{\"lat\":-90.0001,\"lng\":108.2}", "{\"lat\":16.05,\"lng\":180.0001}", "{\"lat\":16.05,\"lng\":-181}",
            "{\"lat\":\"16.05\",\"lng\":108.2}", "{\"lat\":null,\"lng\":108.2}", "{\"lat\":1e999,\"lng\":108.2}",
            "[16.05,108.2]", "\"16.05,108.2\""})
    void tc03_pinned_badCoordinates(String coordinates) throws Exception {
        assertInvalid(at("pinned", coordinates), "custom.coordinates");
    }

    @Test
    void tc03_pinned_withoutCoordinates_manualWithCoordinates() throws Exception {
        assertInvalid(at("pinned", null), "custom.coordinates");
        assertInvalid(at("manual", AT), "custom.coordinates");
        assertInvalid(at("manual", "{}"), "custom.coordinates");
        assertThat(at("manual", "null").errors()).isEmpty();
    }

    @Test
    void tc03_everyWrongFieldReported() throws Exception {
        ObjectNode body = body("pinned");
        custom(body).put("name", " ").put("address", "x".repeat(201));

        assertInvalid(read(body), "custom.name", "custom.address", "custom.coordinates");
    }

    @Test
    void tc03_customOrKindMissing_commonValidation() throws Exception {
        for (String custom : List.of("null", "[]", "\"Nhà cô Ba\"")) {
            ObjectNode body = body("manual");
            body.set("custom", JSON.readTree(custom));
            assertThat(commonErrors(body)).containsExactly("custom");
        }
        ObjectNode missing = body("pinned");
        missing.remove("custom");
        assertThat(commonErrors(missing)).containsExactly("custom");
        for (String kind : List.of("null", "\"tour\"", "\"DINING\"", "\"\"", "1")) {
            ObjectNode body = body("manual");
            custom(body).set("kind", JSON.readTree(kind));
            assertThat(commonErrors(body)).containsExactly("custom.kind");
        }
    }

    @ParameterizedTest
    @CsvSource({"manual,attraction", "manual,dining", "pinned,lodging"})
    void tc03_kinds(String source, String kind) {
        ObjectNode body = body(source);
        custom(body).put("kind", kind);

        assertThat(read(body).kind().value()).isEqualTo(kind);
    }

    @Test
    void tc03_placeIdIgnoredForCustom_customIgnoredForCatalog() {
        for (String placeId : List.of(PLACE_ID, "abc")) {
            NewPlace place = new AddActivityRequest(body("manual").put("placeId", placeId)).toNewPlace();
            assertThat(place.placeId()).isNull();
            assertThat(place.custom()).isNotNull();
        }
        NewPlace catalog = new AddActivityRequest(body("catalog").put("placeId", PLACE_ID)).toNewPlace();
        assertThat(catalog.placeId()).hasToString(PLACE_ID);
        assertThat(catalog.custom()).isNull();
        assertThat(commonErrors(body("catalog"))).containsExactly("placeId");
        assertThat(commonErrors(body("tour").put("placeId", PLACE_ID))).containsExactly("source");
    }

    /** AC-T172-7 — in đối tượng ra nhật ký cũng không lộ. */
    @Test
    void toString_hasNoPrivateData() throws Exception {
        ObjectNode body = body("pinned");
        custom(body).put("address", "12 Trần Phú").set("coordinates", JSON.readTree(AT));
        AddActivityRequest request = new AddActivityRequest(body);
        NewPlace place = request.toNewPlace();

        assertThat(place.custom().errors()).isEmpty();
        for (Object o : List.of(request, place, place.custom())) {
            assertThat(o.toString()).doesNotContain("Nhà cô Ba", "12 Trần Phú", "16.047", "108.206");
        }
    }
}
