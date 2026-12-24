package com.aitravelplanner.assistant.domain;

import com.aitravelplanner.assistant.domain.ChangeDraft.Activity;
import com.aitravelplanner.assistant.domain.ChangeDraft.Bounds;
import com.aitravelplanner.assistant.domain.ChangeDraft.Change;
import com.aitravelplanner.assistant.domain.ChangeDraft.ChangeKind;
import com.aitravelplanner.assistant.domain.ChangeDraft.Choice;
import com.aitravelplanner.assistant.domain.ChangeDraft.ChoiceChange;
import com.aitravelplanner.assistant.domain.ChangeDraft.Day;
import com.aitravelplanner.assistant.domain.ChangeDraft.NewActivity;
import com.aitravelplanner.assistant.domain.ChangeDraft.Op;
import com.aitravelplanner.assistant.domain.ChangeDraft.Operation;
import com.aitravelplanner.assistant.domain.ChangeDraft.Ready;
import com.aitravelplanner.assistant.domain.ChangeDraft.Refused;
import com.aitravelplanner.assistant.domain.ChangeDraft.Stay;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.domain.Place;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    /** Ngày 1 đang chọn quán 9; Đà Nẵng đang chọn chỗ ở 8. */
    static final List<Choice> DINING = List.of(choice(9));
    static final List<Stay> STAYS = List.of(new Stay(DA_NANG, List.of(choice(8))));

    List<Day> days() {
        return List.of(new Day(1, D1, DA_NANG, List.of(a, b), DINING), new Day(2, D2, DA_NANG, List.of(c), List.of()));
    }

    static Op op(Operation o, Activity a, Integer place, Integer day, String start, String end) {
        return new Op(o, a == null ? null : a.id(), place == null ? null : place(place).id(), day,
                start == null ? null : t(start), end == null ? null : t(end));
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
    @Test
    void task079_activityReplacedByDining_removedAndDiningChosen() {
        Ready r = ready(op(Operation.REPLACE_PLACE, a, 10, null, null, null));

        assertThat(r.changes()).extracting(Change::kind).containsExactly(ChangeKind.REMOVE);
        assertThat(r.days().get(0).activities()).extracting(NewActivity::id).containsExactly(b.id());
        assertThat(r.choices()).extracting(ChoiceChange::kind).containsExactly(ChangeKind.CHANGE_DINING);
        assertThat(r.dining()).containsEntry(D1, List.of(place(10).id(), place(9).id()));

        Ready added = ready(op(Operation.ADD, null, 10, 1, "13:00", null));
        assertThat(added.changes()).isEmpty();
        assertThat(added.dining()).containsOnlyKeys(D1);

        Activity pinned = new Activity(a.id(), a.place(), a.start(), a.end(), true);
        assertThat(((Refused) ChangeDraft.evaluate(List.of(new Day(1, D1, DA_NANG, List.of(pinned, b), DINING)), STAYS,
                PLACES, Bounds.NONE, BEFORE, List.of(op(Operation.REPLACE_PLACE, pinned, 10, null, null, null))))
                .reason()).isEqualTo(UnsupportedReason.PINNED);
        assertThat(refused(BEFORE, op(Operation.REPLACE_PLACE, a, 9, null, null, null)))
                .isEqualTo(UnsupportedReason.NO_ALTERNATIVE); // quán đang chọn sẵn
    }

    @Test
    void tc04_nothingChanges_notSupported() {
        assertThat(refused(BEFORE)).isEqualTo(UnsupportedReason.NOT_SUPPORTED);
        assertThat(refused(BEFORE, op(Operation.SET_TIME, a, null, null, "09:00", null)))
                .isEqualTo(UnsupportedReason.NOT_SUPPORTED);
    }

    @Test
    void task079_changeDiningAndLodging_newPlaceFirst_activitiesKept() {
        Ready r = ready(op(Operation.SET_DINING, null, 10, 1, null, null),
                op(Operation.SET_LODGING, null, 7, null, null, null));

        assertThat(r.changes()).isEmpty();
        assertThat(r.choices()).containsExactly(
                new ChoiceChange(ChangeKind.CHANGE_DINING, D1, DA_NANG, choice(9), choice(10), false, D1,
                        List.of(place(10).id(), place(9).id())),
                new ChoiceChange(ChangeKind.CHANGE_LODGING, null, DA_NANG, choice(8), choice(7), false, D2,
                        List.of(place(7).id(), place(8).id())));
        assertThat(r.days().get(0).activities()).extracting(NewActivity::id).containsExactly(a.id(), b.id());
        assertThat(ready(op(Operation.SET_DINING, null, 9, 2, null, null)).choices().get(0).before()).isNull();
    }

    @Test
    void task079_atMostThreeChoicesKept() {
        List<Choice> full = List.of(choice(9), new Choice(UUID.randomUUID(), "x"), new Choice(UUID.randomUUID(), "y"));
        Ready r = (Ready) ChangeDraft.evaluate(List.of(new Day(1, D1, DA_NANG, List.of(a), full)), List.of(), PLACES,
                Bounds.NONE, BEFORE, List.of(op(Operation.SET_DINING, null, 10, 1, null, null)));

        assertThat(r.choices().get(0).placeIds())
                .containsExactly(place(10).id(), full.get(0).id(), full.get(1).id());
    }

    /** Quán ăn và quán cà phê là hai chỗ: đổi chỗ này không đụng chỗ kia. */
    @Test
    void task079_cafeAndRestaurant_changedSeparately() {
        Place base = place(10);
        Place cafe = new Place(UUID.randomUUID(), base.destinationId(), base.type(), "Cà phê mới", base.coordinates(),
                base.interestTags(), base.dishes(), base.openingHours(), base.visitDuration(), base.price(),
                base.rating(), base.ratingCount(), base.providerUrl(), base.source(), base.updatedAt());
        Map<UUID, Place> places = new HashMap<>(PLACES);
        places.put(cafe.id(), cafe);
        Choice second = new Choice(UUID.randomUUID(), "Quán hai");
        Choice oldCafe = new Choice(UUID.randomUUID(), "Old Coffee");
        List<Day> days = List.of(new Day(1, D1, DA_NANG, List.of(a, b), List.of(choice(9), second, oldCafe)));
        Op setCafe = new Op(Operation.SET_DINING, null, cafe.id(), 1, null, null);
        Op setRestaurant = op(Operation.SET_DINING, null, 10, 1, null, null);

        Ready r = (Ready) ChangeDraft.evaluate(days, STAYS, places, Bounds.NONE, BEFORE, List.of(setCafe));
        assertThat(r.choices().get(0).before()).isEqualTo(oldCafe);
        assertThat(r.dining().get(D1)).containsExactly(place(9).id(), second.id(), cafe.id());

        r = (Ready) ChangeDraft.evaluate(days, STAYS, places, Bounds.NONE, BEFORE, List.of(setRestaurant));
        assertThat(r.choices().get(0).before()).isEqualTo(choice(9));
        assertThat(r.dining().get(D1)).containsExactly(place(10).id(), place(9).id(), oldCafe.id());

        r = (Ready) ChangeDraft.evaluate(days, STAYS, places, Bounds.NONE, BEFORE, List.of(setCafe, setRestaurant));
        assertThat(r.choices()).hasSize(2);
        assertThat(r.dining().get(D1)).containsExactly(place(10).id(), place(9).id(), cafe.id());
    }

    @Test
    void task079_choiceRefused() {
        for (Op op : List.of(op(Operation.SET_DINING, null, 9, 1, null, null), // đang chọn
                op(Operation.SET_DINING, null, 1, 1, null, null), // sai loại
                op(Operation.SET_LODGING, null, 8, null, null, null), op(Operation.SET_LODGING, null, 9, null, null, null),
                new Op(Operation.SET_LODGING, null, UUID.fromString("01900000-0000-7000-8000-0000000e0307"), null, null,
                        null))) { // Hội An, ngoài chuyến
            assertThat(refused(BEFORE, op)).isEqualTo(UnsupportedReason.NO_ALTERNATIVE);
        }
        assertThat(refused(D2.atTime(8, 0), op(Operation.SET_DINING, null, 10, 1, null, null)))
                .isEqualTo(UnsupportedReason.PAST_DAY);
        assertThat(refused(D2.plusDays(1).atTime(8, 0), op(Operation.SET_LODGING, null, 7, null, null, null)))
                .isEqualTo(UnsupportedReason.PAST_DAY);
        assertThat(refused(BEFORE, op(Operation.SET_LODGING, null, 7, null, null, null),
                op(Operation.SET_LODGING, null, 7, null, null, null))).isEqualTo(UnsupportedReason.NO_VALID_SCHEDULE);
    }
}
