package com.aitravelplanner.assistant.domain;

import com.aitravelplanner.assistant.domain.ChangeDraft.Activity;
import com.aitravelplanner.assistant.domain.ChangeDraft.Bounds;
import com.aitravelplanner.assistant.domain.ChangeDraft.Change;
import com.aitravelplanner.assistant.domain.ChangeDraft.ChangeKind;
import com.aitravelplanner.assistant.domain.ChangeDraft.Choice;
import com.aitravelplanner.assistant.domain.ChangeDraft.ChoiceChange;
import com.aitravelplanner.assistant.domain.ChangeDraft.Day;
import com.aitravelplanner.assistant.domain.ChangeDraft.Dining;
import com.aitravelplanner.assistant.domain.ChangeDraft.NewActivity;
import com.aitravelplanner.assistant.domain.ChangeDraft.Op;
import com.aitravelplanner.assistant.domain.ChangeDraft.Operation;
import com.aitravelplanner.assistant.domain.ChangeDraft.Ready;
import com.aitravelplanner.assistant.domain.ChangeDraft.Refused;
import com.aitravelplanner.assistant.domain.ChangeDraft.Stay;
import com.aitravelplanner.costing.domain.MealSlots;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.itinerary.domain.ChoiceLists.MealPick;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.PlaceOrigin;
import com.aitravelplanner.planner.domain.DiningChoices.Meal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-073 §10 TC-01 → TC-04. */
class ChangeDraftTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HOI_AN = UUID.fromString("01900000-0000-7000-8000-000000000003");
    static final LocalDate D1 = LocalDate.of(2026, 12, 23); // thứ Tư
    static final LocalDate D2 = D1.plusDays(1);
    static final LocalDateTime BEFORE = D1.minusDays(5).atTime(9, 0);
    static final Map<UUID, Place> PLACES = new HashMap<>();

    static {
        MockPlaceSource source = new MockPlaceSource();
        source.placesOf(DA_NANG).forEach(p -> PLACES.put(p.id(), p));
        source.placesOf(HOI_AN).forEach(p -> PLACES.put(p.id(), p));
    }

    /** Đà Nẵng: 1 mở 08–17, 45 phút; 2 chưa biết giờ, 60 phút; 3 chưa biết thời lượng; 4 mở 08–17; 7 lưu trú; 9 ăn 06–22. */
    static Place place(int n) {
        return PLACES.get(UUID.fromString("01900000-0000-7000-8000-0000000e02" + String.format("%02d", n)));
    }

    static LocalTime t(String hhmm) {
        return LocalTime.parse(hhmm);
    }

    static Activity act(int place, String start, String end) {
        return new Activity(UUID.randomUUID(), place(place), t(start), t(end), false);
    }

    final Activity a = act(1, "09:00", "10:00");
    final Activity b = act(2, "11:00", "12:00");
    final Activity c = act(4, "09:00", "10:30");

    static Choice choice(int n) {
        return new Choice(place(n).id(), place(n).name());
    }

    static Dining row(Meal meal, int n, boolean selected) {
        return new Dining(meal, place(n).id(), place(n).name(), selected);
    }

    /** Ngày 1 đang chọn quán trưa 9; Đà Nẵng đang chọn chỗ ở 8. */
    static final List<Dining> DINING = List.of(row(Meal.LUNCH, 9, true));
    static final List<Stay> STAYS = List.of(new Stay(DA_NANG, List.of(choice(8))));

    List<Day> days() {
        return List.of(new Day(1, D1, DA_NANG, List.of(a, b), DINING), new Day(2, D2, DA_NANG, List.of(c), List.of()));
    }

    static Op op(Operation o, Activity a, Integer place, Integer day, String start, String end) {
        return op(o, a, place, day, start, end, null);
    }

    static Op op(Operation o, Activity a, Integer place, Integer day, String start, String end, Meal meal) {
        return new Op(o, a == null ? null : a.id(), place == null ? null : place(place).id(), day,
                start == null ? null : t(start), end == null ? null : t(end), meal, null);
    }

    Ready ready(Op... ops) {
        return (Ready) ChangeDraft.evaluate(days(), STAYS, PLACES, Bounds.NONE, BEFORE, List.of(ops));
    }

    UnsupportedReason refused(LocalDateTime now, Op... ops) {
        return ((Refused) ChangeDraft.evaluate(days(), STAYS, PLACES, Bounds.NONE, now, List.of(ops))).reason();
    }

    @Test
    void tc01_setTime_keepsDuration_othersUntouched() {
        Ready r = ready(op(Operation.SET_TIME, a, null, null, "10:00", null));

        assertThat(r.changes()).singleElement().satisfies(x -> {
            assertThat(x.kind()).isEqualTo(ChangeKind.CHANGE_TIME);
            assertThat(x.activityId()).isEqualTo(a.id());
            assertThat(x.before().start()).isEqualTo(t("09:00"));
            assertThat(x.after().start()).isEqualTo(t("10:00"));
            assertThat(x.after().end()).isEqualTo(t("11:00"));
            assertThat(x.openingHoursUnknown()).isFalse();
        });
        assertThat(r.days().get(0).activities()).containsExactly(
                new NewActivity(a.id(), place(1).id(), t("10:00"), t("11:00")),
                new NewActivity(b.id(), place(2).id(), t("11:00"), t("12:00")));
        assertThat(r.days().get(1).activities())
                .containsExactly(new NewActivity(c.id(), place(4).id(), t("09:00"), t("10:30")));
    }

    /** Cả ngày lùi: từng thao tác chồng nhau nhất thời nhưng kết quả cuối không chồng. */
    @Test
    void tc01_shiftWholeDay_checkedOnFinalResultOnly() {
        Ready r = ready(op(Operation.SET_TIME, a, null, null, "11:00", null),
                op(Operation.SET_TIME, b, null, null, "13:00", null));

        assertThat(r.changes()).extracting(Change::kind)
                .containsExactly(ChangeKind.CHANGE_TIME, ChangeKind.CHANGE_TIME);
    }

    static final Activity PINNED = new Activity(UUID.randomUUID(), place(2), t("10:15"), t("11:00"), true);

    static ChangeDraft.Result busyDay(Activity second) {
        Activity first = act(1, "09:00", "10:00");
        return ChangeDraft.evaluate(List.of(new Day(1, D1, DA_NANG, List.of(first, second,
                act(3, "11:10", "12:00"), act(4, "15:00", "16:00")), List.of())), List.of(), PLACES, Bounds.NONE, BEFORE,
                List.of(op(Operation.SET_TIME, first, null, null, "10:00", null)));
    }

    /** Lịch dày: hoạt động sau bị chồng thì lùi theo, giữ khoảng trống; hết chồng thì dừng. */
    @Test
    void tc01_laterStart_pushesOverlappingActivities() {
        Ready r = (Ready) busyDay(act(2, "10:15", "11:00"));

        assertThat(r.days().get(0).activities()).extracting(x -> x.start() + "-" + x.end())
                .containsExactly("10:00-11:00", "11:15-12:00", "12:10-13:00", "15:00-16:00");
        assertThat(r.changes()).hasSize(3);
    }

    @Test
    void tc01_laterStart_blockedByPinned_refused() {
        assertThat(((Refused) busyDay(PINNED)).reason()).isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
    }

    @Test
    void tc01_moveDay_replace_add_remove() {
        Ready moved = ready(op(Operation.MOVE_DAY, b, null, 2, null, null));
        assertThat(moved.changes().get(0).kind()).isEqualTo(ChangeKind.MOVE_DAY);
        assertThat(moved.changes().get(0).after().date()).isEqualTo(D2);
        assertThat(moved.days().get(0).activities()).extracting(NewActivity::id).containsExactly(a.id());
        assertThat(moved.days().get(1).activities()).extracting(NewActivity::id).containsExactly(c.id(), b.id());

        Ready replaced = ready(op(Operation.REPLACE_PLACE, a, 3, null, null, null));
        assertThat(replaced.changes().get(0).kind()).isEqualTo(ChangeKind.REPLACE_PLACE);
        assertThat(replaced.days().get(0).activities().get(0))
                .isEqualTo(new NewActivity(a.id(), place(3).id(), t("09:00"), t("10:00")));

        Ready added = ready(op(Operation.ADD, null, 3, 2, "14:00", null));
        assertThat(added.changes().get(0).kind()).isEqualTo(ChangeKind.ADD);
        assertThat(added.changes().get(0).before()).isNull();
        assertThat(added.days().get(1).activities().get(1))
                .isEqualTo(new NewActivity(null, place(3).id(), t("14:00"), t("15:00")));

        Ready removed = ready(op(Operation.REMOVE, b, null, null, null, null));
        assertThat(removed.changes().get(0).kind()).isEqualTo(ChangeKind.REMOVE);
        assertThat(removed.changes().get(0).after()).isNull();
        assertThat(removed.days().get(0).activities()).extracting(NewActivity::id).containsExactly(a.id());
    }

    @Test
    void tc02_pastDay_startedActivity_newTimeAlreadyPast() {
        assertThat(refused(D2.atTime(8, 0), op(Operation.SET_TIME, a, null, null, "13:00", null)))
                .isEqualTo(UnsupportedReason.PAST_DAY);
        assertThat(refused(D1.atTime(9, 30), op(Operation.REMOVE, a, null, null, null, null)))
                .isEqualTo(UnsupportedReason.PAST_DAY);
        assertThat(refused(D1.atTime(10, 30), op(Operation.SET_TIME, b, null, null, "10:00", null)))
                .isEqualTo(UnsupportedReason.PAST_DAY);
        assertThat(refused(D2.atTime(8, 0), op(Operation.MOVE_DAY, c, null, 1, null, null)))
                .isEqualTo(UnsupportedReason.PAST_DAY);
        assertThat(refused(D2.atTime(8, 0), op(Operation.ADD, null, 3, 1, "14:00", null)))
                .isEqualTo(UnsupportedReason.PAST_DAY);
    }

    /** Hoạt động đã qua không bị chạm thì không chặn việc sửa phần còn lại của ngày. */
    @Test
    void tc02_startedActivityUntouched_restOfTodayEditable() {
        ChangeDraft.Result r = ChangeDraft.evaluate(days(), STAYS, PLACES, Bounds.NONE, D1.atTime(9, 30),
                List.of(op(Operation.SET_TIME, b, null, null, "13:00", null)));

        assertThat(r).isInstanceOf(Ready.class);
    }

    @Test
    void tc02_pinned_namesThePlace() {
        Activity pinned = new Activity(a.id(), a.place(), a.start(), a.end(), true);
        ChangeDraft.Result r = ChangeDraft.evaluate(List.of(new Day(1, D1, DA_NANG, List.of(pinned, b), List.of())), List.of(), PLACES,
                Bounds.NONE, BEFORE, List.of(op(Operation.SET_TIME, b, null, null, "13:00", null),
                        op(Operation.SET_TIME, pinned, null, null, "10:00", null)));

        assertThat(r).isEqualTo(new Refused(UnsupportedReason.PINNED, place(1).name()));
    }

    static final Place OWN = new Place(UUID.fromString("01900000-0000-7000-8000-0000000c0001"), DA_NANG, PlaceType.ATTRACTION, "Nhà cô Ba",
                    new Place.Coordinates(new BigDecimal("16.0471234"), new BigDecimal("108.2067891")), List.of(), null,
                    new Place.OpeningHours(DataStatus.UNKNOWN, null, List.of(), null, null),
                    new Place.VisitDuration(null, DataStatus.UNKNOWN, null, null),
                    new Place.PlacePrice(null, DataStatus.UNKNOWN, Place.PriceUnit.PER_PERSON, true, null, null), null,
                    null, null, "Người dùng thêm", null, "12 Trần Phú", null, null, null, null, List.of(),
                    PlaceOrigin.USER_PINNED);

    /** Ngày 1: a 09–10, nơi tự thêm 18:00–19:30; ngày 2: c 09–10:30. */
    static ChangeDraft.Result withOwn(Activity a, Activity own, Activity c, LocalDateTime now, Op... ops) {
        return ChangeDraft.evaluate(List.of(new Day(1, D1, DA_NANG, List.of(a, own), DINING),
                new Day(2, D2, DA_NANG, List.of(c), List.of())), STAYS, PLACES, Bounds.NONE, now, List.of(ops));
    }

    /** TASK-171 TC-04: dời, chuyển ngày, bỏ, thay nơi tự thêm ⇒ {@code not_supported}, không kèm tên, kể cả đang cố định. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void task171_tc04_operationOnOwnPlace_notSupported_withoutName(boolean pinned) {
        Activity own = new Activity(UUID.randomUUID(), OWN, t("18:00"), t("19:30"), pinned);
        Refused refused = new Refused(UnsupportedReason.NOT_SUPPORTED, null);

        for (Op op : List.of(op(Operation.SET_TIME, own, null, null, "17:00", null),
                op(Operation.MOVE_DAY, own, null, 2, null, null), op(Operation.REMOVE, own, null, null, null, null),
                op(Operation.REPLACE_PLACE, own, 3, null, null, null),
                op(Operation.REPLACE_PLACE, own, 10, null, null, null))) {
            assertThat(withOwn(a, own, c, BEFORE, op)).as(op.operation().name()).isEqualTo(refused);
            // Kèm một thao tác hợp lệ khác thì vẫn bỏ cả đề xuất
            assertThat(withOwn(a, own, c, BEFORE, op(Operation.SET_TIME, c, null, null, "14:00", null), op))
                    .as(op.operation().name()).isEqualTo(refused);
        }
    }

    /** TASK-171 TC-04: nơi tự thêm chưa cố định vẫn đứng yên khi nơi trước nó bị lùi. */
    @Test
    void task171_tc04_ownPlaceStaysPut() {
        Activity own = new Activity(UUID.randomUUID(), OWN, t("10:15"), t("11:00"), false);

        assertThat(withOwn(a, own, c, BEFORE, op(Operation.SET_TIME, a, null, null, "09:30", null)))
                .isEqualTo(new Refused(UnsupportedReason.NO_VALID_SCHEDULE, null));

        Ready fits = (Ready) withOwn(a, own, c, BEFORE, op(Operation.SET_TIME, a, null, null, "09:15", null));
        assertThat(fits.changes()).singleElement().satisfies(x -> assertThat(x.activityId()).isEqualTo(a.id()));
        assertThat(fits.days().get(0).activities()).contains(
                new NewActivity(own.id(), OWN.id(), t("10:15"), t("11:00")));

        Ready removed = (Ready) withOwn(a, own, c, BEFORE, op(Operation.REMOVE, a, null, null, null, null));
        assertThat(removed.days().get(0).activities()).containsExactly(
                new NewActivity(own.id(), OWN.id(), t("10:15"), t("11:00")));
    }

    @Test
    void tc03_overlap_openingHours_midnight() {
        assertThat(refused(BEFORE, op(Operation.SET_TIME, b, null, null, "09:30", null)))
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
        assertThat(refused(BEFORE, op(Operation.SET_TIME, a, null, null, "16:30", null)))
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
        assertThat(refused(BEFORE, op(Operation.SET_TIME, b, null, null, "23:30", null)))
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
        assertThat(refused(BEFORE, op(Operation.SET_TIME, b, null, null, "13:00", "13:00")))
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);

        assertThat(ready(op(Operation.SET_TIME, b, null, null, "13:00", null)).changes().get(0)
                .openingHoursUnknown()).isTrue();
    }

    /** Nơi 6 mở 08–17 từ thứ Ba, cần 120 phút. */
    static ChangeDraft.Result addLate(List<Activity> dayOne, Bounds bounds, LocalDateTime now, Op op) {
        return ChangeDraft.evaluate(List.of(new Day(1, D1, DA_NANG, dayOne, List.of())), List.of(), PLACES, bounds,
                now, List.of(op));
    }

    @Test
    void task178_tc09_addEndsAfterClosing_shiftedToEndAtClosing() {
        for (String end : new String[]{"17:30", null}) {
            Ready r = (Ready) addLate(List.of(a, b), Bounds.NONE, BEFORE,
                    op(Operation.ADD, null, 6, 1, "15:30", end));

            assertThat(r.changes()).singleElement().satisfies(x -> {
                assertThat(x.kind()).isEqualTo(ChangeKind.ADD);
                assertThat(x.after().start()).isEqualTo(t("15:00"));
                assertThat(x.after().end()).isEqualTo(t("17:00"));
            });
            assertThat(r.days().get(0).activities()).containsExactly(
                    new NewActivity(a.id(), place(1).id(), t("09:00"), t("10:00")),
                    new NewActivity(b.id(), place(2).id(), t("11:00"), t("12:00")),
                    new NewActivity(null, place(6).id(), t("15:00"), t("17:00")));
        }
        // Xong đúng giờ đóng cửa thì giữ nguyên
        Ready fits = (Ready) addLate(List.of(), Bounds.NONE, BEFORE, op(Operation.ADD, null, 6, 1, "15:00", "17:00"));
        assertThat(fits.changes().get(0).after().start()).isEqualTo(t("15:00"));
    }

    @Test
    void task178_tc10_shiftedTimeStillChecked() {
        Op late = op(Operation.ADD, null, 6, 1, "15:30", "17:30");
        Refused refused = new Refused(UnsupportedReason.NO_VALID_SCHEDULE, null);

        assertThat(addLate(List.of(act(2, "14:30", "15:20")), Bounds.NONE, BEFORE, late)).isEqualTo(refused);
        assertThat(addLate(List.of(), new Bounds(D1.atTime(15, 15), null), BEFORE, late)).isEqualTo(refused);
        assertThat(addLate(List.of(), new Bounds(null, D1.atTime(16, 0)), BEFORE, late)).isEqualTo(refused);
        assertThat(addLate(List.of(), Bounds.NONE, D1.atTime(15, 10), late)).isEqualTo(refused);
        // Dài hơn cả khoảng mở cửa; bắt đầu từ lúc đóng cửa trở đi
        assertThat(addLate(List.of(), Bounds.NONE, BEFORE, op(Operation.ADD, null, 6, 1, "09:00", "18:30")))
                .isEqualTo(refused);
        for (String start : List.of("17:00", "17:30")) {
            assertThat(addLate(List.of(), Bounds.NONE, BEFORE, op(Operation.ADD, null, 6, 1, start, "19:30")))
                    .as(start).isEqualTo(refused);
        }
        // Vừa sát hoạt động trước và giới hạn thì được, dù không còn khoảng di chuyển
        Ready tight = (Ready) addLate(List.of(act(2, "14:00", "15:00")),
                new Bounds(D1.atTime(15, 0), D1.atTime(17, 0)), D1.atTime(14, 59), late);
        assertThat(tight.changes()).singleElement().satisfies(x -> {
            assertThat(x.after().start()).isEqualTo(t("15:00"));
            assertThat(x.after().end()).isEqualTo(t("17:00"));
        });
    }

    @Test
    void task178_tc11_onlyNewPlacesWithKnownHoursAreShifted() {
        assertThat(refused(BEFORE, op(Operation.REPLACE_PLACE, a, 6, null, "15:30", "17:30")))
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
        assertThat(refused(BEFORE, op(Operation.SET_TIME, a, null, null, "16:30", "17:30")))
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);

        Ready unknown = (Ready) addLate(List.of(), Bounds.NONE, BEFORE, op(Operation.ADD, null, 2, 1, "16:30", "17:30"));
        assertThat(unknown.changes().get(0).after().start()).isEqualTo(t("16:30"));
        assertThat(unknown.changes().get(0).openingHoursUnknown()).isTrue();
    }

    @Test
    void tc03_existingOverlapBetweenUntouchedActivities_notBlocking() {
        Activity x = act(1, "14:00", "15:00");
        Activity y = act(3, "14:30", "15:30");
        ChangeDraft.Result r = ChangeDraft.evaluate(List.of(new Day(1, D1, DA_NANG, List.of(a, x, y), List.of())), List.of(), PLACES,
                Bounds.NONE, BEFORE,
                List.of(op(Operation.SET_TIME, a, null, null, "10:00", null)));

        assertThat(r).isInstanceOf(Ready.class);
    }

    /** Giờ đi của ngày đầu, giờ về của ngày cuối. */
    @Test
    void tc03_outsideDepartureOrReturn_refused() {
        Bounds bounds = new Bounds(D1.atTime(8, 30), D2.atTime(12, 0));

        assertThat(ChangeDraft.evaluate(days(), STAYS, PLACES, bounds, BEFORE,
                List.of(op(Operation.SET_TIME, a, null, null, "08:00", null))))
                .isEqualTo(new Refused(UnsupportedReason.NO_VALID_SCHEDULE, null));
        assertThat(ChangeDraft.evaluate(days(), STAYS, PLACES, bounds, BEFORE,
                List.of(op(Operation.SET_TIME, c, null, null, "11:00", null))))
                .isEqualTo(new Refused(UnsupportedReason.NO_VALID_SCHEDULE, null));
        assertThat(ChangeDraft.evaluate(days(), STAYS, PLACES, bounds, BEFORE,
                List.of(op(Operation.SET_TIME, a, null, null, "08:30", null),
                        op(Operation.SET_TIME, c, null, null, "10:30", null)))).isInstanceOf(Ready.class);
    }

    @Test
    void tc04_unknownIds_wrongDestination_missingFields() {
        assertThat(refused(BEFORE, new Op(Operation.REMOVE, UUID.randomUUID(), null, null, null, null)))
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
        assertThat(refused(BEFORE, new Op(Operation.ADD, null, UUID.randomUUID(), 1, t("14:00"), null)))
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
        assertThat(refused(BEFORE, op(Operation.ADD, null, 3, 9, "14:00", null)))
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
        assertThat(refused(BEFORE, op(Operation.ADD, null, 3, 1, null, null)))
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
        UUID hoiAn = UUID.fromString("01900000-0000-7000-8000-0000000e0301");
        assertThat(refused(BEFORE, new Op(Operation.REPLACE_PLACE, a.id(), hoiAn, null, null, null)))
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
        // Một thao tác hỏng ⇒ không áp phần còn lại
        assertThat(refused(BEFORE, op(Operation.REMOVE, b, null, null, null, null),
                op(Operation.REMOVE, b, null, null, null, null))).isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
    }

    /** Chỗ ở là lựa chọn riêng của lịch trình, không xếp thành hoạt động. */
    @Test
    void tc04_lodgingAsActivity_notSupported() {
        assertThat(refused(BEFORE, op(Operation.ADD, null, 7, 1, "14:00", null)))
                .isEqualTo(UnsupportedReason.NOT_SUPPORTED);
        assertThat(refused(BEFORE, op(Operation.REPLACE_PLACE, a, 7, null, null, null)))
                .isEqualTo(UnsupportedReason.NOT_SUPPORTED);
    }

    /** Không đưa vào lịch một nơi đã có, kể cả ở ngày khác; nơi đó bị bỏ trong cùng đề xuất thì được. */
    @Test
    void task079_placeAlreadyInItinerary_noAlternative() {
        assertThat(refused(BEFORE, op(Operation.REPLACE_PLACE, a, 2, null, null, null)))
                .isEqualTo(UnsupportedReason.NO_ALTERNATIVE);
        assertThat(refused(BEFORE, op(Operation.ADD, null, 1, 2, "14:00", null)))
                .isEqualTo(UnsupportedReason.NO_ALTERNATIVE);
        assertThat(ready(op(Operation.REMOVE, b, null, null, null, null),
                op(Operation.REPLACE_PLACE, a, 2, null, null, null)).changes()).hasSize(2);
    }

    /** "Không đi chợ nữa, kiếm quán cà phê": bỏ hoạt động, quán thành lựa chọn của ngày đó. */
    /** TASK-081 FR-T081-4: bỏ hoạt động, quán ăn thay vào bữa có khung giờ chứa hoạt động đó. */
    @Test
    void task081_tc01_activityReplacedByDining_mealOfItsHours() {
        Ready r = ready(op(Operation.REPLACE_PLACE, b, 10, null, null, null)); // 11:00–12:00 ⇒ trưa

        assertThat(r.changes()).extracting(Change::kind).containsExactly(ChangeKind.REMOVE);
        assertThat(r.days().get(0).activities()).extracting(NewActivity::id).containsExactly(a.id());
        assertThat(r.choices()).extracting(ChoiceChange::kind).containsExactly(ChangeKind.CHANGE_DINING);
        assertThat(r.dining()).containsExactly(Map.entry(D1,
                Map.of(Meal.LUNCH, new MealPick(List.of(place(10).id()), List.of(place(9).id())))));

        // 09:00–10:00 không thuộc bữa nào ⇒ hỏi lại; câu nêu bữa thì theo câu
        assertThat(refused(BEFORE, op(Operation.REPLACE_PLACE, a, 10, null, null, null)))
                .isEqualTo(UnsupportedReason.MEAL_UNCLEAR);
        Ready dinner = (Ready) ChangeDraft.evaluate(days(), STAYS, PLACES, Bounds.NONE, BEFORE,
                List.of(op(Operation.REPLACE_PLACE, a, 10, null, null, null)), Set.of(Meal.DINNER));
        assertThat(dinner.dining().get(D1)).containsOnlyKeys(Meal.DINNER);

        Ready added = ready(op(Operation.ADD, null, 10, 1, "13:00", null, Meal.DINNER));
        assertThat(added.changes()).isEmpty();
        assertThat(added.dining()).containsOnlyKeys(D1);

        Activity pinned = new Activity(b.id(), b.place(), b.start(), b.end(), true);
        assertThat(((Refused) ChangeDraft.evaluate(List.of(new Day(1, D1, DA_NANG, List.of(a, pinned), DINING)), STAYS,
                PLACES, Bounds.NONE, BEFORE, List.of(op(Operation.REPLACE_PLACE, pinned, 10, null, null, null))))
                .reason()).isEqualTo(UnsupportedReason.PINNED);
        assertThat(refused(BEFORE, op(Operation.REPLACE_PLACE, b, 9, null, null, null)))
                .isEqualTo(UnsupportedReason.NO_ALTERNATIVE); // quán đang chọn sẵn
    }

    @Test
    void tc04_nothingChanges_notSupported() {
        assertThat(refused(BEFORE)).isEqualTo(UnsupportedReason.NOT_SUPPORTED);
        assertThat(refused(BEFORE, op(Operation.SET_TIME, a, null, null, "09:00", null)))
                .isEqualTo(UnsupportedReason.NOT_SUPPORTED);
    }

    @Test
    void task081_tc01_changeDiningAndLodging_newPlaceSelected_oldBecomesAlternative() {
        Ready r = ready(op(Operation.SET_DINING, null, 10, 1, null, null, Meal.LUNCH),
                op(Operation.SET_LODGING, null, 7, null, null, null));

        assertThat(r.changes()).isEmpty();
        assertThat(r.choices()).containsExactly(
                new ChoiceChange(ChangeKind.CHANGE_DINING, D1, DA_NANG, choice(9), choice(10), false, D1, List.of(),
                        Meal.LUNCH, new MealPick(List.of(place(10).id()), List.of(place(9).id()))),
                new ChoiceChange(ChangeKind.CHANGE_LODGING, null, DA_NANG, choice(8), choice(7), false, D2,
                        List.of(place(7).id(), place(8).id()), null, null));
        assertThat(r.days().get(0).activities()).extracting(NewActivity::id).containsExactly(a.id(), b.id());
        assertThat(ready(op(Operation.SET_DINING, null, 9, 2, null, null, Meal.DINNER)).choices().get(0).before())
                .isNull();
    }

    /** Đổi quán tối: chỉ bữa tối nằm trong kết quả, trưa và cà phê giữ nguyên; dự phòng cũ bị thay. */
    @Test
    void task081_tc01_dinnerOnly_otherMealsKept() {
        Choice oldDinner = new Choice(UUID.randomUUID(), "Quán tối cũ");
        Choice spare = new Choice(UUID.randomUUID(), "Quán tối dự phòng");
        List<Day> days = List.of(new Day(1, D1, DA_NANG, List.of(a, b), List.of(row(Meal.LUNCH, 9, true),
                new Dining(Meal.DINNER, oldDinner.id(), oldDinner.name(), true),
                new Dining(Meal.DINNER, spare.id(), spare.name(), false))));

        Ready r = (Ready) ChangeDraft.evaluate(days, STAYS, PLACES, Bounds.NONE, BEFORE,
                List.of(op(Operation.SET_DINING, null, 10, 1, null, null, Meal.DINNER)));

        assertThat(r.choices().get(0).before()).isEqualTo(oldDinner);
        assertThat(r.dining().get(D1)).containsExactly(Map.entry(Meal.DINNER,
                new MealPick(List.of(place(10).id()), List.of(oldDinner.id()))));
        // Quán đang là trưa của ngày không được đưa vào bữa tối
        assertThat(((Refused) ChangeDraft.evaluate(days, STAYS, PLACES, Bounds.NONE, BEFORE,
                List.of(op(Operation.SET_DINING, null, 9, 1, null, null, Meal.DINNER)))).reason())
                .isEqualTo(UnsupportedReason.NO_ALTERNATIVE);
    }

    /** Bữa của quán ăn: câu nêu bữa thắng AI; AI không nêu thì lấy bữa duy nhất của ngày; không rõ ⇒ hỏi lại. */
    @Test
    void task081_tc01_restaurantMeal_decidedByCode() {
        Op noMeal = op(Operation.SET_DINING, null, 10, 1, null, null);
        assertThat(refused(BEFORE, noMeal)).isEqualTo(UnsupportedReason.MEAL_UNCLEAR);

        Ready asked = (Ready) ChangeDraft.evaluate(days(), STAYS, PLACES, Bounds.NONE, BEFORE,
                List.of(op(Operation.SET_DINING, null, 10, 1, null, null, Meal.DINNER)), Set.of(Meal.LUNCH));
        assertThat(asked.choices().get(0).meal()).isEqualTo(Meal.LUNCH);

        List<Day> dinnerOnly = List.of(new Day(1, D1, DA_NANG, List.of(a, b), List.of(), new MealSlots(false, true,
                false, true)));
        Ready only = (Ready) ChangeDraft.evaluate(dinnerOnly, STAYS, PLACES, Bounds.NONE, BEFORE, List.of(noMeal));
        assertThat(only.choices().get(0).meal()).isEqualTo(Meal.DINNER);
    }

    static Place cafe(String name) {
        Place base = place(10);
        return new Place(UUID.randomUUID(), base.destinationId(), base.type(), name, base.coordinates(),
                base.interestTags(), base.dishes(), base.openingHours(), base.visitDuration(), base.price(),
                base.rating(), base.ratingCount(), base.providerUrl(), base.source(), base.updatedAt());
    }

    /** Cà phê: còn chỗ thì thêm; đủ 2 thì thay quán thứ hai; gọi tên thì thay đúng quán đó; bỏ một quán. */
    @Test
    void task081_tc01_cafe_addReplaceRemove() {
        Place cafe = cafe("Cà phê mới");
        Map<UUID, Place> places = new HashMap<>(PLACES);
        places.put(cafe.id(), cafe);
        Dining first = new Dining(Meal.CAFE, UUID.randomUUID(), "Old Coffee", true);
        Dining second = new Dining(Meal.CAFE, UUID.randomUUID(), "Cà phê hai", true);
        Dining spare = new Dining(Meal.CAFE, UUID.randomUUID(), "Cà phê dự phòng", false);
        Op add = new Op(Operation.SET_DINING, null, cafe.id(), 1, null, null, Meal.CAFE, null);

        Ready one = (Ready) ChangeDraft.evaluate(List.of(new Day(1, D1, DA_NANG, List.of(a, b),
                List.of(row(Meal.LUNCH, 9, true), first))), STAYS, places, Bounds.NONE, BEFORE, List.of(add));
        assertThat(one.choices().get(0).before()).isNull();
        assertThat(one.dining().get(D1)).containsExactly(Map.entry(Meal.CAFE,
                new MealPick(List.of(first.id(), cafe.id()), List.of())));

        List<Day> full = List.of(new Day(1, D1, DA_NANG, List.of(a, b),
                List.of(row(Meal.LUNCH, 9, true), first, second, spare)));
        Ready two = (Ready) ChangeDraft.evaluate(full, STAYS, places, Bounds.NONE, BEFORE, List.of(add));
        assertThat(two.choices().get(0).before()).isEqualTo(second.choice());
        assertThat(two.dining().get(D1).get(Meal.CAFE))
                .isEqualTo(new MealPick(List.of(first.id(), cafe.id()), List.of(second.id())));

        Ready named = (Ready) ChangeDraft.evaluate(full, STAYS, places, Bounds.NONE, BEFORE,
                List.of(new Op(Operation.SET_DINING, null, cafe.id(), 1, null, null, Meal.CAFE, first.id())));
        assertThat(named.dining().get(D1).get(Meal.CAFE))
                .isEqualTo(new MealPick(List.of(cafe.id(), second.id()), List.of(first.id())));

        Ready removed = (Ready) ChangeDraft.evaluate(full, STAYS, places, Bounds.NONE, BEFORE,
                List.of(new Op(Operation.REMOVE_DINING, null, second.id(), 1, null, null, Meal.CAFE, null)));
        assertThat(removed.choices().get(0).after()).isNull();
        assertThat(removed.choices().get(0).before()).isEqualTo(second.choice());
        assertThat(removed.dining().get(D1).get(Meal.CAFE))
                .isEqualTo(new MealPick(List.of(first.id()), List.of(spare.id())));

        // Cà phê và quán ăn là hai chỗ: cùng một câu được
        Ready both = (Ready) ChangeDraft.evaluate(full, STAYS, places, Bounds.NONE, BEFORE,
                List.of(add, op(Operation.SET_DINING, null, 10, 1, null, null, Meal.LUNCH)));
        assertThat(both.dining().get(D1)).containsOnlyKeys(Meal.LUNCH, Meal.CAFE);
    }

    /** AC: AI trả quán cà phê cho bữa trưa, tối (hoặc quán ăn cho chỗ cà phê) ⇒ không đề xuất. */
    @Test
    void task081_tc04_cafeForMeal_refused() {
        Place cafe = cafe("Cà phê mới");
        Map<UUID, Place> places = new HashMap<>(PLACES);
        places.put(cafe.id(), cafe);
        for (Op op : List.of(new Op(Operation.SET_DINING, null, cafe.id(), 1, null, null, Meal.DINNER, null),
                op(Operation.SET_DINING, null, 10, 1, null, null, Meal.CAFE))) {
            assertThat(((Refused) ChangeDraft.evaluate(days(), STAYS, places, Bounds.NONE, BEFORE, List.of(op)))
                    .reason()).isEqualTo(UnsupportedReason.NO_ALTERNATIVE);
        }
        assertThat(((Refused) ChangeDraft.evaluate(days(), STAYS, places, Bounds.NONE, BEFORE,
                List.of(new Op(Operation.SET_DINING, null, cafe.id(), 1, null, null, null, null)),
                Set.of(Meal.DINNER))).reason()).isEqualTo(UnsupportedReason.NO_ALTERNATIVE);
    }

    @Test
    void task079_choiceRefused() {
        for (Op op : List.of(op(Operation.SET_DINING, null, 9, 1, null, null, Meal.LUNCH), // đang chọn
                op(Operation.SET_DINING, null, 1, 1, null, null, Meal.LUNCH), // sai loại
                new Op(Operation.REMOVE_DINING, null, place(9).id(), 1, null, null, Meal.LUNCH, null), // không bỏ quán ăn
                op(Operation.SET_LODGING, null, 8, null, null, null), op(Operation.SET_LODGING, null, 9, null, null, null),
                new Op(Operation.SET_LODGING, null, UUID.fromString("01900000-0000-7000-8000-0000000e0307"), null, null,
                        null))) { // Hội An, ngoài chuyến
            assertThat(refused(BEFORE, op)).isEqualTo(UnsupportedReason.NO_ALTERNATIVE);
        }
        assertThat(refused(D2.atTime(8, 0), op(Operation.SET_DINING, null, 10, 1, null, null, Meal.LUNCH)))
                .isEqualTo(UnsupportedReason.PAST_DAY);
        assertThat(refused(D2.plusDays(1).atTime(8, 0), op(Operation.SET_LODGING, null, 7, null, null, null)))
                .isEqualTo(UnsupportedReason.PAST_DAY);
        assertThat(refused(BEFORE, op(Operation.SET_LODGING, null, 7, null, null, null),
                op(Operation.SET_LODGING, null, 7, null, null, null))).isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
        // TASK-081 §6: hai thao tác cho cùng một bữa ⇒ bỏ cả đề xuất
        Place one = cafe("Cà phê một");
        Place two = cafe("Cà phê hai");
        Map<UUID, Place> places = new HashMap<>(PLACES);
        places.put(one.id(), one);
        places.put(two.id(), two);
        assertThat(((Refused) ChangeDraft.evaluate(days(), STAYS, places, Bounds.NONE, BEFORE, List.of(
                new Op(Operation.SET_DINING, null, one.id(), 1, null, null, Meal.CAFE, null),
                new Op(Operation.SET_DINING, null, two.id(), 1, null, null, Meal.CAFE, null)))).reason())
                .isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
    }

    static Place categorized(String name, Place.DiningCategory category) {
        Place base = place(10);
        return new Place(UUID.randomUUID(), base.destinationId(), base.type(), name, base.coordinates(),
                base.interestTags(), base.dishes(), base.openingHours(), base.visitDuration(), base.price(),
                base.rating(), base.ratingCount(), base.providerUrl(), base.source(), base.updatedAt(), null, null,
                null, category, null);
    }

    /** TASK-141 TC-13: loại quán thắng tên — quán trà chỉ vào chỗ cà phê, nhà hàng tên "Cafe" chỉ vào trưa, tối. */
    @Test
    void task141_tc13_diningCategoryDecidesMeal() {
        Place tea = categorized("Trà Việt", Place.DiningCategory.DESSERT_DRINKS);
        Place restaurant = categorized("Journeys Cafe", Place.DiningCategory.RESTAURANT);
        Map<UUID, Place> places = new HashMap<>(PLACES);
        places.put(tea.id(), tea);
        places.put(restaurant.id(), restaurant);

        for (Op ok : List.of(new Op(Operation.SET_DINING, null, tea.id(), 1, null, null, Meal.CAFE, null),
                new Op(Operation.SET_DINING, null, restaurant.id(), 1, null, null, Meal.LUNCH, null))) {
            Ready r = (Ready) ChangeDraft.evaluate(days(), STAYS, places, Bounds.NONE, BEFORE, List.of(ok));
            assertThat(r.choices().get(0).meal()).isEqualTo(ok.meal());
        }
        for (Op bad : List.of(new Op(Operation.SET_DINING, null, tea.id(), 1, null, null, Meal.LUNCH, null),
                new Op(Operation.SET_DINING, null, restaurant.id(), 1, null, null, Meal.CAFE, null))) {
            assertThat(((Refused) ChangeDraft.evaluate(days(), STAYS, places, Bounds.NONE, BEFORE, List.of(bad)))
                    .reason()).isEqualTo(UnsupportedReason.NO_ALTERNATIVE);
        }
    }
}
