package com.aitravelplanner.itinerary.persistence;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Lịch trình mẫu cho chuyến chia sẻ mẫu ({@code community-api.md} §5, TASK-054); địa điểm lấy từ dữ liệu mock
 * ({@code place-api.md} §5). Chỉ khi {@code INTEGRATION_IDENTITY=mock}; {@code CommunityMockSeeder} gọi. Chuyến đã có
 * lịch trình (kể cả do người dùng chọn lại) ⇒ không đụng.
 */
@Component
@ConditionalOnProperty(name = "app.integration.identity.mode", havingValue = "mock", matchIfMissing = true)
public class ItineraryMockSeeder {

    private final JdbcTemplate jdbc;
    private final boolean mockPlaces;

    public ItineraryMockSeeder(JdbcTemplate jdbc, @Value("${app.integration.places.mode:mock}") String placesMode) {
        this.jdbc = jdbc;
        // Id địa điểm dưới đây chỉ có trong dữ liệu mock; địa điểm thật ⇒ không dựng lịch mẫu (/code-review)
        this.mockPlaces = "mock".equalsIgnoreCase(placesMode.trim());
    }

    /**
     * Hà Nội 2 ngày: ngày 1 tham quan {@code e0101} + ăn {@code e0109}, ngày 2 tham quan {@code e0106}. Trả
     * {@code false} khi không dùng địa điểm mock (không dựng).
     */
    public boolean seedHaNoiTwoDays(UUID tripId) {
        if (!mockPlaces) {
            return false;
        }
        UUID itinerary = id("d1001");
        if (!insertItinerary(itinerary, tripId)) {
            return true;
        }
        UUID day1 = id("d2001");
        UUID day2 = id("d2002");
        insertDay(day1, itinerary, "2027-01-10", 1, "000000000001");
        insertDay(day2, itinerary, "2027-01-11", 2, "000000000001");
        insertActivity(id("d3001"), day1, "0000000e0101", "09:00", "09:45");
        insertActivity(id("d3002"), day1, "0000000e0109", "12:00", "13:00");
        insertActivity(id("d3003"), day2, "0000000e0106", "09:00", "11:00");
        return true;
    }

    /** Đà Nẵng 1 ngày: tham quan {@code e0201}. Như trên. */
    public boolean seedDaNangOneDay(UUID tripId) {
        if (!mockPlaces) {
            return false;
        }
        UUID itinerary = id("d1002");
        if (!insertItinerary(itinerary, tripId)) {
            return true;
        }
        UUID day = id("d2003");
        insertDay(day, itinerary, "2027-02-01", 1, "000000000002");
        insertActivity(id("d3004"), day, "0000000e0201", "09:00", "09:45");
        return true;
    }

    private boolean insertItinerary(UUID itinerary, UUID tripId) {
        return jdbc.update("INSERT INTO itinerary (id, trip_id, version, source_option_kind, source_option_id, "
                + "timezone, unscheduled_suggestions, lodging_options, selected_at, updated_at) "
                + "VALUES (?, ?, 1, 'valid', ?, 'Asia/Ho_Chi_Minh', '[]'::jsonb, '[]'::jsonb, "
                + "TIMESTAMPTZ '2026-12-01T00:00:00Z', TIMESTAMPTZ '2026-12-01T00:00:00Z') ON CONFLICT DO NOTHING",
                itinerary, tripId, itinerary) == 1;
    }

    private void insertDay(UUID day, UUID itinerary, String date, int index, String destinationSuffix) {
        jdbc.update("INSERT INTO itinerary_day (id, itinerary_id, day_date, day_index, destination_id, "
                + "is_intercity_travel_day, dining_options) VALUES (?, ?, ?::date, ?, ?::uuid, false, '[]'::jsonb)",
                day, itinerary, date, index, "01900000-0000-7000-8000-" + destinationSuffix);
    }

    private void insertActivity(UUID activity, UUID day, String placeSuffix, String start, String end) {
        jdbc.update("INSERT INTO itinerary_activity (id, day_id, place_id, start_time, end_time, is_pinned, "
                + "is_manually_edited, created_at, updated_at) VALUES (?, ?, ?::uuid, ?::time, ?::time, false, false, "
                + "TIMESTAMPTZ '2026-12-01T00:00:00Z', TIMESTAMPTZ '2026-12-01T00:00:00Z')",
                activity, day, "01900000-0000-7000-8000-" + placeSuffix, start, end);
    }

    private static UUID id(String suffix) {
        return UUID.fromString("01900000-0000-7000-8000-0000000" + suffix);
    }
}
