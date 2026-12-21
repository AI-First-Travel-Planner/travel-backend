package com.aitravelplanner.assistant.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-074 TC-07b: chỉ gửi AI phần cần thiết, email và số điện thoại đã che. */
class SentDataTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Mail mình là an.nguyen+1@gmail.com nhé | Mail mình là [email] nhé",
            "Gọi 0912345678 giúp mình | Gọi [số điện thoại] giúp mình",
            "Số +84 912 345 678, hoặc 0912.345.678 | Số [số điện thoại], hoặc [số điện thoại]",
            "Ngân sách 5000000 cho 4 người, đi 24/12/2026 lúc 09:00 | Ngân sách 5000000 cho 4 người, đi 24/12/2026 lúc 09:00"})
    void masksEmailAndPhone_keepsOtherNumbers(String text, String expected) {
        assertThat(PersonalData.mask(text)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Ngày 2 bắt đầu muộn hơn", "ngay 2 di nhe hon", "Thêm bảo tàng vào ngày 2"})
    void oneNamedDay_onlyThatDay(String text) {
        assertThat(RelevantDays.select(text, Set.of(1, 2, 3, 4))).containsExactly(2);
    }

    @Test
    void twoNamedDays_bothSent() {
        assertThat(RelevantDays.select("Dời chợ từ ngày 1 sang ngày 3", Set.of(1, 2, 3, 4))).containsExactlyInAnyOrder(1, 3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Đi nhẹ hơn chút", "Dời bảo tàng sang ngày 2", "Ngày 1 đến ngày 4 bắt đầu muộn hơn",
            "Ngày 24/12 đi muộn hơn", "Ngày mai và ngày 2 đi nhẹ hơn", "Ngày 9 đi nhẹ hơn", "Mọi ngày trừ ngày 2",
            "Ngày 1-3 bắt đầu muộn hơn", "Ngày 2 tháng 1 đi muộn hơn"})
    void unclear_everyDaySent(String text) {
        assertThat(RelevantDays.select(text, Set.of(1, 2, 3, 4))).containsExactlyInAnyOrder(1, 2, 3, 4);
    }
}
