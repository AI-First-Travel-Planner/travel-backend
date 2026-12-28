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
    /** Nguồn tuyến lỗi thì chờ rồi hỏi lại một lần (FR-T030-9, BUG-014, Bình chốt 29/12/2026). */
    static final long RETRY_DELAY_MILLIS = 300;
    /** Số cặp lỗi liên tiếp thì ngừng hỏi nguồn đó trong job. */
    static final int MAX_FAILED_PAIRS_IN_A_ROW = 3;
    /** Tổng thời gian chờ các lần lỗi của một nguồn trong job; đủ thì ngừng hỏi, để job không quá lâu. */
    static final long MAX_FAILED_WAIT_MILLIS = 10_000;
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
    private final Set<List<UUID>> failedPairs = new HashSet<>();
    private final Set<String> downSources = new HashSet<>();
    private final Map<String, Integer> failedInARow = new HashMap<>();
    private final Map<String, Long> failedWaitMillis = new HashMap<>();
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

    /** Chặng thiếu giờ vì nguồn tuyến lỗi hoặc đã ngừng hỏi (không tính "không có đường" và thiếu toạ độ). */
    public boolean isFailed(Place from, Place to) {
        return failedPairs.contains(List.of(from.id(), to.id()));
    }

    /** Có nguồn tuyến đã ngừng hỏi trong job (FR-T030-9): chặng của nguồn đó chỉ còn lấy từ lưu đệm. */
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
            return toLeg(from, to, fixedMode, profile);
        }
        RouteResult walk = call(from, to, RouteProfile.PEDESTRIAN);
        if (walk != null && walk.hasDuration() && walk.meters() < WALKING_MAX_METERS) {
            return toLeg(TransportMode.WALKING, walk, RouteProfile.PEDESTRIAN);
        }
        return toLeg(from, to, TransportMode.TAXI_RIDE_HAILING, RouteProfile.AUTO);
    }

    private Resolved toLeg(Place from, Place to, TransportMode mode, RouteProfile profile) {
        RouteResult r = call(from, to, profile);
        if (r == null) {
            failedPairs.add(List.of(from.id(), to.id()));
        }
        return toLeg(mode, r, profile);
    }

    private Resolved toLeg(TransportMode mode, RouteResult r, RouteProfile profile) {
        if (r == null || !r.hasDuration()) {
            return new Resolved(new Leg(mode, null, null, false), null);
        }
        return new Resolved(new Leg(mode, routes.minutes(r.seconds(), profile), r.meters(), r.isAvailable()),
                r.isAvailable() ? r.polyline5() : null);
    }

    /** {@code null} khi nguồn lỗi cả hai lần hỏi, hoặc đã ngừng hỏi mà cặp này chưa có trong lưu đệm. */
    private RouteResult call(Place from, Place to, RouteProfile profile) {
        String source = routes.dataVersion(profile);
        if (downSources.contains(source)) {
            return routes.saved(from, to, profile).orElse(null);
        }
        RouteResult first = ask(from, to, profile, source);
        if (first != null) {
            return first;
        }
        if (!downSources.contains(source) && pause(source)) {
            RouteResult second = ask(from, to, profile, source);
            if (second != null) {
                return second;
            }
        }
        if (failedInARow.merge(source, 1, Integer::sum) >= MAX_FAILED_PAIRS_IN_A_ROW) {
            downSources.add(source);
        }
        return null;
    }

    private boolean pause(String source) {
        failedWaitMillis.merge(source, RETRY_DELAY_MILLIS, Long::sum);
        return routes.pause(RETRY_DELAY_MILLIS);
    }

    /** Hỏi một lần; {@code null} khi lỗi. Hết hạn mức hoặc đã chờ lỗi đủ lâu ⇒ ngừng hỏi nguồn. */
    private RouteResult ask(Place from, Place to, RouteProfile profile, String source) {
        calls++;
        boolean[] asked = {false};
        long started = routes.nowMillis();
        try {
            RouteResult result = routes.route(from, to, profile, () -> {
                asked[0] = true;
                if (profile != RouteProfile.PEDESTRIAN) {
                    vehicleRequests++;
                }
            });
            if (asked[0]) {
                failedInARow.remove(source);
            }
            return result;
        } catch (RouteUnavailableException e) {
            if (e instanceof RouteQuotaExceededException) {
                quotaReached = true;
                vehicleRequests--;
                downSources.add(source);
            }
            if (failedWaitMillis.merge(source, routes.nowMillis() - started, Long::sum) >= MAX_FAILED_WAIT_MILLIS) {
                downSources.add(source);
            }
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
