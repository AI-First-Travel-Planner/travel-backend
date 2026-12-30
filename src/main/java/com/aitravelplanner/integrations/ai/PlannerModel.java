package com.aitravelplanner.integrations.ai;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Cửa duy nhất tới nhà cung cấp AI sinh phương án (FR-AI-01, rule 03 luật 1). Schema vào/ra theo TASK-011 §5.1, §5.2
 * (FR-AI-02): AI chỉ chọn ID địa điểm theo ngày → buổi; giờ, hợp lệ, chi phí, xếp hạng do code tính.
 */
public interface PlannerModel {

    /**
     * @throws PlannerModelException khi lỗi gọi dịch vụ (mạng, 5xx, quá giờ)
     */
    PlannerResponse plan(PlannerRequest request);

    /** Mã mô hình đã ghim, lưu vào bản ghi chạy AI (AC-AI-01.3, TASK-037). */
    default String modelId() {
        return "unknown";
    }

    /** Version prompt đang dùng (AC-AI-04.1, TASK-037). */
    default String promptVersion() {
        return "unknown";
    }

    /**
     * Yêu cầu gửi AI — chỉ cột "Gửi" của {@code itinerary-api.md} §3.11. Không có email, mã tài khoản, mã danh tính,
     * tuổi, phong cách, id chuyến đi.
     *
     * @param previousOptions id địa điểm từng phương án của lần gọi trước trong cùng job, chỉ gồm id có trong
     *                        {@code candidates}; rỗng ở lần gọi đầu (TASK-041 FR-T041-3)
     */
    record PlannerRequest(List<Destination> destinations, LocalDate startDate, LocalDate endDate, int calendarDays,
                          List<Day> days, long budgetVnd, int travelerCount, List<Interest> interests,
                          boolean usePopularPlaces, TransportMode transportMode, List<Candidate> candidates,
                          List<Retained> retained, List<List<UUID>> previousOptions) {

        public PlannerRequest {
            destinations = List.copyOf(destinations);
            days = List.copyOf(days);
            interests = List.copyOf(interests);
            candidates = List.copyOf(candidates);
            retained = retained == null ? List.of() : List.copyOf(retained);
            previousOptions = previousOptions == null ? List.of()
                    : previousOptions.stream().map(List::copyOf).toList();
        }

        /** Lần gọi đầu ({@code previousOptions = []}). */
        public PlannerRequest(List<Destination> destinations, LocalDate startDate, LocalDate endDate,
                              int calendarDays, List<Day> days, long budgetVnd, int travelerCount,
                              List<Interest> interests, boolean usePopularPlaces, TransportMode transportMode,
                              List<Candidate> candidates, List<Retained> retained) {
            this(destinations, startDate, endDate, calendarDays, days, budgetVnd, travelerCount, interests,
                    usePopularPlaces, transportMode, candidates, retained, List.of());
        }

        /** Không có hoạt động giữ lại ({@code retained = []}). */
        public PlannerRequest(List<Destination> destinations, LocalDate startDate, LocalDate endDate,
                              int calendarDays, List<Day> days, long budgetVnd, int travelerCount,
                              List<Interest> interests, boolean usePopularPlaces, TransportMode transportMode,
                              List<Candidate> candidates) {
            this(destinations, startDate, endDate, calendarDays, days, budgetVnd, travelerCount, interests,
                    usePopularPlaces, transportMode, candidates, List.of());
        }

        /** Cùng yêu cầu, kèm bộ địa điểm của lần gọi trước. */
        public PlannerRequest withPreviousOptions(List<List<UUID>> previousOptions) {
            return new PlannerRequest(destinations, startDate, endDate, calendarDays, days, budgetVnd, travelerCount,
                    interests, usePopularPlaces, transportMode, candidates, retained, previousOptions);
        }
    }

    /**
     * Hoạt động người dùng đã ghim hoặc sửa tay khi tạo lại (TASK-024 FR-T024-1; §3.11 "hoạt động cố định/sửa tay
     * khi tạo lại"). Chỉ ngày, địa điểm, giờ — không cờ, không id hoạt động hay lịch trình. Nơi người dùng tự thêm chỉ gửi
     * khoảng giờ và nhãn chung, xem {@link #custom} (TASK-179 §5).
     *
     * @param dayIndex ngày theo cách chia ngày hiện tại, khớp {@link Day#dayIndex()}
     * @param placeId   {@code null} với nơi tự thêm
     * @param startTime giờ địa phương, gửi dạng {@code HH:mm} (TASK-024 §5)
     * @param label     chỉ có, và chỉ gửi, với nơi tự thêm
     */
    record Retained(int dayIndex, LocalDate date, UUID placeId,
                    @JsonFormat(pattern = "HH:mm") LocalTime startTime,
                    @JsonFormat(pattern = "HH:mm") LocalTime endTime,
                    @JsonInclude(JsonInclude.Include.NON_NULL) String label) {

        static final String CUSTOM_LABEL = "Nơi tự thêm";

        /** Nơi có sẵn. */
        public Retained(int dayIndex, LocalDate date, UUID placeId, LocalTime startTime, LocalTime endTime) {
            this(dayIndex, date, placeId, startTime, endTime, null);
        }

        /** Nơi người dùng tự thêm: AI không được biết id, tên, địa chỉ, toạ độ (AC-AI-02.8). */
        public static Retained custom(int dayIndex, LocalDate date, LocalTime startTime, LocalTime endTime) {
            return new Retained(dayIndex, date, null, startTime, endTime, CUSTOM_LABEL);
        }
    }

    record Destination(UUID destinationId, String name, int order) {
    }

    /**
     * Khung giờ của ngày; {@code windowStart = windowEnd = null} khi ngày không có giờ để xếp.
     *
     * @param targetPlaces số địa điểm cần chọn của ngày (TASK-139 FR-T139-1)
     */
    record Day(int dayIndex, LocalDate date, UUID destinationId, LocalTime windowStart, LocalTime windowEnd,
               TargetPlaces targetPlaces) {
    }

    /**
     * Số địa điểm cần chọn cho phương án 1, 2, 3 = trần của nhịp dày, vừa, thưa trừ nơi giữ lại của ngày, không âm. Có tên
     * phương án vì AI đọc mảng ba số thành số của ngày 1, 2, 3.
     */
    record TargetPlaces(int option1, int option2, int option3) {

        /** @param places ba số theo thứ tự phương án */
        public static TargetPlaces of(List<Integer> places) {
            if (places.size() != 3) {
                throw new IllegalArgumentException("target places need 3 options");
            }
            return new TargetPlaces(places.get(0), places.get(1), places.get(2));
        }

        public List<Integer> toList() {
            return List.of(option1, option2, option3);
        }
    }

    /**
     * Một địa điểm ứng viên. Thiếu dữ liệu ⇒ {@code null}, không thay bằng 0.
     *
     * @param openingHours giờ mở cửa theo tuần, {@code null} khi chưa biết
     */
    record Candidate(UUID id, UUID destinationId, String name, PlaceType type, List<Interest> interestTags,
                     List<Place.DayHours> openingHours, Integer visitDurationMinutes, Long priceVnd) {
    }

    /** Đầu ra AI (§5.2). Field lạ — kể cả cờ hợp lệ AI tự báo — bị bỏ qua. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record PlannerResponse(List<OptionChoice> options) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record OptionChoice(List<DayChoice> days) {
    }

    /**
     * Thứ tự trong ngày = sáng → chiều → tối, giữ thứ tự trong từng buổi.
     *
     * @param extra địa điểm dự phòng để lấp khoảng trống giữa ngày, theo độ ưu tiên (TASK-042 FR-T042-1); thiếu,
     *              {@code null} hoặc sai kiểu ⇒ rỗng, không phải sai schema
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record DayChoice(int dayIndex, List<UUID> morning, List<UUID> afternoon, List<UUID> evening,
                     @JsonDeserialize(using = ExtraDeserializer.class) List<UUID> extra) {

        public DayChoice {
            extra = extra == null ? List.of() : extra;
        }

        /** Không có địa điểm dự phòng. */
        public DayChoice(int dayIndex, List<UUID> morning, List<UUID> afternoon, List<UUID> evening) {
            this(dayIndex, morning, afternoon, evening, List.of());
        }
    }

    /** Đọc {@code extra} không làm hỏng cả phản hồi: không phải mảng ⇒ rỗng, phần tử không phải chuỗi ⇒ {@code null}. */
    class ExtraDeserializer extends JsonDeserializer<List<UUID>> {

        @Override
        public List<UUID> deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            List<UUID> out = new ArrayList<>();
            if (!parser.hasToken(JsonToken.START_ARRAY)) {
                parser.skipChildren();
                return out;
            }
            while (parser.nextToken() != JsonToken.END_ARRAY) {
                if (parser.hasToken(JsonToken.VALUE_STRING)) {
                    out.add(context.readValue(parser, UUID.class));
                } else {
                    parser.skipChildren();
                    out.add(null);
                }
            }
            return out;
        }
    }

    class PlannerModelException extends RuntimeException {

        private final boolean retryable;

        public PlannerModelException(String message) {
            this(message, true);
        }

        /** @param retryable {@code false} khi gọi lại cùng yêu cầu chắc chắn vô ích (4xx, bị chặn nội dung) */
        public PlannerModelException(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }

        public PlannerModelException(String message, Throwable cause) {
            super(message, cause);
            this.retryable = true;
        }

        public boolean isRetryable() {
            return retryable;
        }
    }
}
