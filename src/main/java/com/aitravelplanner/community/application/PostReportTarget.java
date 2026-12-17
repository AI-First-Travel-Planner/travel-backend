package com.aitravelplanner.community.application;

import com.aitravelplanner.community.domain.ReportTargetType;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/** Báo cáo bài ({@code targetType = post}, TASK-054 FR-T054-5): bài là chuyến được chia sẻ người gọi xem được. */
@Component
public class PostReportTarget implements ReportTarget {

    private final SharedTripRepository shares;

    public PostReportTarget(SharedTripRepository shares) {
        this.shares = shares;
    }

    @Override
    public ReportTargetType type() {
        return ReportTargetType.POST;
    }

    @Override
    public Optional<UUID> ownerOf(UUID targetId, UUID viewer) {
        return shares.findVisible(targetId, viewer).map(SharedTripRepository.Row::ownerId);
    }
}
