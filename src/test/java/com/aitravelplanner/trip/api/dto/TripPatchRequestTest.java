package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.trip.application.TripPatch;
import com.aitravelplanner.trip.application.TripValidator;
import com.aitravelplanner.trip.domain.Trip;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-007 · đọc body merge-patch ({@code trip-api.md} §2.5): vắng ≠ {@code null}, kiểu JSON chặt, gộp với chuyến đi. */
@JsonTest
class TripPatchRequestTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HOI_AN = UUID.fromString("01900000-0000-7000-8000-000000000003");
    static final String DA_LAT = "01900000-0000-7000-8000-000000000004";

    @Autowired
    ObjectMapper mapper;

    TripPatch parse(String json) throws Exception {
        return TripPatchRequest.parse(mapper.readTree(json));
    }

    static Trip current() {
        return new Trip(UUID.fromString("01900000-0000-7000-8000-0000000b0001"),
                UUID.fromString("01900000-0000-7000-8000-0000000a0001"), 3,
                List.of(new Trip.Stop(DA_NANG, "Đà Nẵng", 1), new Trip.Stop(HOI_AN, "Hội An", 2)),
                LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-03"), "Asia/Ho_Chi_Minh", 10_000_000L,
                LocalTime.of(7, 30), LocalTime.of(18, 0), 2, List.of(Interest.FOOD, Interest.NATURE),
                TransportMode.PLANE, false, List.of(),
                Instant.parse("2026-10-26T07:00:00Z"), Instant.parse("2026-10-26T08:00:00Z"));
    }

    @Test
    void absentField_isNotPresent_nullField_isPresentWithNull() throws Exception {
        TripPatch p = parse("{\"version\":3,\"returnTime\":null,\"travelerCount\":4}");

        assertThat(p.version()).isEqualTo(3);
        assertThat(p.returnTime().present()).isTrue();
        assertThat(p.returnTime().value()).isNull();
        assertThat(p.travelerCount().present()).isTrue();
        assertThat(p.travelerCount().value()).isEqualTo(4);
        assertThat(p.departureTime().present()).isFalse();
        assertThat(p.destinationIds().present()).isFalse();
        assertThat(p.startDate().present()).isFalse();
    }

    @Test
    void unknownFields_areIgnored() throws Exception {
        TripPatch p = parse("{\"version\":1,\"id\":\"x\",\"hasItinerary\":true,\"itineraryMismatch\":true}");
        assertThat(p.version()).isEqualTo(1);
    }

    @Test
    void missingOrNullVersion_isCommonValidationFailedOnVersion() {
        for (String json : List.of("{\"travelerCount\":3}", "{\"version\":null}", "{}")) {
            assertThatThrownBy(() -> parse(json))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.code()).isEqualTo(ErrorCode.COMMON_VALIDATION_FAILED);
                        @SuppressWarnings("unchecked")
                        List<FieldErrorItem> items = (List<FieldErrorItem>) e.details().get(ApiError.DETAIL_FIELD_ERRORS);
                        assertThat(items).extracting(FieldErrorItem::field).containsExactly("version");
                    });
        }
    }

    @Test
    void wrongJsonType_isBadRequest() {
        for (String json : List.of("{\"version\":\"1\"}", "{\"version\":1.5}", "{\"version\":99999999999}",
                "{\"version\":1,\"budgetVnd\":10.5}", "{\"version\":1,\"travelerCount\":\"3\"}",
                "{\"version\":1,\"startDate\":20261201}", "{\"version\":1,\"destinationIds\":\"x\"}",
                "{\"version\":1,\"destinationIds\":[1]}", "{\"version\":1,\"interests\":[true]}",
                "{\"version\":1,\"preferredTransport\":[\"plane\"]}", "[]", "\"x\"", "null")) {
            assertThatThrownBy(() -> parse(json))
                    .as(json)
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.code()).isEqualTo(ErrorCode.COMMON_BAD_REQUEST));
        }
    }

    @Test
    void merge_keepsAbsent_overwritesPresent_clearsNull() throws Exception {
        TripPatch p = parse("{\"version\":3,\"destinationIds\":[\"" + DA_LAT + "\",\"" + DA_NANG + "\"],"
                + "\"endDate\":\"2026-12-04\",\"returnTime\":null,\"interests\":null,\"travelerCount\":5}");

        TripValidator.Input in = p.mergeInto(current());

        assertThat(in.destinationIds()).containsExactly(DA_LAT, DA_NANG.toString());
        assertThat(in.startDate()).isEqualTo("2026-12-01");
        assertThat(in.endDate()).isEqualTo("2026-12-04");
        assertThat(in.budgetVnd()).isEqualTo(10_000_000L);
        assertThat(in.departureTime()).isEqualTo("07:30");
        assertThat(in.returnTime()).isNull();
        assertThat(in.travelerCount()).isEqualTo(5);
        assertThat(in.interests()).isNull();
        assertThat(in.preferredTransport()).isEqualTo("plane");
        assertThat(p.checksStartDate()).isFalse();
    }

    @Test
    void merge_onlyVersion_reproducesCurrentTrip() throws Exception {
        TripValidator.Input in = parse("{\"version\":3}").mergeInto(current());

        assertThat(in.destinationIds()).containsExactly(DA_NANG.toString(), HOI_AN.toString());
        assertThat(in.startDate()).isEqualTo("2026-12-01");
        assertThat(in.endDate()).isEqualTo("2026-12-03");
        assertThat(in.returnTime()).isEqualTo("18:00");
        assertThat(in.travelerCount()).isEqualTo(2);
        assertThat(in.interests()).containsExactly("food", "nature");
        assertThat(in.preferredTransport()).isEqualTo("plane");
    }

    @Test
    void merge_requiredFieldNull_becomesMissing_startDatePresent_turnsOnPastCheck() throws Exception {
        TripPatch p = parse("{\"version\":3,\"startDate\":null,\"budgetVnd\":null}");
        TripValidator.Input in = p.mergeInto(current());

        assertThat(in.startDate()).isNull();
        assertThat(in.budgetVnd()).isNull();
        assertThat(p.checksStartDate()).isTrue();
    }
}
