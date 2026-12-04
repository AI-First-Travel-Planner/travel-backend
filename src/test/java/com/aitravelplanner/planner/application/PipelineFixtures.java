package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.trip.application.DestinationService;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.mockito.Mockito.mock;

/** Dữ liệu dùng chung cho test pipeline TASK-011 (địa điểm mock TASK-008). */
final class PipelineFixtures {

    static final UUID TRIP = UUID.fromString("01900000-0000-7000-8000-0000000b0001");
    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HOI_AN = UUID.fromString("01900000-0000-7000-8000-000000000003");
    /** Thứ Ba — tránh ngày đóng cửa thứ Hai của địa điểm mẫu 06. */
    static final LocalDate TUESDAY = LocalDate.of(2026, 12, 8);
    static final Instant NOW = Instant.parse("2026-12-01T02:00:00Z");

    private PipelineFixtures() {
    }

    static UUID place(String ddss) {
        return UUID.fromString("01900000-0000-7000-8000-0000000e" + ddss);
    }

    static PlaceService placeService() {
        return new PlaceService(new MockPlaceSource(), mock(DestinationService.class));
    }

    static PlanningInput input(long budget, int days, UUID... destinations) {
        List<PlanningInput.Destination> ds = new ArrayList<>();
        for (int i = 0; i < destinations.length; i++) {
            ds.add(new PlanningInput.Destination(destinations[i], "Điểm đến " + (i + 1), i + 1));
        }
        return new PlanningInput(TRIP, ds, TUESDAY, TUESDAY.plusDays(days - 1L), "Asia/Ho_Chi_Minh", budget, null,
                null, NOW, LocalDateTime.of(2026, 12, 1, 9, 0), 2, false, List.of(), true,
                TransportMode.TAXI_RIDE_HAILING);
    }

    static Supplier<UUID> ids() {
        int[] n = {0};
        return () -> new UUID(0x0190_0000_0000_7000L, 0x8000_0000_00ac_0000L + (++n[0]));
    }

    /** Hoạt động giữ lại (TASK-023) ở ngày {@code day} (1 = {@link #TUESDAY}), giờ {@code HH:mm}. */
    static RetainedActivity retained(int day, String ddss, String start, String end, boolean pinned,
                                     boolean manuallyEdited) {
        return new RetainedActivity(TUESDAY.plusDays(day - 1L), place(ddss), LocalTime.parse(start),
                LocalTime.parse(end), pinned, manuallyEdited);
    }
}
