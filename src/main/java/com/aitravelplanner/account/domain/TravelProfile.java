package com.aitravelplanner.account.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.common.domain.TravelStyle;

import java.time.Instant;
import java.util.List;

/**
 * Hồ sơ du lịch đã kiểm ({@code account-api.md} §3.2). Mọi trường {@code null} được — {@code null} là "trống",
 * không bao giờ thay bằng 0 hay giá trị đoán (rule 04). {@code updatedAt = null} ⇒ chưa từng lưu.
 * {@link #toString()} không in nội dung (tuổi là PII).
 */
public record TravelProfile(Integer age, List<Interest> interests, TravelStyle travelStyle, Long usualBudgetVnd,
                            TransportMode preferredTransport, Instant updatedAt) {

    public static TravelProfile empty() {
        return new TravelProfile(null, null, null, null, null, null);
    }

    public TravelProfile withUpdatedAt(Instant at) {
        return new TravelProfile(age, interests, travelStyle, usualBudgetVnd, preferredTransport, at);
    }

    @Override
    public String toString() {
        return "TravelProfile[updatedAt=" + updatedAt + "]";
    }
}
