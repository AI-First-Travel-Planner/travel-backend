package com.aitravelplanner.integrations.ai;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.ai.PlannerModel.Candidate;
import com.aitravelplanner.integrations.ai.PlannerModel.Day;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerModelException;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.ai.PlannerModel.Retained;
import com.aitravelplanner.place.domain.Place.PlaceType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-011 · FR-T011-2 · AC-AI-01.2 · kịch bản mock theo {@code budgetVnd} (§6) · TASK-024 FR-T024-4. */
class MockPlannerModelTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final LocalDate START = LocalDate.of(2026, 12, 8);

    final MockPlannerModel model = new MockPlannerModel();

    static UUID place(int n) {
        return UUID.fromString(String.format("01900000-0000-7000-8000-0000000e02%02d", n));
    }

    static PlannerRequest request(long budget, int days) {
        List<Candidate> candidates = new ArrayList<>();
        // Thứ tự đảo để chắc mock tự sắp theo id.
        for (int n = 10; n >= 1; n--) {
            PlaceType type = n <= 6 ? PlaceType.ATTRACTION : n <= 8 ? PlaceType.LODGING : PlaceType.DINING;
            candidates.add(new Candidate(place(n), DA_NANG, "Mẫu " + n, type, List.of(), null, 60, 10_000L));
        }
        List<Day> ds = new ArrayList<>();
        for (int i = 1; i <= days; i++) {
            ds.add(new Day(i, START.plusDays(i - 1L), DA_NANG, LocalTime.of(8, 0), LocalTime.of(21, 0),
                    new PlannerModel.TargetPlaces(4, 3, 2)));
        }
        return new PlannerRequest(List.of(new PlannerModel.Destination(DA_NANG, "Đà Nẵng", 1)), START,
                START.plusDays(days - 1L), days, ds, budget, 2, List.of(), true, TransportMode.TAXI_RIDE_HAILING,
                candidates);
    }

    static List<UUID> flatten(DayChoice d) {
        List<UUID> out = new ArrayList<>(d.morning());
        out.addAll(d.afternoon());
        out.addAll(d.evening());
        return out;
    }

    @Test
    void sameRequest_sameResponse() {
        assertThat(model.plan(request(9_000_000L, 2))).isEqualTo(model.plan(request(9_000_000L, 2)));
    }

    @Test
    void default_threeOptions_rotatedFromPositionKMinus1_twoMorningOneAfternoon() {
        PlannerResponse r = model.plan(request(9_000_000L, 2));

        assertThat(r.options()).hasSize(3);
        DayChoice o1d1 = r.options().get(0).days().get(0);
        assertThat(o1d1.dayIndex()).isEqualTo(1);
        assertThat(o1d1.morning()).containsExactly(place(1), place(2));
        assertThat(o1d1.afternoon()).containsExactly(place(3));
        assertThat(o1d1.evening()).isEmpty();
        assertThat(flatten(r.options().get(0).days().get(1))).containsExactly(place(4), place(5), place(6));
        assertThat(flatten(r.options().get(1).days().get(0))).containsExactly(place(2), place(3), place(4));
        assertThat(flatten(r.options().get(2).days().get(1))).containsExactly(place(5), place(6));
    }

    @Test
    void onlyAttractionIdsFromCandidates() {
        PlannerResponse r = model.plan(request(9_000_000L, 3));
        Set<UUID> attractions = Set.of(place(1), place(2), place(3), place(4), place(5), place(6));

        assertThat(r.options()).allSatisfy(o -> assertThat(o.days()).allSatisfy(
                d -> assertThat(attractions).containsAll(flatten(d))));
    }

    @Test
    void budget1000001_throws() {
        assertThatThrownBy(() -> model.plan(request(1_000_001L, 2))).isInstanceOf(PlannerModelException.class);
    }

    @Test
    void budget1000002_oneOptionAllDaysEmpty() {
        PlannerResponse r = model.plan(request(1_000_002L, 2));

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(o.days()).hasSize(2);
            assertThat(o.days()).allSatisfy(d -> assertThat(flatten(d)).isEmpty());
        });
    }

    @Test
    void budget1000005_twoOptions() {
        assertThat(model.plan(request(1_000_005L, 2)).options()).hasSize(2);
    }

    static PlannerRequest withRetained(PlannerRequest r, List<Retained> retained) {
        return new PlannerRequest(r.destinations(), r.startDate(), r.endDate(), r.calendarDays(), r.days(),
                r.budgetVnd(), r.travelerCount(), r.interests(), r.usePopularPlaces(), r.transportMode(),
                r.candidates(), retained);
    }

    static Retained retained(int dayIndex, int n, int startHour) {
        return new Retained(dayIndex, START.plusDays(dayIndex - 1L), place(n), LocalTime.of(startHour, 0),
                LocalTime.of(startHour + 1, 0));
    }

    // TC-7
    @Test
    void retained_placeNeverPicked_dayWithOneRetainedTakesOneLess() {
        PlannerResponse r = model.plan(withRetained(request(9_000_000L, 2), List.of(retained(1, 1, 9))));

        assertThat(r.options()).hasSize(3).allSatisfy(o -> assertThat(o.days()).allSatisfy(
                d -> assertThat(flatten(d)).doesNotContain(place(1))));
        assertThat(r.options()).extracting(o -> flatten(o.days().get(0)).size()).containsExactly(3, 2, 1);
        // Còn 5 địa điểm: phương án đầu đã dùng 3 ở ngày 1.
        assertThat(r.options()).extracting(o -> flatten(o.days().get(1)).size()).containsExactly(2, 3, 2);
    }

    // TC-8
    @Test
    void dayWithThreeRetained_onlyDensestOptionTakesOne() {
        PlannerResponse r = model.plan(withRetained(request(9_000_000L, 2),
                List.of(retained(2, 1, 9), retained(2, 2, 11), retained(2, 3, 14))));

        assertThat(r.options()).extracting(o -> flatten(o.days().get(1)).size()).containsExactly(1, 0, 0);
        // Còn 3 địa điểm chia cho 2 ngày.
        assertThat(r.options()).extracting(o -> flatten(o.days().get(0)).size()).containsExactly(2, 2, 2);
        assertThat(r.options()).allSatisfy(o -> assertThat(o.days()).allSatisfy(
                d -> assertThat(flatten(d)).doesNotContain(place(1), place(2), place(3))));
    }

    // TC-9
    @Test
    void emptyRetained_sameAsBefore() {
        PlannerRequest before = request(9_000_000L, 3);

        assertThat(before.retained()).isEmpty();
        assertThat(model.plan(withRetained(before, List.of()))).isEqualTo(model.plan(before));
    }

    /** TASK-138 §12: mock trả 4, 3, 2 nơi mỗi ngày khi đủ địa điểm. */
    @Test
    void task138_enoughPlaces_4_3_2PerDay() {
        assertThat(model.plan(request(9_000_000L, 1)).options())
                .extracting(o -> flatten(o.days().get(0)).size()).containsExactly(4, 3, 2);
    }

    /** TASK-138: không đủ địa điểm thì chia cho các ngày, không lặp nơi trong một phương án. */
    @Test
    void task138_fewPlaces_noPlaceRepeatedInAnOption_noDayLeftEmpty() {
        assertThat(model.plan(request(9_000_000L, 3)).options()).hasSize(3).allSatisfy(o -> {
            assertThat(o.days().stream().flatMap(d -> flatten(d).stream()).toList()).doesNotHaveDuplicates();
            assertThat(o.days()).allSatisfy(d -> assertThat(flatten(d)).isNotEmpty());
        });
    }

    /** TASK-138: địa điểm chưa biết thời lượng không xếp được giờ nên đứng sau địa điểm đã biết. */
    @Test
    void task138_unknownDurationPickedLast() {
        PlannerRequest r = request(9_000_000L, 1);
        List<Candidate> candidates = r.candidates().stream().map(c -> c.id().equals(place(3))
                ? new Candidate(c.id(), c.destinationId(), c.name(), c.type(), c.interestTags(), null, null, null)
                : c).toList();
        PlannerRequest unknown = new PlannerRequest(r.destinations(), r.startDate(), r.endDate(), r.calendarDays(),
                r.days(), r.budgetVnd(), r.travelerCount(), r.interests(), r.usePopularPlaces(), r.transportMode(),
                candidates);

        assertThat(model.plan(unknown).options()).allSatisfy(o -> assertThat(flatten(o.days().get(0)))
                .doesNotContain(place(3)));
    }
}
