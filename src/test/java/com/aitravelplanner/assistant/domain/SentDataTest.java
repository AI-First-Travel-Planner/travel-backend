package com.aitravelplanner.assistant.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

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

    /** Chuyến 4 ngày từ thứ Tư 23/12; hôm nay là ngày 1. */
    static final LocalDate D1 = LocalDate.of(2026, 12, 23);
    static final List<RelevantDays.Day> DAYS = List.of(
            new RelevantDays.Day(1, D1, List.of("Bảo tàng Đà Nẵng", "Cầu Rồng"), List.of("Nhà hàng Bếp Hên")),
            new RelevantDays.Day(2, D1.plusDays(1), List.of("Chợ Hàn"), List.of("Nhà hàng Bé Mặn")),
            new RelevantDays.Day(3, D1.plusDays(2), List.of("Bãi biển Mỹ Khê"), List.of()),
            new RelevantDays.Day(4, D1.plusDays(3), List.of(), List.of()));

    static String days(String question, String... earlier) {
        return RelevantDays.select(question, List.of(earlier), DAYS, D1).stream().sorted().map(String::valueOf)
                .collect(Collectors.joining(","));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Ngày 2 bắt đầu muộn hơn | 2", "ngay 2 di nhe hon | 2", "Dời cà phê từ ngày 1 sang ngày 3 | 1,3",
            "Ngày 1 và 3 đi nhẹ hơn | 1,3", "Ngày 2 đến ngày 4 muộn hơn | 2,3,4", "Ngày 1-3 muộn hơn | 1,2,3",
            "Ngày 24/12 đi muộn hơn | 2", "Ngày 25 tháng 12 đi muộn hơn | 3", "Ngày 26 đi nhẹ hơn | 4",
            "Sáng mai dậy muộn | 2", "Hôm nay còn đi đâu? | 1", "Ngày thứ Sáu đi nhẹ hơn | 3",
            "Ngày cuối về sớm | 4", "Cả chuyến đi nhẹ hơn | 1,2,3,4", "Mọi ngày bắt đầu muộn hơn | 1,2,3,4",
            "Dời bảo tàng sang ngày 2 | 1,2", "Bỏ Chợ Hàn đi | 2", "Đổi nhà hàng Bé Mặn sang quán khác | 2"})
    void daysNamedDirectlyOrByPlace(String text, String expected) {
        assertThat(days(text)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Đi nhẹ hơn chút", "Bắt đầu muộn hơn", "Có quán hải sản nào ngon?", "Ngày 9 đi nhẹ hơn",
            "Ngày cuối tuần đông không?", "Đi 2 ngày có mệt không?",
            "Đổi nhà hàng khác"})
    void unclear_nothingSent(String text) {
        assertThat(days(text)).isEmpty();
    }

    @Test
    void followUp_usesLatestNamedDay() {
        assertThat(days("Muộn hơn 15 phút nữa", "Cảm ơn", "Ngày 3 bắt đầu muộn hơn", "Ngày 1 đi nhẹ hơn")).isEqualTo("3");
        assertThat(days("Còn ngày 4?", "Ngày 3 bắt đầu muộn hơn")).isEqualTo("4");
    }

    @Test
    void questionAboutItinerary_recognized() {
        assertThat(RelevantDays.asksAboutItinerary("Lịch này có ổn không?")).isTrue();
        assertThat(RelevantDays.asksAboutItinerary("Lịch trình của mình dày quá không")).isTrue();
        assertThat(RelevantDays.asksAboutItinerary("Chuyến này có bị dày quá không?")).isTrue();
        assertThat(RelevantDays.asksAboutItinerary("Chuyến này nên ăn gì?")).isFalse();
        assertThat(RelevantDays.asksAboutItinerary("Lịch sử Đà Nẵng có gì hay?")).isFalse();
    }

    @Test
    void askToChangeDiningOrLodging_recognized() {
        for (String q : List.of("Đổi quán khác", "Đổi giúp mình nhà hàng khác", "Thêm một quán hải sản")) {
            assertThat(RelevantDays.asksToChangeDining(q)).as(q).isTrue();
        }
        for (String q : List.of("Đổi khách sạn", "đổi sang chỗ ở gần biển", "Chọn homestay khác đi")) {
            assertThat(RelevantDays.asksToChangeLodging(q)).as(q).isTrue();
        }
        for (String q : List.of("Có quán nào ngon?", "Khách sạn nào rẻ?", "Đổi điểm tham quan khác", "Thêm một nơi")) {
            assertThat(RelevantDays.asksToChangeDining(q) || RelevantDays.asksToChangeLodging(q)).as(q).isFalse();
        }
    }

    /** TASK-081 TC-02: bữa người dùng nêu; "tôi" bỏ dấu cũng là "toi" nên không lấy "tối" trần. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Đổi quán ăn trưa ngày 1|LUNCH",
            "Ngày 2 bữa trưa ăn gì khác đi|LUNCH",
            "Đổi quán ăn tối ngày 1|DINNER",
            "Bữa tối ngày 2 đổi quán khác|DINNER",
            "Đổi quán tối nay|DINNER",
            "Tìm quán cà phê khác cho ngày 2|CAFE",
            "Bỏ một quán cafe ngày 2|CAFE",
            "Đổi quán ăn trưa và tối ngày 1|LUNCH DINNER",
            "Đổi quán ăn ngày 1|",
            "Tôi muốn đổi quán ăn ngày 1|"})
    void task081_tc02_mealNamed(String question, String expected) {
        assertThat(RelevantDays.meals(question)).extracting(Enum::name).containsExactlyInAnyOrder(
                expected == null ? new String[0] : expected.split(" "));
    }

    @Test
    void task081_tc02_diningNamed() {
        assertThat(RelevantDays.namesAny("Đổi quán Nhà hàng Bé Mặn đi", List.of("Nhà hàng Bé Mặn"))).isTrue();
        assertThat(RelevantDays.namesAny("Đổi quán ăn ngày 1", List.of("Nhà hàng Bé Mặn", ""))).isFalse();
    }

    @Test
    void oneDayTrip_alwaysClear() {
        assertThat(RelevantDays.select("Đi nhẹ hơn", List.of(), DAYS.subList(0, 1), D1)).containsExactly(1);
    }
}
