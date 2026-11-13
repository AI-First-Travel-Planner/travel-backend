package com.aitravelplanner.trip.domain;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Lịch trình lệch thông tin chuyến đi sau khi sửa ({@code trip-api.md} §2.5 bảng hiệu ứng, §3.4) — hàm thuần
 * (rule 03 luật 2). Chỉ ghi cờ khi chuyến đi đã có lịch trình (TASK-007 §11 Q1); cờ chỉ được xoá khi tạo lại
 * lịch trình (module itinerary).
 */
public final class ItineraryMismatch {

    /** Enum {@code itineraryMismatchReasons} §3.4, theo đúng thứ tự contract. */
    public enum Reason {
        DATES_CHANGED("dates_changed"),
        DESTINATIONS_CHANGED("destinations_changed"),
        DESTINATION_ORDER_CHANGED("destination_order_changed");

        private final String value;

        Reason(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static Optional<Reason> parse(String value) {
            for (Reason r : values()) {
                if (r.value.equals(value)) {
                    return Optional.of(r);
                }
            }
            return Optional.empty();
        }
    }

    /** Giá trị của cột {@code itinerary_mismatch} + {@code itinerary_mismatch_reasons}. */
    public record State(boolean mismatch, List<String> reasons) {
        public State {
            reasons = List.copyOf(reasons);
        }
    }

    private ItineraryMismatch() {
    }

    /**
     * Đổi ngày đi/về ⇒ {@code dates_changed}; tập điểm đến khác ⇒ {@code destinations_changed}; cùng tập, khác
     * thứ tự ⇒ {@code destination_order_changed}. Ngân sách, số người, field tuỳ chọn không tạo lý do (AC-F28.8).
     */
    public static List<Reason> reasons(Trip before, Trip.Draft after) {
        List<Reason> out = new ArrayList<>();
        if (!before.startDate().equals(after.startDate()) || !before.endDate().equals(after.endDate())) {
            out.add(Reason.DATES_CHANGED);
        }
        List<UUID> old = before.destinations().stream().map(Trip.Stop::destinationId).toList();
        List<UUID> now = after.destinationIds();
        if (!new HashSet<>(old).equals(new HashSet<>(now))) {
            out.add(Reason.DESTINATIONS_CHANGED);
        } else if (!old.equals(now)) {
            out.add(Reason.DESTINATION_ORDER_CHANGED);
        }
        return List.copyOf(out);
    }

    /**
     * Chưa có lịch trình hoặc không có thay đổi liên quan ⇒ giữ nguyên trạng thái đang lưu. Ngược lại bật cờ và
     * hợp lý do mới với lý do đang lưu, không trùng, theo thứ tự enum.
     */
    public static State merge(boolean hasItinerary, boolean storedMismatch, List<String> storedReasons,
                              List<Reason> changes) {
        if (!hasItinerary || changes.isEmpty()) {
            return new State(storedMismatch, storedReasons);
        }
        Set<Reason> union = EnumSet.copyOf(changes);
        storedReasons.forEach(v -> Reason.parse(v).ifPresent(union::add));
        return new State(true, union.stream().map(Reason::value).toList());
    }
}
