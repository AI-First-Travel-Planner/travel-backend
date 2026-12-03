package com.aitravelplanner.planner.application;

import com.aitravelplanner.place.application.PlaceUsagePort;
import com.aitravelplanner.planner.persistence.PlanOptionRepository;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Địa điểm nằm trong phương án chờ chọn ({@code plan_option.snapshot}: hoạt động các ngày và gợi ý chưa xếp được,
 * TASK-020).
 */
@Component
public class PlanOptionPlaceUsage implements PlaceUsagePort {

    private final PlanOptionRepository options;

    public PlanOptionPlaceUsage(PlanOptionRepository options) {
        this.options = options;
    }

    @Override
    public Set<UUID> inUse(Collection<UUID> placeIds) {
        if (placeIds.isEmpty()) {
            return Set.of();
        }
        String[] ids = placeIds.stream().map(UUID::toString).toArray(String[]::new);
        Set<UUID> out = new HashSet<>();
        options.findSnapshotPlaceIdsIn(ids).forEach(s -> out.add(UUID.fromString(s)));
        return out;
    }
}
