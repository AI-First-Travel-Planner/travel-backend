package com.aitravelplanner.community.application;

import com.aitravelplanner.community.persistence.SharedTripRepository;
import com.aitravelplanner.trip.domain.TripMemberEvents;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

/**
 * Đổi Trưởng nhóm ({@code collab-api.md} §2.9): chia sẻ về riêng tư, link cũ hết tác dụng, bài đứng tên người mới.
 * Chạy trong giao dịch đổi.
 */
@Component
public class SharedTripOwnerSync {

    private final SharedTripRepository shares;
    private final Clock clock;

    public SharedTripOwnerSync(SharedTripRepository shares, Clock clock) {
        this.shares = shares;
        this.clock = clock;
    }

    @EventListener
    public void onOwnerChanged(TripMemberEvents.OwnerChanged e) {
        shares.lockByTrip(e.tripId()).ifPresent(share -> {
            shares.deleteLinkAccess(share.id());
            shares.reassign(share.id(), e.to(), clock.instant().truncatedTo(ChronoUnit.MILLIS));
        });
    }
}
