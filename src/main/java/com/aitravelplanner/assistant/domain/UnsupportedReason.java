package com.aitravelplanner.assistant.domain;

/** {@code assistant-api.md} §3.3. */
public enum UnsupportedReason {
    NOT_SUPPORTED("not_supported"),
    PAST_DAY("past_day"),
    PINNED("pinned"),
    NO_VALID_SCHEDULE("no_valid_schedule"),
    NO_ITINERARY("no_itinerary"),
    DAY_UNCLEAR("day_unclear"), MEAL_UNCLEAR("meal_unclear"), DESTINATION_UNCLEAR("destination_unclear"), NO_ALTERNATIVE("no_alternative");

    private final String value;

    UnsupportedReason(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    /** Câu trả cho người dùng. @param pinnedPlace tên nơi đã cố định, chỉ dùng với {@link #PINNED} */
    public String text(boolean tripConversation, String pinnedPlace) {
        return switch (this) {
            case NOT_SUPPORTED -> tripConversation
                    ? "Mình chưa làm được việc này nên lịch trình vẫn giữ nguyên. Bạn thử nhờ mình như bên dưới nhé."
                    : "Mình chưa trả lời được câu này. Bạn thử hỏi như bên dưới nhé.";
            case PAST_DAY -> "Ngày này đã qua nên mình không sửa được. Lịch trình giữ nguyên.";
            case PINNED -> "Bạn đã cố định " + pinnedPlace
                    + " nên mình giữ nguyên. Bỏ cố định trước rồi nhờ mình đổi nhé.";
            case NO_VALID_SCHEDULE -> "Mình chưa tìm được cách xếp hợp giờ. Lịch trình giữ nguyên.";
            case DAY_UNCLEAR -> "Bạn đang nói tới ngày nào? Ví dụ: Ngày 2 bắt đầu muộn hơn. Bạn cũng có thể nói cả chuyến.";
            case MEAL_UNCLEAR -> "Bạn muốn đổi quán ăn trưa hay ăn tối? Ví dụ: Đổi quán ăn tối ngày 1.";
            case DESTINATION_UNCLEAR -> "Bạn muốn đổi chỗ ở tại điểm đến nào? Ví dụ: Đổi khách sạn ở Hội An rẻ hơn.";
            case NO_ALTERNATIVE -> "Mình chưa tìm được nơi khác hợp hơn. Lựa chọn hiện tại giữ nguyên.";
            case NO_ITINERARY -> "Chuyến này chưa có lịch trình để sửa. Bạn chọn một lịch trình trước nhé.";
        };
    }
}
