package com.aitravelplanner.assistant.application;

import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/** Giờ mở cửa dạng chữ ngắn cho AI: {@code T2-T6 08:00-17:00; T7 đóng}. Chưa biết ⇒ {@code null}. */
final class OpeningHoursText {

    private static final List<String> DAYS = List.of("T2", "T3", "T4", "T5", "T6", "T7", "CN");

    private OpeningHoursText() {
    }

    static String of(Place.OpeningHours hours) {
        if (hours == null || hours.status() != DataStatus.KNOWN || hours.weekly() == null) {
            return null;
        }
        List<Place.DayHours> days = hours.weekly().stream().sorted(Comparator.comparing(Place.DayHours::dayOfWeek))
                .toList();
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < days.size(); ) {
            int j = i;
            while (j + 1 < days.size() && days.get(j + 1).dayOfWeek() == days.get(j).dayOfWeek() + 1
                    && text(days.get(j + 1)).equals(text(days.get(i)))) {
                j++;
            }
            String from = DAYS.get(days.get(i).dayOfWeek() - 1);
            parts.add((i == j ? from : from + "-" + DAYS.get(days.get(j).dayOfWeek() - 1)) + " " + text(days.get(i)));
            i = j + 1;
        }
        return parts.isEmpty() ? null : String.join("; ", parts);
    }

    private static String text(Place.DayHours day) {
        return day.closed() || day.periods() == null || day.periods().isEmpty() ? "đóng" : day.periods().stream()
                .map(p -> p.open() + "-" + p.close()).collect(Collectors.joining(", "));
    }
}
