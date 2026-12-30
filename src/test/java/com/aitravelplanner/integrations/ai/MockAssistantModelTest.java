package com.aitravelplanner.integrations.ai;

import com.aitravelplanner.integrations.ai.AssistantModel.Activity;
import com.aitravelplanner.integrations.ai.AssistantModel.Change;
import com.aitravelplanner.integrations.ai.AssistantModel.Day;
import com.aitravelplanner.integrations.ai.AssistantModel.PlaceInfo;
import com.aitravelplanner.integrations.ai.AssistantModel.Request;
import com.aitravelplanner.integrations.ai.AssistantModel.Trip;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** BUG-010: bản giả không chọn nơi tham quan đóng cửa đúng thứ của ngày được nhờ sửa. */
class MockAssistantModelTest {

    static final LocalDate MONDAY = LocalDate.of(2027, 1, 4);
    static final UUID CLOSED_MONDAY = UUID.fromString("00000000-0000-0000-0000-000000000006");
    static final UUID OPEN_EVERY_DAY = UUID.fromString("00000000-0000-0000-0000-000000000003");

    final MockAssistantModel model = new MockAssistantModel();

    @ParameterizedTest
    @ValueSource(strings = {"Đổi điểm đầu ngày 1", "Thêm ngày 1"})
    void dayOnMonday_skipsAttractionClosedOnMonday(String question) {
        List<Change> changes = model.reply(request(question, MONDAY)).changes();

        assertThat(changes).singleElement().extracting(Change::placeId).isEqualTo(OPEN_EVERY_DAY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Đổi điểm đầu ngày 1", "Thêm ngày 1"})
    void dayOnTuesday_keepsFirstUnusedAttraction(String question) {
        List<Change> changes = model.reply(request(question, MONDAY.plusDays(1))).changes();

        assertThat(changes).singleElement().extracting(Change::placeId).isEqualTo(CLOSED_MONDAY);
    }

    private static Request request(String question, LocalDate day1) {
        Activity a = new Activity(UUID.randomUUID(), "Nơi đang đi", LocalTime.of(9, 0), LocalTime.of(10, 0), false);
        Trip trip = new Trip(List.of("Đà Nẵng"), day1, day1, null, null, null,
                List.of(new Day(1, day1, "Đà Nẵng", List.of(a), null, null, List.of())), List.of());
        List<PlaceInfo> places = List.of(
                place(CLOSED_MONDAY, "Nơi đóng thứ Hai", "T2 đóng; T3-CN 08:00-17:00"),
                place(OPEN_EVERY_DAY, "Nơi mở mọi ngày", "T2-CN 08:00-17:00"));
        return new Request(day1.minusDays(10), LocalTime.of(9, 0), question, List.of(), trip, places);
    }

    private static PlaceInfo place(UUID id, String name, String hours) {
        return new PlaceInfo(id, name, "Đà Nẵng", "attraction", List.of(), List.of(), hours, 60, null, null, null);
    }
}
