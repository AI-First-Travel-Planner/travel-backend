package com.aitravelplanner.assistant.domain;

import com.aitravelplanner.assistant.domain.TripDraft.Missing;
import com.aitravelplanner.assistant.domain.TripDraft.Problem;
import com.aitravelplanner.assistant.domain.TripDraft.Said;
import com.aitravelplanner.assistant.domain.TripDraft.Stop;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-205 §10 TC-01 → TC-05: ghép thông tin chuyến và chọn câu hỏi. */
class TripDraftTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 31);
    static final LocalDate JAN_8 = LocalDate.of(2027, 1, 8);
    static final Stop VUNG_TAU = new Stop(UUID.randomUUID(), "Vũng Tàu");
    static final Stop HUE = new Stop(UUID.randomUUID(), "Huế");
    static final List<String> SUPPORTED = List.of("Vũng Tàu", "Huế");

    static Said said(List<Stop> stops, LocalDate start, LocalDate end, Integer days, Long budget) {
        return new Said(stops, false, start, end, days, budget, null, null, null, List.of(), null, null);
    }

    static TripDraft draft(Said... said) {
        TripDraft d = TripDraft.EMPTY;
        for (Said s : said) {
            d = d.merge(s, TODAY).draft();
        }
        return d;
    }

    @Test
    void tc01_collectsOverSeveralTurns_askingOneThingInOrder() {
        TripDraft d = draft(said(List.of(), null, null, null, null));
        assertThat(d.missing()).containsExactly(Missing.DESTINATIONS, Missing.START_DATE, Missing.END_DATE,
                Missing.BUDGET);
        assertThat(d.nextLine(Optional.empty(), SUPPORTED)).isEqualTo("Bạn muốn đi đâu?");

        d = d.merge(said(List.of(VUNG_TAU), null, null, 3, null), TODAY).draft();
        assertThat(d.dayCount()).isEqualTo(3);
        assertThat(d.nextLine(Optional.empty(), SUPPORTED)).isEqualTo("Bạn định đi 3 ngày từ ngày nào?");

        d = d.merge(said(List.of(), JAN_8, null, null, null), TODAY).draft();
        assertThat(d.endDate()).isEqualTo(JAN_8.plusDays(2));
        assertThat(d.missing()).containsExactly(Missing.BUDGET);
        assertThat(d.nextLine(Optional.empty(), SUPPORTED)).isEqualTo("Ngân sách cả chuyến khoảng bao nhiêu?");

        d = d.merge(said(List.of(), null, null, null, 5_000_000L), TODAY).draft();
        assertThat(d.isReady()).isTrue();
        assertThat(d.nextLine(Optional.empty(), SUPPORTED)).isEqualTo("Mình gom đủ rồi: Vũng Tàu, 08/01 đến "
                + "10/01/2027, ngân sách 5.000.000đ. Bạn xem lại ở màn \"Lên lịch với AI\" rồi bấm tạo nhé.");
    }

    @Test
    void tc02_changingDatesLater() {
        TripDraft full = draft(said(List.of(VUNG_TAU), JAN_8, JAN_8.plusDays(2), null, 5_000_000L));

        TripDraft moved = full.merge(said(List.of(), JAN_8.plusDays(7), null, null, null), TODAY).draft();
        assertThat(moved.endDate()).isEqualTo(JAN_8.plusDays(9));

        TripDraft longer = full.merge(said(List.of(), null, null, 5, null), TODAY).draft();
        assertThat(longer.startDate()).isEqualTo(JAN_8);
        assertThat(longer.endDate()).isEqualTo(JAN_8.plusDays(4));

        TripDraft laterEnd = full.merge(said(List.of(), null, JAN_8.plusDays(3), null, null), TODAY).draft();
        assertThat(laterEnd.startDate()).isEqualTo(JAN_8);
        assertThat(laterEnd.dayCount()).isEqualTo(4);

        TripDraft fromEnd = draft(said(List.of(VUNG_TAU), null, JAN_8, 3, null));
        assertThat(fromEnd.startDate()).isEqualTo(JAN_8.minusDays(2));
    }

    @Test
    void tc03_unusableValues_saidPlainly_andAskedAgain() {
        check(said(List.of(VUNG_TAU), TODAY.minusDays(1), null, 3, null), Problem.PAST_DATE);
        check(said(List.of(VUNG_TAU), JAN_8, JAN_8.minusDays(1), null, null), Problem.END_BEFORE_START);
        check(said(List.of(VUNG_TAU), JAN_8, null, 15, null), Problem.TOO_MANY_DAYS);
        check(said(List.of(VUNG_TAU), null, null, 15, null), Problem.TOO_MANY_DAYS);
        check(said(List.of(VUNG_TAU, HUE), JAN_8, JAN_8, null, null), Problem.TOO_FEW_DAYS);
        check(said(IntStream.range(0, 6).mapToObj(i -> new Stop(UUID.randomUUID(), "Nơi " + i)).toList(), JAN_8, null,
                7, null), Problem.TOO_MANY_DESTINATIONS);

        assertThat(draft(said(List.of(VUNG_TAU), JAN_8, null, 14, null)).endDate()).isEqualTo(JAN_8.plusDays(13));
        assertThat(draft(said(List.of(VUNG_TAU), TODAY, null, 1, null)).endDate()).isEqualTo(TODAY);
    }

    static void check(Said said, Problem expected) {
        TripDraft.Merged m = TripDraft.EMPTY.merge(said, TODAY);
        assertThat(m.problem()).contains(expected);
        assertThat(m.draft().isReady()).isFalse();
        assertThat(m.draft().nextLine(m.problem(), SUPPORTED)).endsWith("?");
    }

    @Test
    void tc03_unknownDestination_keepsOldOnes_namesSupported() {
        TripDraft.Merged m = draft(said(List.of(HUE), null, null, null, null)).merge(new Said(List.of(), true, null,
                null, null, null, null, null, null, List.of(), null, null), TODAY);
        assertThat(m.draft().destinations()).containsExactly(HUE);
        assertThat(m.draft().nextLine(m.problem(), SUPPORTED)).contains("Vũng Tàu, Huế");
    }

    @Test
    void tc04_optionalFields_keptWhenValid_neverAsked() {
        TripDraft d = draft(new Said(List.of(VUNG_TAU), false, JAN_8, null, 2, 1L, LocalTime.of(7, 0), null, 4,
                List.of(Interest.BEACH), TransportMode.MOTORBIKE, TransportMode.COACH), new Said(List.of(), false,
                null, null, null, 0L, null, null, 21, List.of(Interest.FOOD, Interest.BEACH), null,
                TransportMode.WALKING));
        assertThat(d.isReady()).isTrue();
        assertThat(d.budgetVnd()).isEqualTo(1L);
        assertThat(d.travelerCount()).isEqualTo(4);
        assertThat(d.interests()).containsExactly(Interest.BEACH, Interest.FOOD);
        assertThat(d.intercityTransport()).isEqualTo(TransportMode.COACH);
        assertThat(d.departureTime()).isEqualTo(LocalTime.of(7, 0));
    }

    @Test
    void tc05_storedAndReadBack_same() throws Exception {
        ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        TripDraft d = draft(new Said(List.of(VUNG_TAU), false, JAN_8, null, 2, 5_000_000L, LocalTime.of(7, 0), null, 4,
                List.of(Interest.BEACH), TransportMode.MOTORBIKE, TransportMode.COACH));
        String stored = json.writeValueAsString(d);
        assertThat(stored).contains("\"departureTime\":\"07:00\"", "\"isActive\":true").doesNotContain("\"active\"",
                "\"ready\"");
        assertThat(json.readValue(stored, TripDraft.class)).isEqualTo(d);
    }
}
