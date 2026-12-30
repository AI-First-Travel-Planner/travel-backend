package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.itinerary.domain.ActivityEdits.Create;
import com.aitravelplanner.itinerary.domain.ActivityEdits.Current;
import com.aitravelplanner.itinerary.domain.ActivityEdits.InActivity;
import com.aitravelplanner.itinerary.domain.ActivityEdits.InDay;
import com.aitravelplanner.itinerary.domain.ActivityEdits.Invalid;
import com.aitravelplanner.itinerary.domain.ActivityEdits.Plan;
import com.aitravelplanner.itinerary.domain.ActivityEdits.Result;
import com.aitravelplanner.itinerary.domain.ActivityEdits.Update;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-025 §10 TC-1 → TC-12 — bộ kiểm và áp sửa tay lịch trình (hàm thuần). */
class ActivityEditsTest {

    static final LocalDate D1 = LocalDate.of(2026, 12, 20);
    static final LocalDate D2 = D1.plusDays(1);
    static final List<LocalDate> DATES = List.of(D1, D2);
    static final UUID P1 = UUID.fromString("01900000-0000-7000-8000-0000000e0201");
    static final UUID P2 = UUID.fromString("01900000-0000-7000-8000-0000000e0202");
    static final UUID P4 = UUID.fromString("01900000-0000-7000-8000-0000000e0204");
    /** Địa điểm của điểm đến không thuộc chuyến đi. */
    static final UUID OUTSIDE = UUID.fromString("01900000-0000-7000-8000-0000000e0301");
    static final Set<UUID> ALLOWED = Set.of(P1, P2, P4);

    static final UUID A = UUID.fromString("01900000-0000-7000-8000-0000000a0001");
    static final UUID B = UUID.fromString("01900000-0000-7000-8000-0000000a0002");

    /** A: ngày 1, P1 09:00–10:00, chưa ghim · B: ngày 2, P2 09:00–10:00, chưa ghim. */
    static List<Current> current() {
        return List.of(
                new Current(A, D1, P1, LocalTime.of(9, 0), LocalTime.of(10, 0), false, false),
                new Current(B, D2, P2, LocalTime.of(9, 0), LocalTime.of(10, 0), false, false));
    }

    static InActivity act(UUID id, UUID place, String start, String end) {
        return new InActivity(id, place, start, end, null, null);
    }

    static InActivity act(UUID id, UUID place, String start, String end, Boolean pinned) {
        return new InActivity(id, place, start, end, pinned, null);
    }

    static InActivity actFlag(UUID id, UUID place, String start, String end, Boolean manuallyEdited) {
        return new InActivity(id, place, start, end, null, manuallyEdited);
    }

    static InActivity sameA() {
        return act(A, P1, "09:00", "10:00");
    }

    static InActivity sameB() {
        return act(B, P2, "09:00", "10:00");
    }

    static List<InDay> days(List<InActivity> day1, List<InActivity> day2) {
        return List.of(new InDay(D1.toString(), day1), new InDay(D2.toString(), day2));
    }

    static Result run(List<Current> current, List<InDay> days) {
        return ActivityEdits.evaluate(current, DATES, ALLOWED, days);
    }

    static Plan plan(Result r) {
        assertThat(r).isInstanceOf(Plan.class);
        return (Plan) r;
    }

    static List<FieldErrorItem> errors(Result r) {
        assertThat(r).isInstanceOf(Invalid.class);
        return ((Invalid) r).fieldErrors();
    }

    // TC-1
    @Test
    void changeTime_updatesOnlyThatActivity_markedManuallyEdited() {
        Plan p = plan(run(current(), days(List.of(act(A, P1, "14:00", "15:00")), List.of(sameB()))));

        assertThat(p.updates()).containsExactly(
                new Update(A, D1, P1, LocalTime.of(14, 0), LocalTime.of(15, 0), false, true));
        assertThat(p.creates()).isEmpty();
        assertThat(p.deletes()).isEmpty();
    }

    // TC-2
    @Test
    void pinOnly_changesPin_notManuallyEdited() {
        Plan p = plan(run(current(), days(List.of(sameA()), List.of(act(B, P2, "09:00", "10:00", true)))));

        assertThat(p.updates()).containsExactly(
                new Update(B, D2, P2, LocalTime.of(9, 0), LocalTime.of(10, 0), true, false));
    }

    // TC-3
    @Test
    void pinnedActivity_editedWithoutIsPinned_keepsPin() {
        List<Current> cur = List.of(
                new Current(A, D1, P1, LocalTime.of(9, 0), LocalTime.of(10, 0), true, false),
                current().get(1));

        Plan p = plan(run(cur, days(List.of(act(A, P1, "11:00", "12:00")), List.of(sameB()))));

        assertThat(p.updates()).containsExactly(
                new Update(A, D1, P1, LocalTime.of(11, 0), LocalTime.of(12, 0), true, true));
    }

    // TC-4
    @Test
    void moveToAnotherDay_changesDate_markedManuallyEdited() {
        Plan p = plan(run(current(), days(List.of(), List.of(sameA(), sameB()))));

        assertThat(p.updates()).containsExactly(
                new Update(A, D2, P1, LocalTime.of(9, 0), LocalTime.of(10, 0), false, true));
        assertThat(p.deletes()).isEmpty();
    }

    // TC-5
    @Test
    void activityMissingFromRequest_isDeleted() {
        Plan p = plan(run(current(), days(List.of(sameA()), List.of())));

        assertThat(p.deletes()).containsExactly(B);
        assertThat(p.updates()).isEmpty();
    }

    // TC-6
    @Test
    void newActivity_allowedPlace_createdManuallyEditedNotPinned() {
        Plan p = plan(run(current(), days(List.of(sameA(), act(null, P4, "10:30", "11:30")), List.of(sameB()))));

        assertThat(p.creates()).containsExactly(new Create(D1, P4, LocalTime.of(10, 30), LocalTime.of(11, 30), false));
        assertThat(p.updates()).isEmpty();
        assertThat(p.deletes()).isEmpty();
    }

    // TC-7
    @Test
    void startAfterOrEqualEnd_timeInvalidAtStartTime() {
        List<FieldErrorItem> after = errors(run(current(), days(List.of(act(A, P1, "11:00", "10:00")),
                List.of(sameB()))));
        List<FieldErrorItem> equal = errors(run(current(), days(List.of(act(A, P1, "10:00", "10:00")),
                List.of(sameB()))));

        assertThat(after).extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("days[0].activities[0].startTime",
                        "ITINERARY_ACTIVITY_TIME_INVALID"));
        assertThat(equal).extracting(FieldErrorItem::code).containsExactly("ITINERARY_ACTIVITY_TIME_INVALID");
    }

    // TC-8
    @Test
    void badTimeFormat_timeFormatInvalidAtThatField() {
        for (String bad : List.of("9:00", "24:00", "09:00:00")) {
            List<FieldErrorItem> errs = errors(run(current(), days(List.of(act(A, P1, bad, "23:00")),
                    List.of(sameB()))));
            assertThat(errs).extracting(FieldErrorItem::field, FieldErrorItem::code)
                    .as(bad)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple("days[0].activities[0].startTime",
                            "ITINERARY_TIME_FORMAT_INVALID"));
        }
        List<FieldErrorItem> end = errors(run(current(), days(List.of(act(A, P1, "09:00", "9:30")),
                List.of(sameB()))));
        assertThat(end).extracting(FieldErrorItem::field).containsExactly("days[0].activities[0].endTime");
    }

    // TC-9
    @Test
    void daysNotMatchingItinerary_daysMismatch() {
        List<List<InDay>> cases = List.of(
                List.of(new InDay(D1.toString(), List.of(sameA(), sameB()))),
                List.of(new InDay(D1.toString(), List.of(sameA())), new InDay(D2.toString(), List.of(sameB())),
                        new InDay(D2.plusDays(1).toString(), List.of())),
                List.of(new InDay(D1.toString(), List.of(sameA())), new InDay(D1.toString(), List.of(sameB()))),
                List.of(new InDay(D1.toString(), List.of(sameA())), new InDay("21/12/2026", List.of(sameB()))));
        for (List<InDay> c : cases) {
            assertThat(errors(run(current(), c))).extracting(FieldErrorItem::field, FieldErrorItem::code)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple("days", "ITINERARY_DAYS_MISMATCH"));
        }
    }

    // TC-10
    @Test
    void unknownId_notFound_duplicateId_duplicatedAtSecond() {
        UUID foreign = UUID.fromString("01900000-0000-7000-8000-0000000a0999");
        List<FieldErrorItem> unknown = errors(run(current(), days(List.of(sameA(), act(foreign, P1, "11:00", "12:00")),
                List.of(sameB()))));
        List<FieldErrorItem> dup = errors(run(current(), days(List.of(sameA()),
                List.of(sameB(), act(A, P1, "11:00", "12:00")))));

        assertThat(unknown).extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("days[0].activities[1].id",
                        "ITINERARY_ACTIVITY_NOT_FOUND"));
        assertThat(dup).extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("days[1].activities[1].id",
                        "ITINERARY_ACTIVITY_DUPLICATED"));
    }

    // TC-11
    @Test
    void placeOutsideTrip_notAllowedForNewOrChanged_keptPlaceStillValid() {
        List<FieldErrorItem> created = errors(run(current(), days(List.of(sameA(), act(null, OUTSIDE, "11:00",
                "12:00")), List.of(sameB()))));
        List<FieldErrorItem> changed = errors(run(current(), days(List.of(act(A, OUTSIDE, "09:00", "10:00")),
                List.of(sameB()))));
        List<Current> legacy = List.of(
                new Current(A, D1, OUTSIDE, LocalTime.of(9, 0), LocalTime.of(10, 0), false, false),
                current().get(1));
        Result kept = run(legacy, days(List.of(act(A, OUTSIDE, "13:00", "14:00")), List.of(sameB())));

        assertThat(created).extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("days[0].activities[1].placeId",
                        "ITINERARY_PLACE_NOT_ALLOWED"));
        assertThat(changed).extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("days[0].activities[0].placeId",
                        "ITINERARY_PLACE_NOT_ALLOWED"));
        assertThat(plan(kept).updates()).hasSize(1);
    }

    // TC-12
    @Test
    void severalErrors_allReported_noPlan() {
        List<InActivity> day1 = new ArrayList<>();
        day1.add(act(A, P1, "11:00", "10:00"));
        day1.add(act(null, OUTSIDE, "12:00", "13:00"));
        List<FieldErrorItem> errs = errors(run(current(), days(day1, List.of(act(B, P2, "9h", "10:00")))));

        assertThat(errs).extracting(FieldErrorItem::code).containsExactlyInAnyOrder(
                "ITINERARY_ACTIVITY_TIME_INVALID", "ITINERARY_PLACE_NOT_ALLOWED", "ITINERARY_TIME_FORMAT_INVALID");
        assertThat(errs).allSatisfy(e -> assertThat(e.messageVi()).isNotBlank());
    }

    @Test
    void nullPlaceId_placeNotAllowed_notException() {
        List<FieldErrorItem> errs = errors(run(current(), days(List.of(sameA(), act(null, null, "11:00", "12:00")),
                List.of(sameB()))));

        assertThat(errs).extracting(FieldErrorItem::code).containsExactly("ITINERARY_PLACE_NOT_ALLOWED");
    }

    // TASK-026 TC-1
    @Test
    void newActivity_placeOnlyInSuggestions_allowedWhenPassed_introduced() {
        Set<UUID> withSuggestion = Set.of(P1, P2, P4, OUTSIDE);

        Plan p = plan(ActivityEdits.evaluate(current(), DATES, withSuggestion,
                days(List.of(sameA(), act(null, OUTSIDE, "11:00", "12:30")), List.of(sameB()))));

        assertThat(p.creates()).containsExactly(new Create(D1, OUTSIDE, LocalTime.of(11, 0), LocalTime.of(12, 30),
                false));
        assertThat(p.introducedPlaceIds()).containsExactly(OUTSIDE);
    }

    // TASK-026 TC-2
    @Test
    void introducedPlaces_onlyNewOrChangedPlace() {
        Plan changed = plan(run(current(), days(List.of(act(A, P4, "09:00", "10:00")), List.of(sameB()))));
        Plan kept = plan(run(current(), days(List.of(act(A, P1, "13:00", "14:00")), List.of(sameB()))));

        assertThat(changed.introducedPlaceIds()).containsExactly(P4);
        assertThat(kept.introducedPlaceIds()).isEmpty();
    }

    @Test
    void unchangedRequest_emptyPlan() {
        Plan p = plan(run(current(), days(List.of(sameA()), List.of(sameB()))));

        assertThat(p.updates()).isEmpty();
        assertThat(p.creates()).isEmpty();
        assertThat(p.deletes()).isEmpty();
    }

    /** A đã dời sang 14:00 và mang cờ sửa tay. */
    static List<Current> movedA() {
        return List.of(new Current(A, D1, P1, LocalTime.of(14, 0), LocalTime.of(15, 0), false, true),
                current().get(1));
    }

    // TASK-071 TC-12
    @Test
    void explicitManuallyEditedFalse_winsOverComputed_restoresTimeAndFlag() {
        Plan p = plan(run(movedA(), days(List.of(actFlag(A, P1, "09:00", "10:00", false)), List.of(sameB()))));

        assertThat(p.updates()).containsExactly(
                new Update(A, D1, P1, LocalTime.of(9, 0), LocalTime.of(10, 0), false, false));
    }

    // TASK-071 TC-12
    @Test
    void manuallyEditedAbsent_timeRestored_flagStaysTrue() {
        Plan p = plan(run(movedA(), days(List.of(sameA()), List.of(sameB()))));

        assertThat(p.updates()).containsExactly(
                new Update(A, D1, P1, LocalTime.of(9, 0), LocalTime.of(10, 0), false, true));
    }

    // TASK-071 TC-12
    @Test
    void onlyManuallyEditedChanges_isUpdated_sameValueIsNot() {
        Plan changed = plan(run(movedA(), days(List.of(actFlag(A, P1, "14:00", "15:00", false)), List.of(sameB()))));
        Plan same = plan(run(movedA(), days(List.of(actFlag(A, P1, "14:00", "15:00", true)), List.of(sameB()))));

        assertThat(changed.updates()).containsExactly(
                new Update(A, D1, P1, LocalTime.of(14, 0), LocalTime.of(15, 0), false, false));
        assertThat(same.updates()).isEmpty();
    }

    // TASK-071 TC-12
    @Test
    void newActivity_manuallyEditedFalse_ignored_stillCreated() {
        Plan p = plan(run(current(), days(List.of(sameA(), actFlag(null, P4, "10:30", "11:30", false)),
                List.of(sameB()))));

        assertThat(p.creates()).containsExactly(new Create(D1, P4, LocalTime.of(10, 30), LocalTime.of(11, 30), false));
    }

    // TASK-189 TC-10
    @Test
    void extras_onlyReadForNewActivity() {
        ActivityExtras note = new ActivityExtras("vé đã mua", 450_000L);
        ActivityExtras invalid = new ActivityExtras("x".repeat(501), 0L);

        Plan plan = (Plan) ActivityEdits.evaluate(List.of(new Current(A, D1, P1, LocalTime.of(9, 0),
                        LocalTime.of(10, 0), false, false)), List.of(D1), Set.of(P1, P4),
                List.of(new InDay(D1.toString(), List.of(
                        new InActivity(A, P1, "09:00", "10:00", null, null, invalid),
                        new InActivity(null, P4, "10:30", "11:30", null, null, note)))));

        assertThat(plan.updates()).isEmpty();
        assertThat(plan.creates()).extracting(Create::extras).containsExactly(note);

        ActivityEdits.Result rejected = ActivityEdits.evaluate(List.of(), List.of(D1), Set.of(P4),
                List.of(new InDay(D1.toString(), List.of(
                        new InActivity(null, P4, "10:30", "11:30", null, null, invalid)))));
        assertThat(((Invalid) rejected).fieldErrors()).extracting(e -> e.field() + " " + e.code()).containsExactly(
                "days[0].activities[0].note ITINERARY_NOTE_TOO_LONG",
                "days[0].activities[0].budgetVnd ITINERARY_BUDGET_OUT_OF_RANGE");
    }

    // TASK-191 §6.1
    @Test
    void backup_ofNewActivity_mustBeAllowedAndDifferent() {
        List<UUID> backups = List.of(P2, P4, OUTSIDE);
        List<InActivity> activities = backups.stream().map(b -> new InActivity(null, P4, "10:30", "11:30", null, null,
                ActivityExtras.NONE.withBackupPlaceId(b))).toList();

        Result r = ActivityEdits.evaluate(List.of(), List.of(D1), ALLOWED, ALLOWED,
                List.of(new InDay(D1.toString(), activities)));

        assertThat(((Invalid) r).fieldErrors()).extracting(e -> e.field() + " " + e.code()).containsExactly(
                "days[0].activities[1].backupPlaceId ITINERARY_BACKUP_NOT_ALLOWED",
                "days[0].activities[2].backupPlaceId ITINERARY_BACKUP_NOT_ALLOWED");
    }
}
