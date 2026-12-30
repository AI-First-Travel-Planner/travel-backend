package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.itinerary.domain.ActivityExtrasMatcher.Old;
import com.aitravelplanner.itinerary.domain.ActivityExtrasMatcher.Slot;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-190 §10, TC-01 đến TC-03. */
class ActivityExtrasMatcherTest {

    private static final LocalDate D1 = LocalDate.of(2027, 1, 10);
    private static final UUID BA_NA = UUID.randomUUID();
    private static final UUID MY_KHE = UUID.randomUUID();

    private static Slot at(UUID place, int day, String start) {
        return new Slot(UUID.randomUUID(), place, D1.plusDays(day - 1L), LocalTime.parse(start));
    }

    private static ActivityExtras note(String value) {
        return ActivityExtras.NONE.withNote(value);
    }

    // TC-01
    @Test
    void samePlace_otherDay_moves_goneOrEmpty_doesNot() {
        Slot fresh = at(BA_NA, 2, "14:00");
        Slot other = at(UUID.randomUUID(), 1, "09:00");
        ActivityExtras both = new ActivityExtras("vé đã mua", 450_000L);

        assertThat(ActivityExtrasMatcher.match(List.of(new Old(at(BA_NA, 1, "09:00"), both),
                new Old(at(MY_KHE, 1, "13:00"), note("mất"))), List.of(fresh, other)))
                .isEqualTo(Map.of(fresh.id(), both));
        assertThat(ActivityExtrasMatcher.match(List.of(new Old(at(BA_NA, 1, "09:00"), ActivityExtras.NONE)),
                List.of(fresh))).isEmpty();
    }

    // TC-02 — "sáng" đứng trước nhưng chỉ khớp theo nơi, không được lấy chỗ của "chiều" khớp đúng ngày giờ
    @Test
    void exactSlotWinsBeforeOthers() {
        Slot exact = at(BA_NA, 2, "15:00");
        Slot moved = at(BA_NA, 3, "08:00");

        assertThat(ActivityExtrasMatcher.match(List.of(new Old(at(BA_NA, 1, "09:00"), note("sáng")),
                new Old(at(BA_NA, 2, "15:00"), note("chiều"))), List.of(moved, exact)))
                .isEqualTo(Map.of(exact.id(), note("chiều"), moved.id(), note("sáng")));
    }

    @Test
    void sameDayWinsBeforeOtherDay() {
        Slot early = at(BA_NA, 1, "09:00");
        Slot sameDay = at(BA_NA, 2, "10:00");

        assertThat(ActivityExtrasMatcher.match(List.of(new Old(at(BA_NA, 2, "15:00"), note("a"))),
                List.of(early, sameDay))).isEqualTo(Map.of(sameDay.id(), note("a")));
    }

    // TC-03
    @Test
    void eachSideUsedOnce() {
        Slot only = at(BA_NA, 3, "09:00");
        Slot second = at(BA_NA, 3, "16:00");
        Old first = new Old(at(BA_NA, 1, "09:00"), note("một"));

        assertThat(ActivityExtrasMatcher.match(List.of(new Old(at(BA_NA, 2, "09:00"), note("hai")), first),
                List.of(only))).isEqualTo(Map.of(only.id(), note("một")));
        assertThat(ActivityExtrasMatcher.match(List.of(first), List.of(second, only)))
                .isEqualTo(Map.of(only.id(), note("một")));
    }
}
