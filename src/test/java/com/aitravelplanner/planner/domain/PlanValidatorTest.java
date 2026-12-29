package com.aitravelplanner.planner.domain;

import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.domain.DaySelection.IntercityLeg;
import com.aitravelplanner.planner.domain.PlanValidator.ValidationResult;
import com.aitravelplanner.planner.domain.PlanValidator.Violation;
import com.aitravelplanner.planner.domain.PlanValidator.ViolationType;
import com.aitravelplanner.planner.domain.PlanValidator.WarningType;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import com.aitravelplanner.planner.domain.SchedulablePlace.OpeningPeriod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-009 · FR-T009-4, FR-T009-5 · AC-BE-24.1 → 24.7. */
class PlanValidatorTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HOI_AN = UUID.fromString("01900000-0000-7000-8000-000000000003");
    /** Thứ Hai. */
    static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);
    static final LocalDateTime CREATED_EARLIER = LocalDateTime.of(2026, 12, 1, 9, 0);
    static final List<OpeningPeriod> OPEN_0800_1700 = Arrays.stream(DayOfWeek.values())
            .map(d -> new OpeningPeriod(d, LocalTime.of(8, 0), LocalTime.of(17, 0))).toList();

    final PlanValidator validator = new PlanValidator();

    static UUID id(int n) {
        return new UUID(0x0190_0000_0000_7000L, 0x8000_0000_0000_0000L + n);
    }

    static SchedulablePlace place(int n, Integer minutes, List<OpeningPeriod> periods, LocalDate... closed) {
        return new SchedulablePlace(id(1000 + n), PlaceType.ATTRACTION, minutes, periods, Set.of(closed));
    }

    static Activity act(int n, LocalDate date, String start, String end) {
        LocalTime s = LocalTime.parse(start);
        LocalTime e = LocalTime.parse(end);
        int minutes = (int) java.time.Duration.between(s, e).toMinutes();
        return new Activity(id(n), date, s, e, place(n, minutes, OPEN_0800_1700));
    }

    static Activity act(int n, LocalDate date, String start, String end, SchedulablePlace place) {
        return new Activity(id(n), date, LocalTime.parse(start), LocalTime.parse(end), place);
    }

    static Day day(int index, UUID destination, Activity... activities) {
        return new Day(MONDAY.plusDays(index - 1L), index, destination, List.of(activities), null);
    }

    static Day travelDay(int index, UUID destination, IntercityLeg leg, Activity... activities) {
        return new Day(MONDAY.plusDays(index - 1L), index, destination, List.of(activities), leg);
    }

    static ScheduledPlan plan(Day... days) {
        return new ScheduledPlan(List.of(days), List.of(), List.of());
    }

    static TripFrame frame(int days) {
        return new TripFrame(MONDAY, days, List.of(DA_NANG), null, null, CREATED_EARLIER);
    }

    static ScheduledPlan validTwoDays() {
        return plan(day(1, DA_NANG, act(1, MONDAY, "08:00", "10:00"), act(2, MONDAY, "10:15", "11:00")),
                day(2, DA_NANG, act(3, MONDAY.plusDays(1), "09:00", "12:00")));
    }

    static List<ViolationType> types(ValidationResult r) {
        return r.violations().stream().map(Violation::type).toList();
    }

    @Test
    void validPlan_isValid_noViolations() {
        ValidationResult r = validator.validate(frame(2), validTwoDays());

        assertThat(r.isValid()).isTrue();
        assertThat(r.violations()).isEmpty();
        assertThat(r.warnings()).isEmpty();
    }

    @Test
    void dayCountDifferentFromCalendarDays_invalid() {
        ValidationResult r = validator.validate(frame(3), validTwoDays());

        assertThat(r.isValid()).isFalse();
        assertThat(types(r)).contains(ViolationType.DAY_COUNT_MISMATCH);
    }

    @Test
    void overlappingActivities_timeOverlapWithActivityId() {
        ScheduledPlan p = plan(day(1, DA_NANG, act(1, MONDAY, "08:00", "10:00"), act(2, MONDAY, "09:30", "11:00")));

        ValidationResult r = validator.validate(frame(1), p);

        assertThat(r.isValid()).isFalse();
        assertThat(r.violations()).singleElement().satisfies(v -> {
            assertThat(v.type()).isEqualTo(ViolationType.TIME_OVERLAP);
            assertThat(v.type().value()).isEqualTo("time_overlap");
            assertThat(v.activityId()).isEqualTo(id(2));
            assertThat(v.relatedActivityId()).isEqualTo(id(1));
        });
    }

    @Test
    void activityTouchingPreviousEnd_isNotOverlap() {
        ScheduledPlan p = plan(day(1, DA_NANG, act(1, MONDAY, "08:00", "10:00"), act(2, MONDAY, "10:00", "11:00")));

        assertThat(validator.validate(frame(1), p).isValid()).isTrue();
    }

    @Test
    void outsideKnownOpeningHours_outsideOpeningHours() {
        Activity late = act(1, MONDAY, "16:00", "18:00", place(1, 120, OPEN_0800_1700));

        ValidationResult r = validator.validate(frame(1), plan(day(1, DA_NANG, late)));

        assertThat(r.isValid()).isFalse();
        assertThat(r.violations()).singleElement().satisfies(v -> {
            assertThat(v.type()).isEqualTo(ViolationType.OUTSIDE_OPENING_HOURS);
            assertThat(v.type().value()).isEqualTo("outside_opening_hours");
            assertThat(v.activityId()).isEqualTo(id(1));
        });
    }

    @Test
    void onClosedDateOrClosedWeekday_outsideOpeningHours() {
        Activity closedDate = act(1, MONDAY, "08:00", "09:00", place(1, 60, OPEN_0800_1700, MONDAY));
        List<OpeningPeriod> noMonday = OPEN_0800_1700.stream().filter(p -> p.day() != DayOfWeek.MONDAY).toList();
        Activity closedWeekday = act(2, MONDAY, "10:00", "11:00", place(2, 60, noMonday));
        // Không biết giờ mở cửa nhưng biết ngày đóng cửa vẫn là vi phạm.
        Activity closedUnknownHours = act(3, MONDAY, "12:00", "13:00", place(3, 60, null, MONDAY));

        ValidationResult r = validator.validate(frame(1),
                plan(day(1, DA_NANG, closedDate, closedWeekday, closedUnknownHours)));

        assertThat(r.violations()).extracting(Violation::type).containsOnly(ViolationType.OUTSIDE_OPENING_HOURS);
        assertThat(r.violations()).extracting(Violation::activityId).containsExactly(id(1), id(2), id(3));
    }

    @Test
    void activityOutsideDayWindow_invalid() {
        Activity early = act(1, MONDAY, "07:00", "08:30", place(1, 90, null));

        ValidationResult r = validator.validate(frame(1), plan(day(1, DA_NANG, early)));

        assertThat(types(r)).containsExactly(ViolationType.OUTSIDE_DAY_WINDOW);
    }

    @Test
    void openingHoursUnknown_stillValid_withWarning() {
        Activity unknownHours = act(1, MONDAY, "08:00", "09:00", place(1, 60, null));

        ValidationResult r = validator.validate(frame(1), plan(day(1, DA_NANG, unknownHours)));

        assertThat(r.isValid()).isTrue();
        assertThat(r.warnings()).singleElement().satisfies(w -> {
            assertThat(w.type()).isEqualTo(WarningType.OPENING_HOURS_UNKNOWN);
            assertThat(w.type().value()).isEqualTo("opening_hours_unknown");
            assertThat(w.activityId()).isEqualTo(id(1));
        });
    }

    @Test
    void timedActivityWithoutKnownDuration_invalid() {
        Activity noDuration = act(1, MONDAY, "08:00", "09:00", place(1, null, OPEN_0800_1700));

        ValidationResult r = validator.validate(frame(1), plan(day(1, DA_NANG, noDuration)));

        assertThat(types(r)).containsExactly(ViolationType.VISIT_DURATION_UNKNOWN);
    }

    @Test
    void dayWithoutTimedActivity_invalid() {
        ScheduledPlan p = plan(day(1, DA_NANG, act(1, MONDAY, "08:00", "09:00")), day(2, DA_NANG));

        ValidationResult r = validator.validate(frame(2), p);

        assertThat(r.isValid()).isFalse();
        assertThat(r.violations()).singleElement().satisfies(v -> {
            assertThat(v.type()).isEqualTo(ViolationType.EMPTY_DAY);
            assertThat(v.date()).isEqualTo(MONDAY.plusDays(1));
        });
    }

    @Test
    void emptyFirstDay_createdTodayAfter2000_isExempt() {
        TripFrame f = new TripFrame(MONDAY, 2, List.of(DA_NANG), null, null,
                LocalDateTime.of(MONDAY, LocalTime.of(20, 15)));
        ScheduledPlan p = plan(day(1, DA_NANG), day(2, DA_NANG, act(1, MONDAY.plusDays(1), "08:00", "09:00")));

        assertThat(validator.validate(f, p).isValid()).isTrue();
    }

    @Test
    void emptyDay_windowUnderTwoHoursBecauseOfReturnTime_isExempt() {
        TripFrame f = new TripFrame(MONDAY, 2, List.of(DA_NANG), null, LocalTime.of(9, 30), CREATED_EARLIER);
        ScheduledPlan p = plan(day(1, DA_NANG, act(1, MONDAY, "08:00", "09:00")), day(2, DA_NANG));

        assertThat(validator.validate(f, p).isValid()).isTrue();
    }

    @Test
    void emptyDay_windowExactlyTwoHours_isNotExempt() {
        TripFrame f = new TripFrame(MONDAY, 2, List.of(DA_NANG), LocalTime.of(19, 0), null, CREATED_EARLIER);
        ScheduledPlan p = plan(day(1, DA_NANG), day(2, DA_NANG, act(1, MONDAY.plusDays(1), "08:00", "09:00")));

        assertThat(types(validator.validate(f, p))).containsExactly(ViolationType.EMPTY_DAY);
    }

    @Test
    void emptyIntercityTravelDay_derivedFromIntercityLeg_isExempt() {
        TripFrame f = new TripFrame(MONDAY, 2, List.of(DA_NANG, HOI_AN), null, null, CREATED_EARLIER);
        ScheduledPlan p = plan(day(1, DA_NANG, act(1, MONDAY, "08:00", "09:00")),
                travelDay(2, HOI_AN, new IntercityLeg(DA_NANG, HOI_AN, null)));

        assertThat(validator.validate(f, p).isValid()).isTrue();
    }

    @Test
    void legThatDoesNotReachTheDayDestination_isNotIntercityTravelDay() {
        TripFrame f = new TripFrame(MONDAY, 2, List.of(DA_NANG, HOI_AN), null, null, CREATED_EARLIER);
        // Chặng "liên tỉnh" giả: đi rồi về cùng một điểm đến ⇒ không được miễn.
        ScheduledPlan fake = plan(day(1, DA_NANG, act(1, MONDAY, "08:00", "09:00")),
                travelDay(2, HOI_AN, new IntercityLeg(HOI_AN, HOI_AN, 60)));

        assertThat(types(validator.validate(f, fake))).containsExactly(ViolationType.EMPTY_DAY);
    }

    @Test
    void destinationWithoutAnyDay_invalid() {
        TripFrame f = new TripFrame(MONDAY, 2, List.of(DA_NANG, HOI_AN), null, null, CREATED_EARLIER);

        ValidationResult r = validator.validate(f, validTwoDays());

        assertThat(types(r)).containsExactly(ViolationType.DESTINATION_SPLIT_INVALID);
    }

    @Test
    void destinationsOutOfTripOrder_invalid() {
        TripFrame f = new TripFrame(MONDAY, 2, List.of(DA_NANG, HOI_AN), null, null, CREATED_EARLIER);
        ScheduledPlan p = plan(day(1, HOI_AN, act(1, MONDAY, "08:00", "09:00")),
                travelDay(2, DA_NANG, new IntercityLeg(HOI_AN, DA_NANG, 60)));

        assertThat(types(validator.validate(f, p))).contains(ViolationType.DESTINATION_SPLIT_INVALID);
    }

    @Test
    void dayDateNotMatchingCalendar_invalid() {
        ScheduledPlan p = plan(new Day(MONDAY.plusDays(5), 1, DA_NANG,
                List.of(act(1, MONDAY.plusDays(5), "08:00", "09:00")), null));

        assertThat(types(validator.validate(frame(1), p))).containsExactly(ViolationType.DAY_DATE_MISMATCH);
    }

    // ---- AC-BE-24.7 · tính chất: có ≥1 vi phạm ⇒ không bao giờ hợp lệ (nền cho EVAL-02)

    static Stream<Arguments> invalidPlans() {
        TripFrame two = new TripFrame(MONDAY, 2, List.of(DA_NANG, HOI_AN), null, null, CREATED_EARLIER);
        List<Arguments> cases = new ArrayList<>();
        cases.add(Arguments.of("thiếu ngày", frame(3), validTwoDays()));
        cases.add(Arguments.of("thừa ngày", frame(1), validTwoDays()));
        cases.add(Arguments.of("chồng giờ", frame(1),
                plan(day(1, DA_NANG, act(1, MONDAY, "08:00", "10:00"), act(2, MONDAY, "08:30", "09:00")))));
        cases.add(Arguments.of("chồng giờ trùng hệt", frame(1),
                plan(day(1, DA_NANG, act(1, MONDAY, "08:00", "10:00"), act(2, MONDAY, "08:00", "10:00")))));
        cases.add(Arguments.of("ngoài giờ mở cửa", frame(1),
                plan(day(1, DA_NANG, act(1, MONDAY, "16:30", "17:30", place(1, 60, OPEN_0800_1700))))));
        cases.add(Arguments.of("ngày đóng cửa", frame(1),
                plan(day(1, DA_NANG, act(1, MONDAY, "09:00", "10:00", place(1, 60, OPEN_0800_1700, MONDAY))))));
        cases.add(Arguments.of("ngoài khung 08–21", frame(1),
                plan(day(1, DA_NANG, act(1, MONDAY, "20:30", "21:30", place(1, 60, null))))));
        cases.add(Arguments.of("thiếu thời lượng", frame(1),
                plan(day(1, DA_NANG, act(1, MONDAY, "09:00", "10:00", place(1, null, null))))));
        cases.add(Arguments.of("giờ kết thúc trước giờ bắt đầu", frame(1),
                plan(day(1, DA_NANG, act(1, MONDAY, "10:00", "09:00", place(1, 60, null))))));
        cases.add(Arguments.of("ngày rỗng", frame(2), plan(day(1, DA_NANG, act(1, MONDAY, "08:00", "09:00")),
                day(2, DA_NANG))));
        cases.add(Arguments.of("điểm đến không có ngày", two, validTwoDays()));
        cases.add(Arguments.of("sai ngày lịch", frame(1), plan(new Day(MONDAY.plusDays(1), 1, DA_NANG,
                List.of(act(1, MONDAY.plusDays(1), "08:00", "09:00")), null))));
        return cases.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidPlans")
    void planWithAnyViolation_isNeverValid(String name, TripFrame f, ScheduledPlan p) {
        ValidationResult r = validator.validate(f, p);

        assertThat(r.violations()).isNotEmpty();
        assertThat(r.isValid()).isFalse();
    }

    @Test
    void scheduledOutputOfScheduler_passesValidator() {
        TripFrame f = new TripFrame(MONDAY, 3, List.of(DA_NANG, HOI_AN), null, LocalTime.of(12, 0), CREATED_EARLIER);
        List<DaySelection> selections = List.of(
                new DaySelection(DA_NANG, List.of(place(1, 120, OPEN_0800_1700), place(2, 60, null)),
                        java.util.Map.of(), null),
                new DaySelection(DA_NANG, List.of(place(3, 180, OPEN_0800_1700)), java.util.Map.of(), null),
                new DaySelection(HOI_AN, List.of(place(4, 60, OPEN_0800_1700)), java.util.Map.of(),
                        new IntercityLeg(DA_NANG, HOI_AN, 120)));
        int[] n = {0};

        ScheduledPlan p = new PlanScheduler().schedule(f, selections, 15, () -> id(++n[0]));
        ValidationResult r = validator.validate(f, p);

        assertThat(r.violations()).isEmpty();
        assertThat(r.isValid()).isTrue();
        assertThat(r.warnings()).extracting(w -> w.activityId()).containsExactly(id(2));
    }

    // --- TASK-023 · FR-T023-4 · AC-T023-2, AC-T023-8 ---

    static Activity kept(int n, LocalDate date, String start, String end, SchedulablePlace place, boolean pinned,
                         boolean edited) {
        return new Activity(id(n), date, LocalTime.parse(start), LocalTime.parse(end), place, pinned, edited);
    }

    static RetainedActivity retainedOf(Activity a) {
        return new RetainedActivity(a.date(), a.place().id(), a.startTime(), a.endTime(), a.pinned(),
                a.manuallyEdited());
    }

    @Test
    void retainedActivityPresentUnchanged_valid() {
        Activity k = kept(1, MONDAY, "10:00", "11:00", place(1, 60, OPEN_0800_1700), true, false);
        ScheduledPlan p = plan(day(1, DA_NANG, act(2, MONDAY, "08:00", "09:00"), k));

        ValidationResult r = validator.validate(frame(1), p, List.of(retainedOf(k)));

        assertThat(r.isValid()).isTrue();
    }

    @Test
    void retainedActivityMissing_invalid() {
        Activity k = kept(1, MONDAY, "10:00", "11:00", place(1, 60, OPEN_0800_1700), true, false);
        ScheduledPlan p = plan(day(1, DA_NANG, act(2, MONDAY, "08:00", "09:00")));

        ValidationResult r = validator.validate(frame(1), p, List.of(retainedOf(k)));

        assertThat(r.isValid()).isFalse();
        assertThat(r.violations()).extracting(Violation::type).contains(ViolationType.RETAINED_ACTIVITY_MISMATCH);
    }

    @Test
    void retainedActivityTimeChanged_invalid() {
        Activity k = kept(1, MONDAY, "10:00", "11:00", place(1, 60, OPEN_0800_1700), true, false);
        Activity moved = kept(1, MONDAY, "10:30", "11:30", k.place(), true, false);

        ValidationResult r = validator.validate(frame(1), plan(day(1, DA_NANG, moved)), List.of(retainedOf(k)));

        assertThat(r.violations()).extracting(Violation::type).contains(ViolationType.RETAINED_ACTIVITY_MISMATCH);
    }

    @Test
    void retainedActivityDuplicated_invalid() {
        Activity k = kept(1, MONDAY, "10:00", "11:00", place(1, 60, OPEN_0800_1700), false, true);
        Activity copy = kept(2, MONDAY, "10:00", "11:00", k.place(), false, true);

        ValidationResult r = validator.validate(frame(1), plan(day(1, DA_NANG, k, copy)), List.of(retainedOf(k)));

        assertThat(r.violations()).extracting(Violation::type).contains(ViolationType.RETAINED_ACTIVITY_MISMATCH);
    }

    @Test
    void retainedFlagsChanged_invalid() {
        Activity k = kept(1, MONDAY, "10:00", "11:00", place(1, 60, OPEN_0800_1700), true, false);
        Activity unflagged = kept(1, MONDAY, "10:00", "11:00", k.place(), false, false);

        ValidationResult r = validator.validate(frame(1), plan(day(1, DA_NANG, unflagged)), List.of(retainedOf(k)));

        assertThat(r.violations()).extracting(Violation::type).contains(ViolationType.RETAINED_ACTIVITY_MISMATCH);
    }

    @Test
    void aiActivityOverlapsRetained_invalidTimeOverlap() {
        Activity k = kept(1, MONDAY, "10:00", "12:00", place(1, 120, OPEN_0800_1700), true, false);
        Activity ai = act(2, MONDAY, "11:00", "12:30");

        ValidationResult r = validator.validate(frame(1), plan(day(1, DA_NANG, k, ai)), List.of(retainedOf(k)));

        assertThat(r.isValid()).isFalse();
        assertThat(r.violations()).extracting(Violation::type).containsExactly(ViolationType.TIME_OVERLAP);
    }

    @Test
    void violationsOnlyAmongRetained_stillValid() {
        // Hai hoạt động giữ lại chồng giờ nhau; một cái ngoài giờ mở cửa; một cái thời lượng chưa biết; một cái ngoài
        // khung giờ ngày — người dùng đã chọn giữ (A-T023-1).
        Activity a = kept(1, MONDAY, "10:00", "12:00", place(1, 120, OPEN_0800_1700), true, false);
        Activity b = kept(2, MONDAY, "11:00", "18:00", place(2, 420, OPEN_0800_1700), false, true);
        Activity c = kept(3, MONDAY, "06:00", "07:00", place(3, null, null), true, true);

        ValidationResult r = validator.validate(frame(1), plan(day(1, DA_NANG, c, a, b)),
                List.of(retainedOf(a), retainedOf(b), retainedOf(c)));

        assertThat(r.violations()).isEmpty();
        assertThat(r.isValid()).isTrue();
    }

    @Test
    void flaggedActivityNotInRetainedList_invalid() {
        // Cờ chỉ đến từ lịch trình đã lưu; phương án có hoạt động mang cờ mà không có trong danh sách ⇒ không hợp lệ.
        Activity k = kept(1, MONDAY, "10:00", "11:00", place(1, 60, OPEN_0800_1700), true, false);

        ValidationResult r = validator.validate(frame(1), plan(day(1, DA_NANG, k)), List.of());

        assertThat(r.violations()).extracting(Violation::type).contains(ViolationType.RETAINED_ACTIVITY_MISMATCH);
    }

    @Test
    void twoIdenticalRetainedActivities_bothPresent_valid() {
        // Review: lịch trình đã lưu có hai hoạt động giữ lại giống hệt (cùng ngày, giờ, địa điểm, cờ) ⇒ phương án chép
        // cả hai vẫn hợp lệ; thiếu một bản ⇒ không hợp lệ.
        Activity a = kept(1, MONDAY, "10:00", "11:00", place(1, 60, OPEN_0800_1700), true, false);
        Activity b = kept(2, MONDAY, "10:00", "11:00", a.place(), true, false);
        List<RetainedActivity> retained = List.of(retainedOf(a), retainedOf(b));

        assertThat(validator.validate(frame(1), plan(day(1, DA_NANG, a, b)), retained).isValid()).isTrue();
        assertThat(validator.validate(frame(1), plan(day(1, DA_NANG, a)), retained).violations())
                .extracting(Violation::type).contains(ViolationType.RETAINED_ACTIVITY_MISMATCH);
    }

    private static final List<OpeningPeriod> OPEN_0600_2300 = Arrays.stream(DayOfWeek.values())
            .map(d -> new OpeningPeriod(d, LocalTime.of(6, 0), LocalTime.of(23, 0))).toList();

    /** Một hoạt động trong chuyến 1 ngày, khung 07:00–22:00; {@code evening}: nơi giải trí, mua sắm, ẩm thực, biển. */
    private List<ViolationType> wideDay(String start, String end, List<OpeningPeriod> hours, OptionPace pace,
                                        boolean evening) {
        int minutes = (int) java.time.Duration.between(LocalTime.parse(start), LocalTime.parse(end)).toMinutes();
        return types(validator.validate(TripFrameTest.wide(1, null, null, CREATED_EARLIER),
                plan(day(1, DA_NANG, act(1, MONDAY, start, end, place(1, minutes, hours)))), List.of(), pace,
                p -> evening));
    }

    @Test
    void task162_tc07_after2100_onlyEveningPlaceKnownOpen() {
        assertThat(wideDay("21:00", "22:00", OPEN_0600_2300, OptionPace.PACKED, true)).isEmpty();
        assertThat(wideDay("21:00", "22:00", OPEN_0600_2300, OptionPace.BALANCED, true)).isEmpty();
        assertThat(wideDay("21:00", "22:00", null, OptionPace.PACKED, true))
                .containsExactly(ViolationType.OUTSIDE_DAY_WINDOW);
        assertThat(wideDay("21:15", "22:15", OPEN_0600_2300, OptionPace.PACKED, true))
                .containsExactly(ViolationType.OUTSIDE_DAY_WINDOW);
    }

    @Test
    void task162_tc14_after2100_relaxedOrOtherPlace_outsideDayWindow() {
        assertThat(wideDay("20:30", "21:30", OPEN_0600_2300, OptionPace.RELAXED, true))
                .containsExactly(ViolationType.OUTSIDE_DAY_WINDOW);
        assertThat(wideDay("20:30", "21:30", OPEN_0600_2300, OptionPace.PACKED, false))
                .containsExactly(ViolationType.OUTSIDE_DAY_WINDOW);
        assertThat(wideDay("20:00", "21:00", OPEN_0600_2300, OptionPace.RELAXED, false)).isEmpty();
    }

    @Test
    void task162_tc10_before0800_outsideDayWindow() {
        assertThat(wideDay("07:00", "08:30", null, OptionPace.PACKED, true))
                .containsExactly(ViolationType.OUTSIDE_DAY_WINDOW);
        assertThat(wideDay("07:45", "08:45", OPEN_0600_2300, OptionPace.PACKED, true))
                .containsExactly(ViolationType.OUTSIDE_DAY_WINDOW);
        assertThat(wideDay("08:00", "09:00", null, OptionPace.PACKED, false)).isEmpty();
    }

    /** Trước khi gắn nhịp: không nơi nào được xong sau 21:00. */
    @Test
    void task162_withoutPace_after2100_outsideDayWindow() {
        Activity late = act(1, MONDAY, "20:30", "21:30", place(1, 60, OPEN_0600_2300));

        assertThat(types(validator.validate(TripFrameTest.wide(1, null, null, CREATED_EARLIER),
                plan(day(1, DA_NANG, late))))).containsExactly(ViolationType.OUTSIDE_DAY_WINDOW);
    }

    @Test
    void task162_flagOff_paceDoesNotOpenEvening() {
        Activity late = act(1, MONDAY, "20:30", "21:30", place(1, 60, OPEN_0600_2300));

        assertThat(types(validator.validate(frame(1), plan(day(1, DA_NANG, late)), List.of(), OptionPace.PACKED,
                p -> true))).containsExactly(ViolationType.OUTSIDE_DAY_WINDOW);
    }

    @Test
    void task162_retainedOutsideVisitHours_valid() {
        RetainedActivity kept = new RetainedActivity(MONDAY, id(1001), LocalTime.of(6, 30), LocalTime.of(7, 30), true,
                false);
        Activity a = new Activity(id(1), MONDAY, LocalTime.of(6, 30), LocalTime.of(7, 30), place(1, 60, null), true,
                false);

        assertThat(types(validator.validate(TripFrameTest.wide(1, null, null, CREATED_EARLIER),
                plan(day(1, DA_NANG, a)), List.of(kept), OptionPace.RELAXED, p -> false))).isEmpty();
    }

    /** Ngày 1 trống, ngày 2 có một nơi. */
    private List<ViolationType> emptyFirstDay(String departure, LocalDateTime createdAt) {
        return types(validator.validate(TripFrameTest.wide(2, departure, null, createdAt), plan(day(1, DA_NANG),
                day(2, DA_NANG, act(1, MONDAY.plusDays(1), "08:00", "09:00")))));
    }

    @Test
    void task162_tc09_emptyFirstDay_exemptWhenUnderTwoVisitHoursLeft() {
        assertThat(emptyFirstDay(null, TripFrameTest.today("20:30"))).isEmpty();
        assertThat(emptyFirstDay(null, TripFrameTest.today("21:15"))).isEmpty();
        assertThat(emptyFirstDay(null, TripFrameTest.today("19:01"))).isEmpty();
        assertThat(emptyFirstDay(null, TripFrameTest.today("19:00"))).containsExactly(ViolationType.EMPTY_DAY);
        assertThat(emptyFirstDay(null, TripFrameTest.today("18:30"))).containsExactly(ViolationType.EMPTY_DAY);
        // Giờ đi của chuyến từ 2 ngày không cắt ngày 1 nên không miễn.
        assertThat(emptyFirstDay("20:00", CREATED_EARLIER)).containsExactly(ViolationType.EMPTY_DAY);
    }

    @Test
    void task162_emptyLastDay_returnAt0930_exempt() {
        TripFrame f = TripFrameTest.wide(2, null, "09:30", CREATED_EARLIER);

        assertThat(types(validator.validate(f, plan(day(1, DA_NANG, act(1, MONDAY, "08:00", "09:00")),
                day(2, DA_NANG))))).isEmpty();
        assertThat(types(validator.validate(TripFrameTest.wide(1, "19:30", null, CREATED_EARLIER),
                plan(day(1, DA_NANG))))).isEmpty();
    }
}
