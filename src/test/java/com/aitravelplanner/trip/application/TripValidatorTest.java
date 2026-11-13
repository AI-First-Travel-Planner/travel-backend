package com.aitravelplanner.trip.application;

import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.trip.domain.Trip;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** TASK-005 · AC-BE-15.2 → 15.6, AC-BE-16.2 → 16.4 · bộ kiểm là hàm thuần (rule 03 luật 2). */
class TripValidatorTest {

    static final String HA_NOI = "01900000-0000-7000-8000-000000000001";
    static final String DA_NANG = "01900000-0000-7000-8000-000000000002";
    static final String HOI_AN = "01900000-0000-7000-8000-000000000003";
    static final String DA_LAT = "01900000-0000-7000-8000-000000000004";
    static final String TP_HCM = "01900000-0000-7000-8000-000000000005";
    static final String VUNG_TAU = "01900000-0000-7000-8000-000000000006";
    static final Set<UUID> CATALOG = Set.of(HA_NOI, DA_NANG, HOI_AN, DA_LAT, TP_HCM, VUNG_TAU).stream()
            .map(UUID::fromString).collect(java.util.stream.Collectors.toSet());

    /** 10/11/2026 03:00 UTC = 10:00 giờ Việt Nam ⇒ hôm nay là 2026-11-10. */
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T03:00:00Z"), ZoneOffset.UTC);

    static TripValidator.Input input(List<String> destinationIds, String start, String end, Long budget) {
        return new TripValidator.Input(destinationIds, start, end, budget, null, null, null, null, null);
    }

    static TripValidator.Input minimal() {
        return input(List.of(DA_NANG, HOI_AN), "2026-12-01", "2026-12-03", 10_000_000L);
    }

    static Trip.Draft valid(TripValidator.Input in) {
        TripValidator.Result r = TripValidator.validate(in, CATALOG, CLOCK);
        assertThat(r).isInstanceOf(TripValidator.Valid.class);
        return ((TripValidator.Valid) r).draft();
    }

    static List<FieldErrorItem> errors(TripValidator.Input in) {
        return errors(in, CLOCK);
    }

    static List<FieldErrorItem> errors(TripValidator.Input in, Clock clock) {
        TripValidator.Result r = TripValidator.validate(in, CATALOG, clock);
        assertThat(r).isInstanceOf(TripValidator.Invalid.class);
        return ((TripValidator.Invalid) r).fieldErrors();
    }

    static TripValidator.Input withOptional(String dep, String ret, Integer travelers, List<String> interests,
                                            String transport) {
        TripValidator.Input m = minimal();
        return new TripValidator.Input(m.destinationIds(), m.startDate(), m.endDate(), m.budgetVnd(), dep, ret,
                travelers, interests, transport);
    }

    @Test
    void minimalValidInput_keepsOrderAndComputesCalendarDays() {
        Trip.Draft d = valid(minimal());
        assertThat(d.destinationIds()).containsExactly(UUID.fromString(DA_NANG), UUID.fromString(HOI_AN));
        assertThat(d.startDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(d.endDate()).isEqualTo(LocalDate.of(2026, 12, 3));
        assertThat(d.calendarDays()).isEqualTo(3);
        assertThat(d.budgetVnd()).isEqualTo(10_000_000L);
        assertThat(d.departureTime()).isNull();
        assertThat(d.returnTime()).isNull();
        assertThat(d.travelerCount()).isNull();
        assertThat(d.interests()).isNull();
        assertThat(d.preferredTransport()).isNull();
    }

    @Test
    void optionalValues_areParsed() {
        Trip.Draft d = valid(withOptional("07:30", "18:00", 3, List.of("food", "culture_history"), "motorbike"));
        assertThat(d.departureTime()).isEqualTo(LocalTime.of(7, 30));
        assertThat(d.returnTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(d.travelerCount()).isEqualTo(3);
        assertThat(d.interests()).containsExactly(Interest.FOOD, Interest.CULTURE_HISTORY);
        assertThat(d.preferredTransport()).isEqualTo(TransportMode.MOTORBIKE);
    }

    @Test
    void missingRequiredFields_areReportedAtEachField() {
        assertThat(errors(input(null, null, null, null)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(
                        tuple("destinationIds", "TRIP_FIELD_REQUIRED"),
                        tuple("startDate", "TRIP_FIELD_REQUIRED"),
                        tuple("endDate", "TRIP_FIELD_REQUIRED"),
                        tuple("budgetVnd", "TRIP_FIELD_REQUIRED"));
    }

    @Test
    void startYesterdayAndEndMissing_reportsBothErrors() {
        assertThat(errors(input(List.of(DA_NANG), "2026-11-09", null, 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(
                        tuple("startDate", "TRIP_START_DATE_IN_PAST"),
                        tuple("endDate", "TRIP_FIELD_REQUIRED"));
    }

    @Test
    void startToday_isValid() {
        assertThat(valid(input(List.of(DA_NANG), "2026-11-10", "2026-11-10", 1L)).calendarDays()).isEqualTo(1);
    }

    @Test
    void today_isComputedInHoChiMinhTimezone() {
        // 30/11 17:30 UTC = 01/12 00:30 giờ Việt Nam ⇒ 30/11 đã là quá khứ.
        Clock lateUtc = Clock.fixed(Instant.parse("2026-11-30T17:30:00Z"), ZoneOffset.UTC);
        assertThat(errors(input(List.of(DA_NANG), "2026-11-30", "2026-12-01", 1L), lateUtc))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("startDate", "TRIP_START_DATE_IN_PAST"));
        // 30/11 16:59 UTC = 30/11 23:59 giờ Việt Nam ⇒ vẫn là hôm nay.
        Clock beforeMidnight = Clock.fixed(Instant.parse("2026-11-30T16:59:00Z"), ZoneOffset.UTC);
        assertThat(TripValidator.validate(input(List.of(DA_NANG), "2026-11-30", "2026-12-01", 1L), CATALOG,
                beforeMidnight)).isInstanceOf(TripValidator.Valid.class);
    }

    @Test
    void endBeforeStart_onlyReportsEndBeforeStart() {
        assertThat(errors(input(List.of(DA_NANG, HOI_AN, DA_LAT), "2026-12-05", "2026-12-01", 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("endDate", "TRIP_END_BEFORE_START"));
    }

    @Test
    void fourteenDays_isValid_fifteenDays_isTooMany() {
        assertThat(valid(input(List.of(DA_NANG), "2026-12-01", "2026-12-14", 1L)).calendarDays()).isEqualTo(14);
        assertThat(errors(input(List.of(DA_NANG), "2026-12-01", "2026-12-15", 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("endDate", "TRIP_TOO_MANY_DAYS"));
    }

    @Test
    void badDateFormat_isFormatInvalid_andSkipsDayBasedChecks() {
        assertThat(errors(input(List.of(DA_NANG, HOI_AN, DA_LAT), "2026-13-01", "2026-12-02", 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("startDate", "TRIP_FIELD_FORMAT_INVALID"));
        assertThat(errors(input(List.of(DA_NANG), "2026-12-01", "01/12/2026", 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("endDate", "TRIP_FIELD_FORMAT_INVALID"));
        assertThat(errors(input(List.of(DA_NANG), "2026-02-30", "2026-12-01", 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("startDate", "TRIP_FIELD_FORMAT_INVALID"));
    }

    @Test
    void destinationCount_zeroOrSix_isInvalid_oneAndFive_areValid() {
        assertThat(errors(input(List.of(), "2026-12-01", "2026-12-05", 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("destinationIds", "TRIP_DESTINATION_COUNT_INVALID"));
        assertThat(valid(input(List.of(HA_NOI), "2026-12-01", "2026-12-05", 1L)).destinationIds()).hasSize(1);
        assertThat(valid(input(List.of(HA_NOI, DA_NANG, HOI_AN, DA_LAT, TP_HCM), "2026-12-01", "2026-12-05", 1L))
                .destinationIds()).hasSize(5);
        List<String> six = new ArrayList<>(List.of(HA_NOI, DA_NANG, HOI_AN, DA_LAT, TP_HCM, VUNG_TAU));
        assertThat(errors(input(six, "2026-12-01", "2026-12-14", 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("destinationIds", "TRIP_DESTINATION_COUNT_INVALID"));
    }

    @Test
    void destinationsEqualToDays_isValid_moreThanDays_exceeds() {
        assertThat(valid(input(List.of(DA_NANG, HOI_AN), "2026-12-01", "2026-12-02", 1L)).calendarDays())
                .isEqualTo(2);
        assertThat(errors(input(List.of(DA_NANG, HOI_AN, DA_LAT), "2026-12-01", "2026-12-02", 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("destinationIds", "TRIP_DESTINATIONS_EXCEED_DAYS"));
    }

    @Test
    void exceedDays_countsSubmittedElements_evenWhenAnElementIsInvalid() {
        // TASK-005 §6: EXCEED_DAYS so số phần tử gửi lên với calendarDays.
        String unknown = "01900000-0000-7000-8000-000000000099";
        assertThat(errors(input(List.of(DA_NANG, HOI_AN, unknown), "2026-12-01", "2026-12-02", 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(
                        tuple("destinationIds[2]", "TRIP_DESTINATION_NOT_SUPPORTED"),
                        tuple("destinationIds", "TRIP_DESTINATIONS_EXCEED_DAYS"));
    }

    @Test
    void unknownOrMalformedOrDuplicatedDestination_isReportedAtIndex() {
        String unknown = "01900000-0000-7000-8000-000000000099";
        assertThat(errors(input(List.of(DA_NANG, "abc", unknown, DA_NANG), "2026-12-01", "2026-12-05", 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(
                        tuple("destinationIds[1]", "TRIP_FIELD_FORMAT_INVALID"),
                        tuple("destinationIds[2]", "TRIP_DESTINATION_NOT_SUPPORTED"),
                        tuple("destinationIds[3]", "TRIP_DESTINATION_DUPLICATED"));
    }

    @Test
    void nullDestinationElement_isFormatInvalid() {
        assertThat(errors(input(Arrays.asList(DA_NANG, null), "2026-12-01", "2026-12-05", 1L)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("destinationIds[1]", "TRIP_FIELD_FORMAT_INVALID"));
    }

    @Test
    void budgetZeroOrNegative_isNotPositive() {
        for (long budget : new long[]{0L, -1L}) {
            assertThat(errors(input(List.of(DA_NANG), "2026-12-01", "2026-12-02", budget)))
                    .extracting(FieldErrorItem::field, FieldErrorItem::code)
                    .containsExactly(tuple("budgetVnd", "TRIP_BUDGET_NOT_POSITIVE"));
        }
    }

    @Test
    void travelerCount_boundaries() {
        assertThat(valid(withOptional(null, null, 1, null, null)).travelerCount()).isEqualTo(1);
        assertThat(valid(withOptional(null, null, 20, null, null)).travelerCount()).isEqualTo(20);
        for (int n : new int[]{0, 21}) {
            assertThat(errors(withOptional(null, null, n, null, null)))
                    .extracting(FieldErrorItem::field, FieldErrorItem::code)
                    .containsExactly(tuple("travelerCount", "TRIP_TRAVELER_COUNT_OUT_OF_RANGE"));
        }
    }

    @Test
    void interests_emptyEnumInvalidAndDuplicates() {
        assertThat(errors(withOptional(null, null, null, List.of(), null)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("interests", "TRIP_INTERESTS_EMPTY"));
        assertThat(errors(withOptional(null, null, null, List.of("food", "skiing"), null)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("interests[1]", "TRIP_ENUM_INVALID"));
        assertThat(valid(withOptional(null, null, null, List.of("food", "beach", "food"), null)).interests())
                .containsExactly(Interest.FOOD, Interest.BEACH);
    }

    @Test
    void preferredTransport_unknown_isEnumInvalid() {
        assertThat(errors(withOptional(null, null, null, null, "rocket")))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("preferredTransport", "TRIP_ENUM_INVALID"));
    }

    @Test
    void badTimeFormat_isFormatInvalid() {
        assertThat(errors(withOptional("25:00", "8:00", null, null, null)))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(
                        tuple("departureTime", "TRIP_FIELD_FORMAT_INVALID"),
                        tuple("returnTime", "TRIP_FIELD_FORMAT_INVALID"));
    }

    @Test
    void returnTimeBeforeDepartureTime_isAllowed_CQ_TR_06() {
        TripValidator.Input in = new TripValidator.Input(List.of(DA_NANG), "2026-12-01", "2026-12-01", 1L,
                "18:00", "08:00", null, null, null);
        assertThat(valid(in).returnTime()).isEqualTo(LocalTime.of(8, 0));
    }

    @Test
    void manyErrors_areAllReturnedTogether() {
        TripValidator.Input in = new TripValidator.Input(List.of(), "2026-11-09", null, 0L, null, null, 0,
                List.of(), "rocket");
        assertThat(errors(in))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(
                        tuple("destinationIds", "TRIP_DESTINATION_COUNT_INVALID"),
                        tuple("startDate", "TRIP_START_DATE_IN_PAST"),
                        tuple("endDate", "TRIP_FIELD_REQUIRED"),
                        tuple("budgetVnd", "TRIP_BUDGET_NOT_POSITIVE"),
                        tuple("travelerCount", "TRIP_TRAVELER_COUNT_OUT_OF_RANGE"),
                        tuple("interests", "TRIP_INTERESTS_EMPTY"),
                        tuple("preferredTransport", "TRIP_ENUM_INVALID"));
    }

    @Test
    void fieldError_carriesVietnameseMessage() {
        assertThat(errors(input(List.of(DA_NANG), "2026-12-01", "2026-12-02", 0L)))
                .extracting(FieldErrorItem::messageVi)
                .containsExactly("Ngân sách phải lớn hơn 0.");
    }

    // --- TASK-007 · CQ-TR-03: PATCH chỉ kiểm "ngày đi trước hôm nay" khi request có startDate ---

    @Test
    void pastStartCheckOff_pastStartDateAccepted() {
        TripValidator.Result r = TripValidator.validate(
                input(List.of(DA_NANG, HOI_AN), "2026-11-09", "2026-11-11", 10_000_000L), CATALOG, CLOCK, false);
        assertThat(r).isInstanceOf(TripValidator.Valid.class);
        assertThat(((TripValidator.Valid) r).draft().startDate()).isEqualTo(LocalDate.parse("2026-11-09"));
    }

    @Test
    void pastStartCheckOff_otherRulesStillApply() {
        TripValidator.Result r = TripValidator.validate(
                input(List.of(DA_NANG), "2026-11-09", "2026-11-08", 10_000_000L), CATALOG, CLOCK, false);
        assertThat(r).isInstanceOf(TripValidator.Invalid.class);
        assertThat(((TripValidator.Invalid) r).fieldErrors())
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("endDate", "TRIP_END_BEFORE_START"));
    }

    @Test
    void pastStartCheckOn_behavesLikePost() {
        TripValidator.Result r = TripValidator.validate(
                input(List.of(DA_NANG), "2026-11-09", "2026-11-10", 10_000_000L), CATALOG, CLOCK, true);
        assertThat(r).isInstanceOf(TripValidator.Invalid.class);
        assertThat(((TripValidator.Invalid) r).fieldErrors())
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("startDate", "TRIP_START_DATE_IN_PAST"));
    }
}
