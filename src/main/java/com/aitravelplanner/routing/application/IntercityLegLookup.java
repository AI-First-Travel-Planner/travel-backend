package com.aitravelplanner.routing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.routing.persistence.IntercityLegStore;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Tra bảng {@code intercity_leg} cho module khác (TASK-036 FR-T036-2; rule 03 luật 4). Cùng nguồn với gợi ý thứ tự
 * điểm đến (ADR-E05 sửa 09/12/2026 lần 2 S15); không gọi dịch vụ tuyến.
 */
@Service
public class IntercityLegLookup {

    /** Một dòng bảng; {@code distanceMeters} {@code null} khi dòng không có mét. */
    public record Leg(UUID fromDestinationId, UUID toDestinationId, TransportMode mode, int durationMinutes,
                      Integer distanceMeters, String sourceName, Instant updatedAt) {
    }

    /** Khoá có chiều. */
    public record Pair(UUID from, UUID to) {
    }

    private final IntercityLegStore store;

    public IntercityLegLookup(IntercityLegStore store) {
        this.store = store;
    }

    /** Mọi dòng của {@code mode} giữa các điểm đến đã cho, theo cặp có chiều; một truy vấn. */
    public Map<Pair, Leg> find(TransportMode mode, Collection<UUID> destinationIds) {
        Map<Pair, Leg> out = new HashMap<>();
        for (IntercityLegStore.Row r : store.find(mode, destinationIds)) {
            out.put(new Pair(r.fromDestinationId(), r.toDestinationId()),
                    new Leg(r.fromDestinationId(), r.toDestinationId(), r.mode(), r.durationMinutes(),
                            r.distanceMeters(), r.sourceName(), r.updatedAt()));
        }
        return out;
    }
}
