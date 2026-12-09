package com.aitravelplanner.planner.application;

import com.aitravelplanner.account.domain.TravelProfile;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.trip.domain.Trip;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

/**
 * Phân tích yêu cầu (FR-BE-20, TASK-011 FR-T011-1): hàm thuần gộp chuyến đi và hồ sơ du lịch thành đầu vào lập lịch
 * theo giá trị hiệu lực {@code trip-api.md} §3.3. Không ghi gì.
 */
public final class PlanningInputFactory {

    private PlanningInputFactory() {
    }

    public static PlanningInput from(Trip trip, TravelProfile profile, Instant now) {
        return from(trip, profile, now, List.of());
    }

    /** Như trên, kèm hoạt động giữ lại khi tạo lại (TASK-023 FR-T023-1). */
    public static PlanningInput from(Trip trip, TravelProfile profile, Instant now, List<RetainedActivity> retained) {
        Objects.requireNonNull(trip, "trip");
        Objects.requireNonNull(now, "now");
        TravelProfile p = profile == null ? TravelProfile.empty() : profile;

        List<Interest> interests = !isEmpty(trip.interests()) ? trip.interests()
                : !isEmpty(p.interests()) ? p.interests() : List.of();
        TransportMode transport = trip.preferredTransport() != null ? trip.preferredTransport()
                : p.preferredTransport();
        boolean assumed = trip.travelerCount() == null;

        List<PlanningInput.Destination> destinations = trip.destinations().stream()
                .sorted(java.util.Comparator.comparingInt(Trip.Stop::order))
                .map(s -> new PlanningInput.Destination(s.destinationId(), s.name(), s.order()))
                .toList();
        LocalDateTime local = LocalDateTime.ofInstant(now, ZoneId.of(trip.timezone()));

        return new PlanningInput(trip.id(), destinations, trip.startDate(), trip.endDate(), trip.timezone(),
                trip.budgetVnd(), trip.departureTime(), trip.returnTime(), now, local,
                assumed ? 1 : trip.travelerCount(), assumed, interests, interests.isEmpty(), transport, retained,
                trip.intercityTransport());
    }

    private static boolean isEmpty(List<?> list) {
        return list == null || list.isEmpty();
    }
}
