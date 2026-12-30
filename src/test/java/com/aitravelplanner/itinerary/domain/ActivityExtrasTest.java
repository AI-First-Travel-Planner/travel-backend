package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.common.api.FieldErrorItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-189 §6.1, 6.3. */
class ActivityExtrasTest {

    private static ActivityExtras note(String value) {
        return ActivityExtras.NONE.withNote(value);
    }

    @Test
    void cleanNote_trimsBothEnds_keepsLineBreaks_dropsUnstorableCharacters() {
        assertThat(ActivityExtras.cleanNote("  \u00a0Mang áo\nvé đã mua \t")).isEqualTo("Mang áo\nvé đã mua");
        assertThat(ActivityExtras.cleanNote("a\u0000b\ud83d")).isEqualTo("ab");
        assertThat(ActivityExtras.cleanNote("🎒 đi")).isEqualTo("🎒 đi");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\u00a0\n", "\u0000"})
    void cleanNote_nothingLeft_null(String raw) {
        assertThat(ActivityExtras.cleanNote(raw)).isNull();
    }

    @Test
    void note_countsUnicodeCodePoints() {
        assertThat(note("ế".repeat(499) + "🎒").errors("")).isEmpty();
        assertThat(note("ế".repeat(500) + "🎒").errors("days[0].activities[1].")).extracting(FieldErrorItem::field,
                FieldErrorItem::code).containsExactly(org.assertj.core.groups.Tuple.tuple("days[0].activities[1].note",
                "ITINERARY_NOTE_TOO_LONG"));
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 10_000_000_000L})
    void budget_insideRange(long value) {
        assertThat(ActivityExtras.NONE.withBudgetVnd(value).errors("")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 10_000_000_001L, Long.MAX_VALUE})
    void budget_outsideRange(long value) {
        assertThat(ActivityExtras.NONE.withBudgetVnd(value).errors("")).extracting(FieldErrorItem::code)
                .containsExactly("ITINERARY_BUDGET_OUT_OF_RANGE");
    }

    @Test
    void toString_hidesNote() {
        ActivityExtras extras = note("số phòng 1204");

        assertThat(extras.toString()).doesNotContain("1204");
        assertThat(new ActivityEdits.InActivity(null, null, "09:00", "10:00", null, null, extras).toString())
                .doesNotContain("1204");
    }
}
