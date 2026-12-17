package com.aitravelplanner.trip.persistence;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Chuyến đi mẫu cho chuyến chia sẻ mẫu ({@code community-api.md} §5, TASK-054). Chỉ khi
 * {@code INTEGRATION_IDENTITY=mock}; {@code CommunityMockSeeder} gọi. Idempotent ({@code ON CONFLICT DO NOTHING}).
 */
@Component
@ConditionalOnProperty(name = "app.integration.identity.mode", havingValue = "mock", matchIfMissing = true)
public class TripMockSeeder {

    /** Chuyến của {@code mock:user-a}, Hà Nội 2 ngày, có lịch trình (chia sẻ {@code …c0001}). */
    public static final UUID TRIP_1 = UUID.fromString("01900000-0000-7000-8000-0000000d0001");
    /** Chuyến của {@code mock:user-b}, Đà Nẵng 1 ngày, có lịch trình (chia sẻ {@code …c0002}). */
    public static final UUID TRIP_2 = UUID.fromString("01900000-0000-7000-8000-0000000d0002");
    /** Chuyến của {@code mock:user-a}, Hội An, không có lịch trình (chia sẻ {@code …c0003}). */
    public static final UUID TRIP_3 = UUID.fromString("01900000-0000-7000-8000-0000000d0003");

    private static final String HA_NOI = "01900000-0000-7000-8000-000000000001";
    private static final String DA_NANG = "01900000-0000-7000-8000-000000000002";
    private static final String HOI_AN = "01900000-0000-7000-8000-000000000003";

    private final JdbcTemplate jdbc;

    public TripMockSeeder(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Thêm chuyến mẫu cho chủ có trong {@code owners}; trả id các chuyến mẫu đang có sau khi chạy. Chủ không có
     * (tài khoản mẫu bị xoá) ⇒ bỏ qua chuyến đó.
     */
    public Set<UUID> seed(UUID userA, UUID userB, Set<UUID> owners) {
        if (owners.contains(userA)) {
            insert(TRIP_1, userA, "2027-01-10", "2027-01-11", 5_000_000L, 2, HA_NOI);
            insert(TRIP_3, userA, "2027-03-05", "2027-03-06", 4_000_000L, 2, HOI_AN);
        }
        if (owners.contains(userB)) {
            insert(TRIP_2, userB, "2027-02-01", "2027-02-01", 2_000_000L, 1, DA_NANG);
        }
        Set<UUID> present = new LinkedHashSet<>(jdbc.queryForList("SELECT id FROM trip WHERE id IN (?, ?, ?)",
                UUID.class, TRIP_1, TRIP_2, TRIP_3));
        return Set.copyOf(present);
    }

    private void insert(UUID id, UUID owner, String start, String end, long budget, int travelers,
                        String destination) {
        int created = jdbc.update("INSERT INTO trip (id, account_id, version, start_date, end_date, budget_vnd, "
                        + "traveler_count, timezone, created_at, updated_at) VALUES (?, ?, 1, ?::date, ?::date, ?, ?, "
                        + "'Asia/Ho_Chi_Minh', TIMESTAMPTZ '2026-12-01T00:00:00Z', TIMESTAMPTZ '2026-12-01T00:00:00Z') "
                        + "ON CONFLICT (id) DO NOTHING",
                id, owner, start, end, budget, travelers);
        if (created == 1) {
            jdbc.update("INSERT INTO trip_destination (trip_id, position, destination_id) VALUES (?, 1, ?::uuid) "
                    + "ON CONFLICT DO NOTHING", id, destination);
        }
    }
}
