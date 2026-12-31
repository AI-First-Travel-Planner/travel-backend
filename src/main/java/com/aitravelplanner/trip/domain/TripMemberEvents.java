package com.aitravelplanner.trip.domain;

import java.util.UUID;

/**
 * Thay đổi thành viên, phát trong giao dịch đang ghi (TASK-212). Module khác nghe bằng {@code @EventListener} để đổi dữ
 * liệu của mình cùng giao dịch: lỗi ở người nghe ⇒ cả thay đổi rollback.
 */
public final class TripMemberEvents {

    private TripMemberEvents() {
    }

    /** Người có tài khoản vừa vào chuyến. */
    public record Joined(UUID tripId, UUID accountId) {
    }

    /** Người có tài khoản vừa rời hoặc bị đưa ra. */
    public record Left(UUID tripId, UUID accountId) {
    }

    /** Đổi Trưởng nhóm; {@code from} vẫn ở trong chuyến, trừ khi đang xoá tài khoản. */
    public record OwnerChanged(UUID tripId, UUID from, UUID to) {
    }
}
