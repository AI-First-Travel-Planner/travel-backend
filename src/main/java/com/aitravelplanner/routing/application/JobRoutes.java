package com.aitravelplanner.routing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.integrations.routes.RouteUnavailableException;
import com.aitravelplanner.place.domain.Place;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Chặng nội thành trong một job tạo phương án (TASK-030 FR-T030-6, FR-T030-9). Nhớ kết quả theo cặp địa điểm để xếp
 * giờ và chặng hiển thị dùng cùng một kết quả; dịch vụ lỗi lần đầu ⇒ phần còn lại của job không gọi nữa. Không dùng
 * chung giữa các luồng.
 */
public final class JobRoutes {

    private static final Logger log = LoggerFactory.getLogger(JobRoutes.class);

    /** Ngưỡng đi bộ khi không có phương tiện hiệu lực nội thành (OQ-BE-11(b), Bình chốt 08/12/2026). */
    static final int WALKING_MAX_METERS = 1_000;
    private static final List<TransportMode> INTRACITY = List.of(TransportMode.WALKING, TransportMode.MOTORBIKE,
            TransportMode.TAXI_RIDE_HAILING, TransportMode.PRIVATE_CAR);

    /**
     * Một chặng nội thành. {@code minutes}, {@code meters} {@code null} ⇒ chưa xác định; {@code available} = có
     * đường vẽ ({@code routeStatus}).
     */
    public record Leg(TransportMode mode, Integer minutes, Integer meters, boolean available) {

        public Leg {
            Objects.requireNonNull(mode, "mode");
        }
    }

    private final RouteService routes;
    private final TransportMode fixedMode;
    private final Map<List<UUID>, Leg> memo = new HashMap<>();
    private boolean providerDown;
    private int calls;

    JobRoutes(RouteService routes, TransportMode effectiveMode) {
        this.routes = routes;
        this.fixedMode = effectiveMode != null && INTRACITY.contains(effectiveMode) ? effectiveMode : null;
    }

    public Leg leg(Place from, Place to) {
        List<UUID> key = List.of(from.id(), to.id());
        Leg known = memo.get(key);
        if (known == null) {
            known = resolve(from, to);
            memo.put(key, known);
        }
        return known;
    }

    /** Số lần gọi {@link RouteService#route} (để log). */
    public int calls() {
        return calls;
    }

    private Leg resolve(Place from, Place to) {
        TransportMode fallback = fixedMode != null ? fixedMode : TransportMode.TAXI_RIDE_HAILING;
        if (from.id().equals(to.id())) {
            return new Leg(fixedMode != null ? fixedMode : TransportMode.WALKING, 0, 0, true);
        }
        if (from.coordinates() == null || to.coordinates() == null) {
            return new Leg(fallback, null, null, false);
        }
        if (fixedMode != null) {
            RouteProfile profile = profileOf(fixedMode);
            return toLeg(fixedMode, call(from, to, profile), profile);
        }
        RouteResult walk = call(from, to, RouteProfile.PEDESTRIAN);
        if (walk != null && walk.isAvailable() && walk.meters() < WALKING_MAX_METERS) {
            return toLeg(TransportMode.WALKING, walk, RouteProfile.PEDESTRIAN);
        }
        return toLeg(TransportMode.TAXI_RIDE_HAILING, call(from, to, RouteProfile.AUTO), RouteProfile.AUTO);
    }

    private Leg toLeg(TransportMode mode, RouteResult r, RouteProfile profile) {
        if (r == null || !r.isAvailable()) {
            return new Leg(mode, null, null, false);
        }
        return new Leg(mode, routes.minutes(r.seconds(), profile), r.meters(), true);
    }

    /** {@code null} khi dịch vụ lỗi (lần này hoặc trước đó trong job). */
    private RouteResult call(Place from, Place to, RouteProfile profile) {
        if (providerDown) {
            return null;
        }
        calls++;
        try {
            return routes.route(from, to, profile);
        } catch (RouteUnavailableException e) {
            providerDown = true;
            log.warn("route provider unavailable fromPlace={} toPlace={} profile={}: {}", from.id(), to.id(),
                    profile.value(), e.getMessage());
            return null;
        }
    }

    static RouteProfile profileOf(TransportMode mode) {
        return switch (mode) {
            case WALKING -> RouteProfile.PEDESTRIAN;
            case MOTORBIKE -> RouteProfile.MOTOR_SCOOTER;
            case TAXI_RIDE_HAILING, PRIVATE_CAR -> RouteProfile.AUTO;
            default -> throw new IllegalArgumentException("not an intracity mode: " + mode);
        };
    }
}
