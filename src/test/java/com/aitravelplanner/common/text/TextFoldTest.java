package com.aitravelplanner.common.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TextFoldTest {

    @Test
    void fold_stripsVietnameseDiacritics_lowercases_collapsesPunctuationAndSpaces() {
        assertThat(TextFold.fold("Đà Lạt")).isEqualTo("da lat");
        assertThat(TextFold.fold("  TP. Hồ   Chí Minh ")).isEqualTo("tp ho chi minh");
        assertThat(TextFold.fold("Phú Quốc")).isEqualTo("phu quoc");
        assertThat(TextFold.fold("Huế")).isEqualTo("hue");
        assertThat(TextFold.fold("Thừa Thiên–Huế")).isEqualTo("thua thien hue");
        assertThat(TextFold.fold(null)).isEmpty();
    }

    @Test
    void contains_matchesWithoutDiacritics_emptyQueryNeverMatches() {
        assertThat(TextFold.contains("Đà Lạt", "da la")).isTrue();
        assertThat(TextFold.contains("Đà Lạt", "ĐÀ LẠT")).isTrue();
        assertThat(TextFold.contains("Nha Trang", "da lat")).isFalse();
        assertThat(TextFold.contains("Đà Lạt", "  ")).isFalse();
        assertThat(TextFold.contains(null, "da")).isFalse();
    }
}
