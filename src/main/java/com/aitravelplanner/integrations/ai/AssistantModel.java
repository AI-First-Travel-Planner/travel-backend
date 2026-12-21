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
     */
    record Request(LocalDate today, LocalTime now, String question, List<Turn> history, Trip trip,
                   List<PlaceInfo> places) {

        /** Có chữ người dùng gõ: không đưa vào log. */
        @Override
        public String toString() {
            return "AssistantModel.Request[]";
        }
    }

    record Turn(boolean fromUser, String text) {

        @Override
        public String toString() {
            return "AssistantModel.Turn[]";
        }
    }

    /**
     * @param departureTime giờ đi của ngày đầu, {@code null} khi không có; {@code returnTime} giờ về của ngày cuối
     * @param days          rỗng khi chuyến chưa có lịch trình
     * @param lodging       nơi ở đang chọn tại những điểm đến câu hỏi nói tới
     */
    record Trip(List<String> destinations, LocalDate startDate, LocalDate endDate, LocalTime departureTime,
                LocalTime returnTime, List<Day> days, List<Stay> lodging) {
    }

    /**
     * @param activities {@code null} ⇒ không gửi lịch của ngày này
     * @param dining     quán ăn đang chọn của ngày, {@code null} khi chưa có hoặc không gửi
     * @param cafe       quán cà phê đang chọn, như trên
     */
    record Day(int dayIndex, LocalDate date, String destination, List<Activity> activities, Choice dining,
               Choice cafe) {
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

    enum Operation { SET_TIME, MOVE_DAY, REPLACE_PLACE, ADD, REMOVE, SET_DINING, SET_LODGING }

    /** Đầu ra chưa kiểm; ID lạ ⇒ {@code null}. */
    record Reply(Outcome outcome, String text, List<Suggestion> suggestions, List<Change> changes) {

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

    record Change(Operation operation, UUID activityId, UUID placeId, Integer dayIndex, LocalTime startTime,
                  LocalTime endTime) {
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
