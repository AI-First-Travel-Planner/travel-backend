package com.aitravelplanner.trip.application;

import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.common.time.ClockConfig;
import com.aitravelplanner.trip.domain.Trip;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Bộ kiểm {@code TripInput} ({@code trip-api.md} §2.2, §3.2) — hàm thuần, không I/O (rule 03 luật 2).
 * Trả mọi lỗi trường cùng lúc theo thứ tự field của contract. Danh mục điểm đến và đồng hồ được truyền vào.
 * Dùng lại cho {@code PATCH} trên chuyến đi sau khi sửa (TASK-007).
 */
public final class TripValidator {

    static final int MIN_DESTINATIONS = 1;
    static final int MAX_DESTINATIONS = 5;
    static final int MAX_CALENDAR_DAYS = 14;
    static final int MIN_TRAVELERS = 1;
    static final int MAX_TRAVELERS = 20;
    /** Phương tiện liên tỉnh (BRULE-ATP-32, trip-api.md v0.2 §3.2). */
    static final Set<TransportMode> INTERCITY_TRANSPORT =
            Set.of(TransportMode.PLANE, TransportMode.TRAIN, TransportMode.COACH, TransportMode.PRIVATE_CAR);

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);

    /** Request ở dạng thô (chuỗi) để báo lỗi định dạng/enum tại đúng trường thay vì {@code 400}. */
    public record Input(List<String> destinationIds, String startDate, String endDate, Long budgetVnd,
                        String departureTime, String returnTime, Integer travelerCount, List<String> interests,
                        String preferredTransport, String intercityTransport) {

        /** Chưa có phương tiện liên tỉnh (trước TASK-035). */
        public Input(List<String> destinationIds, String startDate, String endDate, Long budgetVnd,
                     String departureTime, String returnTime, Integer travelerCount, List<String> interests,
                     String preferredTransport) {
            this(destinationIds, startDate, endDate, budgetVnd, departureTime, returnTime, travelerCount, interests,
                    preferredTransport, null);
        }

        @Override
        public String toString() {
            return "TripValidator.Input[]";
        }
    }

    public sealed interface Result permits Valid, Invalid {
    }

    public record Valid(Trip.Draft draft) implements Result {
    }

    public record Invalid(List<FieldErrorItem> fieldErrors) implements Result {
    }

    private TripValidator() {
    }

    /** {@code POST}: luôn kiểm ngày đi không trước hôm nay. */
    public static Result validate(Input in, Set<UUID> supportedDestinationIds, Clock clock) {
        return validate(in, supportedDestinationIds, clock, true);
    }

    /**
     * @param checkStartNotPast {@code false} ⇒ bỏ luật {@code TRIP_START_DATE_IN_PAST}, mọi luật khác giữ nguyên —
     *                          {@code PATCH} không có {@code startDate} trong request (⏳ CQ-TR-03)
     */
    public static Result validate(Input in, Set<UUID> supportedDestinationIds, Clock clock,
                                  boolean checkStartNotPast) {
        LocalDate today = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE));

        List<FieldErrorItem> destinationErrors = new ArrayList<>();
        List<UUID> destinations = parseDestinations(in.destinationIds(), supportedDestinationIds, destinationErrors);

        List<FieldErrorItem> startErrors = new ArrayList<>();
        LocalDate start = parseRequiredDate("startDate", in.startDate(), startErrors);
        if (checkStartNotPast && start != null && start.isBefore(today)) {
            startErrors.add(error("startDate", ErrorCode.TRIP_START_DATE_IN_PAST));
        }

        List<FieldErrorItem> endErrors = new ArrayList<>();
        LocalDate end = parseRequiredDate("endDate", in.endDate(), endErrors);
        Integer calendarDays = null;
        if (start != null && end != null) {
            if (end.isBefore(start)) {
                endErrors.add(error("endDate", ErrorCode.TRIP_END_BEFORE_START));
            } else if (Trip.calendarDays(start, end) > MAX_CALENDAR_DAYS) {
                endErrors.add(error("endDate", ErrorCode.TRIP_TOO_MANY_DAYS));
            } else {
                calendarDays = Trip.calendarDays(start, end);
            }
        }

        // Số điểm đến > số ngày lịch (AC-F10.8): so số phần tử GỬI LÊN (TASK-005 §6), kể cả khi có phần tử lỗi;
        // chỉ bỏ qua khi số phần tử ngoài 1–5 (đã báo COUNT_INVALID) hoặc khoảng ngày chưa hợp lệ.
        List<String> submitted = in.destinationIds();
        if (submitted != null && submitted.size() >= MIN_DESTINATIONS && submitted.size() <= MAX_DESTINATIONS
                && calendarDays != null && submitted.size() > calendarDays) {
            destinationErrors.add(error("destinationIds", ErrorCode.TRIP_DESTINATIONS_EXCEED_DAYS));
        }

        List<FieldErrorItem> errors = new ArrayList<>(destinationErrors);
        errors.addAll(startErrors);
        errors.addAll(endErrors);

        Long budget = in.budgetVnd();
        if (budget == null) {
            errors.add(error("budgetVnd", ErrorCode.TRIP_FIELD_REQUIRED));
        } else if (budget <= 0) {
            errors.add(error("budgetVnd", ErrorCode.TRIP_BUDGET_NOT_POSITIVE));
        }

        // ⏳ CQ-TR-06: giờ về trước giờ đi không bị chặn (contract chưa có mã lỗi).
        LocalTime departure = parseOptionalTime("departureTime", in.departureTime(), errors);
        LocalTime ret = parseOptionalTime("returnTime", in.returnTime(), errors);

        Integer travelers = in.travelerCount();
        if (travelers != null && (travelers < MIN_TRAVELERS || travelers > MAX_TRAVELERS)) {
            errors.add(error("travelerCount", ErrorCode.TRIP_TRAVELER_COUNT_OUT_OF_RANGE));
        }

        List<Interest> interests = parseInterests(in.interests(), errors);

        TransportMode transport = null;
        if (in.preferredTransport() != null) {
            Optional<TransportMode> parsed = TransportMode.parse(in.preferredTransport());
            if (parsed.isEmpty()) {
                errors.add(error("preferredTransport", ErrorCode.TRIP_ENUM_INVALID));
            } else {
                transport = parsed.get();
            }
        }

        TransportMode intercity = null;
        if (in.intercityTransport() != null) {
            Optional<TransportMode> parsed = TransportMode.parse(in.intercityTransport())
                    .filter(INTERCITY_TRANSPORT::contains);
            if (parsed.isEmpty()) {
                errors.add(error("intercityTransport", ErrorCode.TRIP_ENUM_INVALID));
            } else {
                intercity = parsed.get();
            }
        }

        if (!errors.isEmpty()) {
            return new Invalid(List.copyOf(errors));
        }
        return new Valid(new Trip.Draft(destinations, start, end, budget, departure, ret, travelers, interests,
                transport, intercity));
    }

    /**
     * {@code null} ⇒ REQUIRED. Số phần tử ngoài 1–5 ⇒ COUNT_INVALID. Từng phần tử: không phải UUID ⇒ FORMAT_INVALID,
     * ngoài danh mục ⇒ NOT_SUPPORTED, trùng phần tử trước ⇒ DUPLICATED (⏳ CQ-TR-01).
     *
     * @return danh sách đã parse khi không có lỗi nào ở trường này, ngược lại {@code null}
     */
    private static List<UUID> parseDestinations(List<String> raw, Set<UUID> supported, List<FieldErrorItem> errors) {
        if (raw == null) {
            errors.add(error("destinationIds", ErrorCode.TRIP_FIELD_REQUIRED));
            return null;
        }
        int before = errors.size();
        if (raw.size() < MIN_DESTINATIONS || raw.size() > MAX_DESTINATIONS) {
            errors.add(error("destinationIds", ErrorCode.TRIP_DESTINATION_COUNT_INVALID));
        }
        List<UUID> parsed = new ArrayList<>(raw.size());
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < raw.size(); i++) {
            String field = "destinationIds[" + i + "]";
            UUID id = parseUuid(raw.get(i));
            if (id == null) {
                errors.add(error(field, ErrorCode.TRIP_FIELD_FORMAT_INVALID));
            } else if (!seen.add(id)) {
                errors.add(error(field, ErrorCode.TRIP_DESTINATION_DUPLICATED));
            } else if (!supported.contains(id)) {
                errors.add(error(field, ErrorCode.TRIP_DESTINATION_NOT_SUPPORTED));
            } else {
                parsed.add(id);
            }
        }
        return errors.size() == before ? List.copyOf(parsed) : null;
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.length() != 36) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static LocalDate parseRequiredDate(String field, String value, List<FieldErrorItem> errors) {
        if (value == null) {
            errors.add(error(field, ErrorCode.TRIP_FIELD_REQUIRED));
            return null;
        }
        try {
            return LocalDate.parse(value, DATE);
        } catch (DateTimeParseException e) {
            errors.add(error(field, ErrorCode.TRIP_FIELD_FORMAT_INVALID));
            return null;
        }
    }

    private static LocalTime parseOptionalTime(String field, String value, List<FieldErrorItem> errors) {
        if (value == null) {
            return null;
        }
        try {
            return LocalTime.parse(value, TIME);
        } catch (DateTimeParseException e) {
            errors.add(error(field, ErrorCode.TRIP_FIELD_FORMAT_INVALID));
            return null;
        }
    }

    /** {@code null} ⇒ trống. {@code []} ⇒ INTERESTS_EMPTY. Phần tử lạ ⇒ ENUM_INVALID tại {@code interests[i]}. Trùng ⇒ bỏ. */
    private static List<Interest> parseInterests(List<String> raw, List<FieldErrorItem> errors) {
        if (raw == null) {
            return null;
        }
        if (raw.isEmpty()) {
            errors.add(error("interests", ErrorCode.TRIP_INTERESTS_EMPTY));
            return null;
        }
        Set<Interest> unique = new LinkedHashSet<>();
        boolean invalid = false;
        for (int i = 0; i < raw.size(); i++) {
            Optional<Interest> parsed = Interest.parse(raw.get(i));
            if (parsed.isEmpty()) {
                errors.add(error("interests[" + i + "]", ErrorCode.TRIP_ENUM_INVALID));
                invalid = true;
            } else {
                unique.add(parsed.get());
            }
        }
        // Chỉ có 8 giá trị Interest ⇒ sau khi bỏ trùng luôn trong 1–8.
        return invalid ? null : List.copyOf(unique);
    }

    private static FieldErrorItem error(String field, ErrorCode code) {
        return new FieldErrorItem(field, code.name(), code.messageVi());
    }
}
