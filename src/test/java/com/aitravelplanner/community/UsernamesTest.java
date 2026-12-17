package com.aitravelplanner.community;

import com.aitravelplanner.community.domain.Usernames;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-046 · FR-T046-2, FR-T046-4 — chuẩn hoá và kiểm định dạng tên người dùng. */
class UsernamesTest {

    @ParameterizedTest
    @CsvSource({
            "Binh_Ng, binh_ng",
            "MOCK_USER_2, mock_user_2",
            "abc, abc",
    })
    void normalize_lowercases(String input, String expected) {
        assertThat(Usernames.normalize(input)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "binh_ng", "a_1", "abcdefghijabcdefghijabcdefghij", "___"})
    void valid(String username) {
        assertThat(Usernames.isValid(username)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ab", "abcdefghijabcdefghijabcdefghijk", "bình", "a-b", "a b", "a.b", "Abc", "\u212Aate"})
    void invalid(String username) {
        assertThat(Usernames.isValid(username)).isFalse();
        if (!username.isEmpty() && !"Abc".equals(username)) {
            assertThat(Usernames.isValid(Usernames.normalize(username))).isFalse();
        }
    }

    @org.junit.jupiter.api.Test
    void normalizeNull_isNull() {
        assertThat(Usernames.normalize(null)).isNull();
        assertThat(Usernames.isValid(null)).isFalse();
    }
}
