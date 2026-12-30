package com.aitravelplanner.integrations.ai;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * AI của Trợ lý La Cà ({@code assistant-api.md}, TASK-073): hiểu câu, viết câu trả lời, đề xuất thao tác. Mọi quyết định
 * hợp lệ nằm ở module {@code assistant} (rule 07). Chỉ gọi một lần; thử lại do bên gọi quyết.
 */
public interface AssistantModel {

    Reply reply(Request request);

    /**
     * Dữ liệu gửi AI ({@code assistant-api.md} §3.6): không có email, tên, mã tài khoản, ngân sách.
     *
     * @param today   ngày hôm nay theo giờ địa phương
     * @param history tin cũ hơn câu đang hỏi, cũ trước
     * @param trip    {@code null} khi hỏi chung
     * @param places  địa điểm duy nhất được chọn
     * @param draft   chỉ khi hỏi chung: thông tin chuyến đã gom và các điểm đến lên lịch được (TASK-205)
     */
    record Request(LocalDate today, LocalTime now, String question, List<Turn> history, Trip trip,
                   List<PlaceInfo> places, Draft draft) {

        public Request(LocalDate today, LocalTime now, String question, List<Turn> history, Trip trip,
                       List<PlaceInfo> places) {
            this(today, now, question, history, trip, places, null);
        }

        /** Có chữ người dùng gõ: không đưa vào log. */
        @Override
        public String toString() {
            return "AssistantModel.Request[]";
        }
    }

    /** @param known điều đã biết; {@code null} khi chưa bắt đầu gom */
    record Draft(List<String> supportedDestinations, Plan known) {
    }

    /** Người dùng có đang nhờ lên lịch không ({@code CANCEL}: đã đổi ý). */
    enum Intent { NONE, PLAN, CANCEL }

    /**
     * Thông tin chuyến đọc được từ câu vừa gửi; không nói ⇒ {@code null} hoặc rỗng. Chưa kiểm.
     *
     * @param destinations        tên trong {@link Draft#supportedDestinations()}
     * @param unknownDestination  người dùng nêu nơi không có trong danh sách đó
     */
    record Plan(Intent intent, List<String> destinations, boolean unknownDestination, LocalDate startDate,
                LocalDate endDate, Integer dayCount, Long budgetVnd, LocalTime departureTime, LocalTime returnTime,
                Integer travelerCount, List<String> interests, String preferredTransport, String intercityTransport) {

        public Plan {
            destinations = destinations == null ? List.of() : List.copyOf(destinations);
            interests = interests == null ? List.of() : List.copyOf(interests);
        }
    }

    record Turn(boolean fromUser, String text) {

        @Override
        public String toString() {
            return "AssistantModel.Turn[]";
        }
    }

    /**
     * @param departureTime giờ đi của ngày đầu, {@code null} khi không có; chỉ để trả lời, không giới hạn giờ
     * @param earliestStart giờ sớm nhất được xếp ở ngày đầu, {@code null} khi không bị chặn (TASK-178)
     * @param returnTime    giờ về của ngày cuối, {@code null} khi không có
     * @param days          rỗng khi chuyến chưa có lịch trình
     * @param lodging       nơi ở đang chọn tại những điểm đến câu hỏi nói tới
     */
    record Trip(List<String> destinations, LocalDate startDate, LocalDate endDate, LocalTime departureTime,
                LocalTime earliestStart, LocalTime returnTime, List<Day> days, List<Stay> lodging) {
    }

    /**
     * @param activities {@code null} ⇒ không gửi lịch của ngày này
     * @param lunch      quán trưa đang chọn, {@code null} khi chưa có hoặc không gửi (TASK-081)
     * @param dinner     quán tối đang chọn, như trên
     * @param cafes      quán cà phê đang chọn, rỗng khi chưa có hoặc không gửi
     */
    record Day(int dayIndex, LocalDate date, String destination, List<Activity> activities, Choice lunch,
               Choice dinner, List<Choice> cafes) {

        public Day {
            cafes = cafes == null ? List.of() : List.copyOf(cafes);
        }
    }

    /** @param choice {@code null} khi chưa có lựa chọn */
    record Stay(String destination, Choice choice) {
    }

    record Choice(UUID id, String name, Long priceVnd) {
    }

    record Activity(UUID id, String name, LocalTime startTime, LocalTime endTime, boolean isPinned) {
    }

    /** Thiếu dữ liệu ⇒ {@code null}, không phải 0. */
    record PlaceInfo(UUID id, String name, String destination, String type, List<String> interestTags,
                     List<String> dishes, String openingHours, Integer visitMinutes, Long priceVnd,
                     String priceUnit, BigDecimal rating) {
    }

    enum Outcome { ANSWER, CHANGE, UNSUPPORTED }

    enum Operation { SET_TIME, MOVE_DAY, REPLACE_PLACE, ADD, REMOVE, SET_DINING, REMOVE_DINING, SET_LODGING }

    /** Bữa của quán ({@code SET_DINING}, {@code REMOVE_DINING}). */
    enum Meal { LUNCH, DINNER, CAFE }

    /** Đầu ra chưa kiểm; ID lạ ⇒ {@code null}. */
    record Reply(Outcome outcome, String text, List<Suggestion> suggestions, List<Change> changes, Plan plan) {

        public Reply(Outcome outcome, String text, List<Suggestion> suggestions, List<Change> changes) {
            this(outcome, text, suggestions, changes, null);
        }

        public Reply {
            suggestions = suggestions == null ? List.of() : List.copyOf(suggestions);
            changes = changes == null ? List.of() : List.copyOf(changes);
        }

        @Override
        public String toString() {
            return "AssistantModel.Reply[" + outcome + "]";
        }
    }

    record Suggestion(UUID placeId, String reason) {
    }

    /**
     * @param meal            bữa của quán; {@code null} ở thao tác khác hoặc AI không nêu
     * @param replacedPlaceId quán cà phê đang chọn bị thay, {@code null} khi thêm
     */
    record Change(Operation operation, UUID activityId, UUID placeId, Integer dayIndex, LocalTime startTime,
                  LocalTime endTime, Meal meal, UUID replacedPlaceId) {

        public Change(Operation operation, UUID activityId, UUID placeId, Integer dayIndex, LocalTime startTime,
                      LocalTime endTime) {
            this(operation, activityId, placeId, dayIndex, startTime, endTime, null, null);
        }
    }

    /** Thông điệp chỉ có mã lỗi, không có nội dung (AC-AI-04.5). */
    class AssistantModelException extends RuntimeException {

        private final boolean retryable;

        public AssistantModelException(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }

        public boolean isRetryable() {
            return retryable;
        }
    }
}
