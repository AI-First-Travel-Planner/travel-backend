package com.aitravelplanner.routing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteQuotaExceededException;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.integrations.routes.RouteUnavailableException;
import com.aitravelplanner.place.domain.Place;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Chặng nội thành trong một job tạo phương án (TASK-030 FR-T030-6, FR-T030-9). Nhớ kết quả theo cặp địa điểm để xếp
 * giờ và chặng hiển thị dùng cùng một kết quả; nguồn lỗi lần đầu ⇒ phần còn lại của job không gọi nguồn đó nữa (nhận
 * diện theo phiên bản dữ liệu, TASK-031 §6). Không dùng chung giữa các luồng.
 */
public final class JobRoutes {

    private static final Logger log = LoggerFactory.getLogger(JobRoutes.class);

    /** Ngưỡng đi bộ khi không có phương tiện hiệu lực nội thành (OQ-BE-11(b), Bình chốt 08/12/2026). */
    static final int WALKING_MAX_METERS = 1_000;
    private static final List<TransportMode> INTRACITY = List.of(TransportMode.WALKING, TransportMode.MOTORBIKE,
            TransportMode.TAXI_RIDE_HAILING, TransportMode.PRIVATE_CAR);

    /**
     * Một chặng nội thành. {@code minutes}, {@code meters} {@code null} ⇒ chưa xác định; {@code available} = có
     * đường vẽ ({@code routeStatus}). Ước lượng: có phút, mét, {@code available = false}.
     */
    public record Leg(TransportMode mode, Integer minutes, Integer meters, boolean available) {

        public Leg {
            Objects.requireNonNull(mode, "mode");
        }
    }

    private final RouteService routes;
    private final TransportMode fixedMode;
    /** Chặng kèm đường vẽ của chính kết quả tuyến đã cho phút, mét (TASK-032 FR-T032-1). */
    private record Resolved(Leg leg, String polyline5) {
    }

    private final Map<List<UUID>, Resolved> memo = new HashMap<>();
    private final Set<String> downSources = new HashSet<>();
    private int calls;
    private int vehicleRequests;
    private boolean quotaReached;

    JobRoutes(RouteService routes, TransportMode effectiveMode) {
        this.routes = routes;
        this.fixedMode = effectiveMode != null && INTRACITY.contains(effectiveMode) ? effectiveMode : null;
    }

    public Leg leg(Place from, Place to) {
        return resolved(from, to).leg();
    }

    /**
     * Đường vẽ {@code polyline5} của chặng {@link #leg}: cùng kết quả tuyến với phút, mét; {@code null} khi chặng
     * không có tuyến (ước lượng, lỗi, thiếu toạ độ, cùng địa điểm) — TASK-032 FR-T032-1.
     */
    public String polyline(Place from, Place to) {
        return resolved(from, to).polyline5();
    }

    private Resolved resolved(Place from, Place to) {
        return memo.computeIfAbsent(List.of(from.id(), to.id()), k -> resolve(from, to));
    }

    /** Số lần gọi {@link RouteService#route}, kể cả khi lấy từ lưu đệm (để log). */
    public int calls() {
        return calls;
    }

    /**
     * Số yêu cầu tuyến xe (xe máy, ô tô) đã gửi tới nhà cung cấp trong job, không tính lưu đệm và lần bị chặn vì đủ
     * ngưỡng trong ngày (TASK-105 FR-T105-7).
     */
    public int vehicleRequests() {
        return vehicleRequests;
    }

    /** Job có bị chặn vì đã gọi đủ ngưỡng trong ngày hay không. */
    public boolean quotaReached() {
        return quotaReached;
    }

    /** Có nguồn tuyến đã lỗi hoặc hết hạn mức trong job: chặng mới của nguồn đó sẽ chưa xác định. */
    public boolean isSourceDown() {
        return !downSources.isEmpty();
    }

    private Resolved resolve(Place from, Place to) {
        TransportMode fallback = fixedMode != null ? fixedMode : TransportMode.TAXI_RIDE_HAILING;
        if (from.id().equals(to.id())) {
            return new Resolved(new Leg(fixedMode != null ? fixedMode : TransportMode.WALKING, 0, 0, true), null);
        }
        if (from.coordinates() == null || to.coordinates() == null) {
            return new Resolved(new Leg(fallback, null, null, false), null);
        }
        if (fixedMode != null) {
            RouteProfile profile = profileOf(fixedMode);
            return toLeg(fixedMode, call(from, to, profile), profile);
        }
        RouteResult walk = call(from, to, RouteProfile.PEDESTRIAN);
        if (walk != null && walk.hasDuration() && walk.meters() < WALKING_MAX_METERS) {
            return toLeg(TransportMode.WALKING, walk, RouteProfile.PEDESTRIAN);
        }
        return toLeg(TransportMode.TAXI_RIDE_HAILING, call(from, to, RouteProfile.AUTO), RouteProfile.AUTO);
    }

    private Resolved toLeg(TransportMode mode, RouteResult r, RouteProfile profile) {
        if (r == null || !r.hasDuration()) {
            return new Resolved(new Leg(mode, null, null, false), null);
        }
        return new Resolved(new Leg(mode, routes.minutes(r.seconds(), profile), r.meters(), r.isAvailable()),
                r.isAvailable() ? r.polyline5() : null);
    }

    /** {@code null} khi dịch vụ lỗi (lần này hoặc trước đó trong job). */
    private RouteResult call(Place from, Place to, RouteProfile profile) {
        String source = routes.dataVersion(profile);
        if (downSources.contains(source)) {
            return null;
        }
        calls++;
        try {
            return routes.route(from, to, profile, () -> {
                if (profile != RouteProfile.PEDESTRIAN) {
                    vehicleRequests++;
                }
            });
        } catch (RouteUnavailableException e) {
            if (e instanceof RouteQuotaExceededException) {
                quotaReached = true;
                vehicleRequests--;
            }
            downSources.add(source);
            log.warn("route provider unavailable fromPlace={} toPlace={} profile={}: {}", from.id(), to.id(),
                    profile.value(), e.getMessage());
            return null;
        }
    }

    /** Profile tuyến của một phương tiện nội thành. */
    public static RouteProfile profileOf(TransportMode mode) {
        return switch (mode) {
            case WALKING -> RouteProfile.PEDESTRIAN;
            case MOTORBIKE -> RouteProfile.MOTOR_SCOOTER;
            case TAXI_RIDE_HAILING, PRIVATE_CAR -> RouteProfile.AUTO;
            default -> throw new IllegalArgumentException("not an intracity mode: " + mode);
        };
    }
}
