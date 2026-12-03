package com.aitravelplanner.trip.domain;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * Giá trị đóng của thông tin chuyến đi. Trên API và trong CSDL là snake_case (rule 04); logic chỉ so sánh enum.
 * Giá trị lạ ⇒ rỗng, không đoán.
 */
public final class TripOptions {

    private TripOptions() {
    }

    private static <E extends Enum<E>> Optional<E> parse(Class<E> type, String code) {
        if (code == null) {
            return Optional.empty();
        }
        String normalized = code.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(type.getEnumConstants())
                .filter(e -> e.name().toLowerCase(Locale.ROOT).equals(normalized))
                .findFirst();
    }

    /** AC-F07.6: tiết kiệm · cân bằng · thoải mái. */
    public enum TravelStyle {
        BUDGET, BALANCED, COMFORT;

        public static final String API_PATTERN = "budget|balanced|comfort";

        public static Optional<TravelStyle> fromCode(String code) {
            return parse(TravelStyle.class, code);
        }
    }

    /** BRULE-ATP-32, {@code account-api.md} §3.3. */
    public enum TransportMode {
        PLANE, TRAIN, COACH, PRIVATE_CAR, WALKING, MOTORBIKE, TAXI_RIDE_HAILING;

        public static final String API_PATTERN = "plane|train|coach|private_car|walking|motorbike|taxi_ride_hailing";

        public static Optional<TransportMode> fromCode(String code) {
            return parse(TransportMode.class, code);
        }

        /** AC-F24.9: chỉ xe máy, ô tô cá nhân mới có khoản gửi xe. */
        public boolean needsParking() {
            return this == MOTORBIKE || this == PRIVATE_CAR;
        }
    }

    /** Giờ đi là giờ có thể bắt đầu tham quan (mặc định, đúng AC-F14.7) hay giờ rời nơi khác. */
    public enum DepartureTimeType {
        READY_AT_DESTINATION, LEAVE_ORIGIN;

        public static final String API_PATTERN = "ready_at_destination|leave_origin";

        public static Optional<DepartureTimeType> fromCode(String code) {
            return parse(DepartureTimeType.class, code);
        }
    }

    /** Giờ về là giờ rời điểm cuối (mặc định, đúng AC-F14.7) hay giờ phải tới điểm kết thúc. */
    public enum ReturnTimeType {
        DEPART_LAST_PLACE, ARRIVE_END_POINT;

        public static final String API_PATTERN = "depart_last_place|arrive_end_point";

        public static Optional<ReturnTimeType> fromCode(String code) {
            return parse(ReturnTimeType.class, code);
        }
    }

    /** Đã ở điểm đến, hay xuất phát từ nơi người dùng tự nhập. GPS không có ở đây vì không được lưu. */
    public enum OriginMode {
        AT_DESTINATION, MANUAL;

        public static final String API_PATTERN = "at_destination|manual";

        public static Optional<OriginMode> fromCode(String code) {
            return parse(OriginMode.class, code);
        }
    }

    public enum EndLocationMode {
        SAME_AS_ORIGIN, OTHER;

        public static final String API_PATTERN = "same_as_origin|other";
    }

    /** HOTEL-05, 06: không ở lại / ở miễn phí là đã xác nhận không phát sinh; hai giá trị còn lại vẫn có tiền phòng. */
    public enum AccommodationMode {
        NO_OVERNIGHT, FREE_STAY, BOOKED, NEED_RECOMMENDATION;

        public static final String API_PATTERN = "no_overnight|free_stay|booked|need_recommendation";

        public static Optional<AccommodationMode> fromCode(String code) {
            return parse(AccommodationMode.class, code);
        }

        public boolean confirmedNoCost() {
            return this == NO_OVERNIGHT || this == FREE_STAY;
        }
    }
}
