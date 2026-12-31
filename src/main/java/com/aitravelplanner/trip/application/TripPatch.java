package com.aitravelplanner.trip.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.trip.domain.Trip;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Body {@code PATCH /trip/trips/{tripId}} đã đọc ({@code trip-api.md} §2.5, merge-patch): {@code version} + các
 * field của {@code TripInput} có mặt trong request. Field vắng = giữ; có mặt với {@code null} = xoá (field tuỳ chọn)
 * hoặc thiếu (field bắt buộc — bộ kiểm báo {@code TRIP_FIELD_REQUIRED}).
 */
public record TripPatch(int version, Field<List<String>> destinationIds, Field<String> startDate,
                        Field<String> endDate, Field<Long> budgetVnd, Field<String> departureTime,
                        Field<String> returnTime, Field<Integer> travelerCount, Field<List<String>> interests,
                        Field<String> preferredTransport, Field<String> intercityTransport,
                        Field<Long> spendingBudgetVnd) {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    /** Một field của request: {@code present = false} ⇒ vắng; {@code present = true} ⇒ có, {@code value} có thể null. */
    public record Field<T>(boolean present, T value) {

        private static final Field<?> ABSENT = new Field<>(false, null);

        @SuppressWarnings("unchecked")
        public static <T> Field<T> absent() {
            return (Field<T>) ABSENT;
        }

        public static <T> Field<T> of(T value) {
            return new Field<>(true, value);
        }

        T or(T current) {
            return present ? value : current;
        }

        @Override
        public String toString() {
            return present ? "Field[present]" : "Field[absent]";
        }
    }

    /** ⏳ CQ-TR-03: {@code TRIP_START_DATE_IN_PAST} chỉ kiểm khi request có {@code startDate}. */
    public boolean checksStartDate() {
        return startDate.present();
    }

    /** Chuyến đi sau khi sửa ở dạng thô của request, để chạy cùng {@link TripValidator} với {@code POST}. */
    public TripValidator.Input mergeInto(Trip current) {
        return new TripValidator.Input(
                destinationIds.or(current.destinations().stream().map(s -> s.destinationId().toString()).toList()),
                startDate.or(current.startDate().toString()),
                endDate.or(current.endDate().toString()),
                budgetVnd.or(current.budgetVnd()),
                departureTime.or(time(current.departureTime())),
                returnTime.or(time(current.returnTime())),
                travelerCount.or(current.travelerCount()),
                interests.or(current.interests() == null ? null
                        : current.interests().stream().map(Interest::value).toList()),
                preferredTransport.or(current.preferredTransport() == null ? null
                        : current.preferredTransport().value()),
                intercityTransport.or(current.intercityTransport() == null ? null
                        : current.intercityTransport().value()));
    }

    private static String time(LocalTime t) {
        return t == null ? null : t.format(HH_MM);
    }

    @Override
    public String toString() {
        return "TripPatch[version=" + version + "]";
    }
}
