package com.aitravelplanner.account.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-067 TC-11 — chuẩn hoá tên hiển thị (FR-T067-1, FR-T067-2). */
class DisplayNamesTest {

    @Test
    void normalize_stripsAndKeepsOneToFiftyCharacters() {
        assertThat(DisplayNames.normalize("  a  ")).isEqualTo("a");
        assertThat(DisplayNames.normalize("An Nguyễn")).isEqualTo("An Nguyễn");
        assertThat(DisplayNames.normalize(null)).isNull();
        assertThat(DisplayNames.normalize("")).isNull();
        assertThat(DisplayNames.normalize("   ")).isNull();
        assertThat(DisplayNames.normalize("x".repeat(50))).isEqualTo("x".repeat(50));
        assertThat(DisplayNames.normalize("x".repeat(51))).isNull();
        // Emoji ngoài BMP tính một ký tự như varchar(50) của Postgres
        assertThat(DisplayNames.normalize("😀".repeat(50))).isEqualTo("😀".repeat(50));
        assertThat(DisplayNames.normalize("😀".repeat(51))).isNull();
    }

    @Test
    void fromClaim_stripsAndCutsToFiftyCharacters() {
        assertThat(DisplayNames.fromClaim("  Google New ")).isEqualTo("Google New");
        assertThat(DisplayNames.fromClaim("y".repeat(60))).isEqualTo("y".repeat(50));
        assertThat(DisplayNames.fromClaim("😀".repeat(60))).isEqualTo("😀".repeat(50));
        assertThat(DisplayNames.fromClaim("x".repeat(49) + " " + "z")).isEqualTo("x".repeat(49));
        assertThat(DisplayNames.fromClaim(null)).isNull();
        assertThat(DisplayNames.fromClaim("  ")).isNull();
    }
}
