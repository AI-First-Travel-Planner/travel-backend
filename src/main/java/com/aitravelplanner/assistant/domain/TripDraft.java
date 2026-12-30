package com.aitravelplanner.assistant.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Thông tin chuyến gom dần qua cuộc hỏi chung (TASK-205 §6) — hàm thuần. AI chỉ đọc ra điều người dùng nói; ở đây quyết
 * giá trị nào nhận, còn thiếu gì và hỏi câu nào. Giới hạn theo {@code trip-api.md} §3.2.
 *
 * @param isActive {@code false} ⇒ người dùng đã bỏ ý định; coi như chưa có bản nháp
 * @param dayCount số ngày đã nói khi chưa biết ngày đi; đủ hai ngày thì bằng số ngày lịch
 */
public record TripDraft(@JsonProperty("isActive") boolean isActive, List<Stop> destinations, LocalDate startDate, LocalDate endDate,
                        Integer dayCount, Long budgetVnd, @JsonFormat(pattern = "HH:mm") LocalTime departureTime,
                        @JsonFormat(pattern = "HH:mm") LocalTime returnTime, Integer travelerCount,
                        List<Interest> interests, TransportMode preferredTransport,
                        TransportMode intercityTransport) {

    public static final TripDraft EMPTY = new TripDraft(true, List.of(), null, null, null, null, null, null, null,
            List.of(), null, null);
    static final int MAX_DESTINATIONS = 5;
    static final int MAX_DAYS = 14;
    static final int MAX_TRAVELERS = 20;
    private static final Set<TransportMode> INTERCITY = Set.of(TransportMode.PLANE, TransportMode.TRAIN,
            TransportMode.COACH, TransportMode.PRIVATE_CAR);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter FULL = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public record Stop(UUID id, String name) {
    }

    /** Trường bắt buộc của {@code TripInput}, theo thứ tự hỏi. */
    public enum Missing {
        DESTINATIONS("destinations"), START_DATE("startDate"), END_DATE("endDate"), BUDGET("budgetVnd");

        private final String value;

        Missing(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    /** Điều người dùng vừa nói nhưng không dùng được. */
    public enum Problem { UNKNOWN_DESTINATION, TOO_MANY_DESTINATIONS, PAST_DATE, END_BEFORE_START, TOO_MANY_DAYS,
        TOO_FEW_DAYS }

    /** Điều nói trong một câu; không nói ⇒ {@code null} hoặc rỗng. */
    public record Said(List<Stop> destinations, boolean unknownDestination, LocalDate startDate, LocalDate endDate,
                       Integer dayCount, Long budgetVnd, LocalTime departureTime, LocalTime returnTime,
                       Integer travelerCount, List<Interest> interests, TransportMode preferredTransport,
                       TransportMode intercityTransport) {
    }

    public record Merged(TripDraft draft, Optional<Problem> problem) {
    }

    /** Ghép điều mới nói vào bản nháp. Giá trị không dùng được bị bỏ và giữ giá trị cũ, trừ khi ngày cũ cũng sai. */
    public Merged merge(Said said, LocalDate today) {
        Problem problem = said.unknownDestination() ? Problem.UNKNOWN_DESTINATION : null;
        List<Stop> stops = destinations;
        if (!said.destinations().isEmpty()) {
            List<Stop> distinct = List.copyOf(new LinkedHashSet<>(said.destinations()));
            if (distinct.size() > MAX_DESTINATIONS) {
                problem = Problem.TOO_MANY_DESTINATIONS;
            } else {
                stops = distinct;
            }
        }

        LocalDate start = said.startDate() == null ? startDate : said.startDate();
        LocalDate end = said.endDate();
        Integer days = said.dayCount() != null && said.dayCount() > 0 ? said.dayCount() : dayCount;
        if (end == null) {
            boolean moved = said.startDate() != null || said.dayCount() != null;
            end = start != null && days != null ? start.plusDays(days - 1L)
                    : moved && endDate != null && start != null && endDate.isBefore(start) ? null : endDate;
        } else if (said.startDate() == null && (start == null || said.dayCount() != null) && days != null) {
            start = end.minusDays(days - 1L);
        }
        Problem dates = dateProblem(start, end, days, today);
        if (dates != null) {
            problem = dates;
            // Ngày vừa nói sai thì hỏi lại, không giữ ngày cũ: người dùng đang muốn đổi nó
            start = dates == Problem.TOO_MANY_DAYS ? start : null;
            end = null;
            days = dates == Problem.TOO_MANY_DAYS || dates == Problem.END_BEFORE_START ? null : days;
        }
        if (start != null && end != null) {
            days = days(start, end);
        }
        if (problem == null && days != null && stops.size() > days) {
            problem = Problem.TOO_FEW_DAYS;
            end = null;
            days = null;
        }

        Set<Interest> likes = new LinkedHashSet<>(interests);
        likes.addAll(said.interests());
        Integer people = said.travelerCount() != null && said.travelerCount() >= 1
                && said.travelerCount() <= MAX_TRAVELERS ? said.travelerCount() : travelerCount;
        TransportMode far = said.intercityTransport() != null && INTERCITY.contains(said.intercityTransport())
                ? said.intercityTransport() : intercityTransport;
        return new Merged(new TripDraft(true, stops, start, end, days,
                said.budgetVnd() != null && said.budgetVnd() > 0 ? said.budgetVnd() : budgetVnd,
                said.departureTime() == null ? departureTime : said.departureTime(),
                said.returnTime() == null ? returnTime : said.returnTime(), people, List.copyOf(likes),
                said.preferredTransport() == null ? preferredTransport : said.preferredTransport(), far),
                Optional.ofNullable(problem));
    }

    private static Problem dateProblem(LocalDate start, LocalDate end, Integer days, LocalDate today) {
        if (start != null && start.isBefore(today) || end != null && end.isBefore(today)) {
            return Problem.PAST_DATE;
        }
        if (start != null && end != null && end.isBefore(start)) {
            return Problem.END_BEFORE_START;
        }
        return days != null && days > MAX_DAYS && end == null || start != null && end != null
                && days(start, end) > MAX_DAYS ? Problem.TOO_MANY_DAYS : null;
    }

    private static int days(LocalDate start, LocalDate end) {
        return (int) ChronoUnit.DAYS.between(start, end) + 1;
    }

    public List<Missing> missing() {
        List<Missing> out = new ArrayList<>();
        if (destinations.isEmpty()) {
            out.add(Missing.DESTINATIONS);
        }
        if (startDate == null) {
            out.add(Missing.START_DATE);
        }
        if (endDate == null) {
            out.add(Missing.END_DATE);
        }
        if (budgetVnd == null) {
            out.add(Missing.BUDGET);
        }
        return List.copyOf(out);
    }

    @JsonIgnore
    public boolean isReady() {
        return missing().isEmpty();
    }

    /**
     * Câu kết của trả lời: báo điều không dùng được, hoặc hỏi đúng một điều còn thiếu, hoặc tóm tắt khi đã đủ.
     *
     * @param supported tên các điểm đến lên lịch được
     */
    public String nextLine(Optional<Problem> problem, List<String> supported) {
        if (problem.isPresent()) {
            return switch (problem.get()) {
                case UNKNOWN_DESTINATION -> "Mình chưa lên lịch được ở nơi đó. Bạn chọn giúp mình một trong các nơi này "
                        + "nhé: " + String.join(", ", supported) + ".";
                case TOO_MANY_DESTINATIONS -> "Một chuyến mình xếp được tối đa " + MAX_DESTINATIONS
                        + " điểm đến. Bạn muốn giữ lại những nơi nào?";
                case PAST_DATE -> "Ngày đó đã qua rồi. Bạn chọn ngày khác giúp mình nhé, bạn định đi ngày nào?";
                case END_BEFORE_START -> "Ngày về đang trước ngày đi. Bạn định đi từ ngày nào tới ngày nào?";
                case TOO_MANY_DAYS -> "Mình lên lịch được tối đa " + MAX_DAYS + " ngày. Bạn định đi mấy ngày?";
                case TOO_FEW_DAYS -> "Mỗi điểm đến cần ít nhất một ngày. Bạn định đi mấy ngày?";
            };
        }
        if (isReady()) {
            return "Mình gom đủ rồi: " + destinations.stream().map(Stop::name).collect(Collectors.joining(", "))
                    + ", " + startDate.format(startDate.getYear() == endDate.getYear() ? SHORT : FULL) + " đến "
                    + endDate.format(FULL) + ", ngân sách " + String.format(Locale.GERMANY, "%,d", budgetVnd)
                    + "đ. Bạn xem lại ở màn \"Lên lịch với AI\" rồi bấm tạo nhé.";
        }
        return switch (missing().get(0)) {
            case DESTINATIONS -> "Bạn muốn đi đâu?";
            case START_DATE -> dayCount == null ? "Bạn định đi từ ngày nào tới ngày nào?"
                    : "Bạn định đi " + dayCount + " ngày từ ngày nào?";
            case END_DATE -> "Bạn định đi mấy ngày?";
            case BUDGET -> "Ngân sách cả chuyến khoảng bao nhiêu?";
        };
    }
}
