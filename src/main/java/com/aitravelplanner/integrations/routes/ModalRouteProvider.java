package com.aitravelplanner.integrations.routes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Chọn nguồn tuyến theo profile (TASK-031 FR-T031-5): đi bộ → nguồn đi bộ (Valhalla hoặc ước lượng), xe máy và ô tô
 * → nguồn xe (Vietmap).
 */
public class ModalRouteProvider implements RouteProvider {

    private final RouteProvider vehicle;
    private final RouteProvider walking;

    public ModalRouteProvider(RouteProvider vehicle, RouteProvider walking) {
        this.vehicle = Objects.requireNonNull(vehicle, "vehicle");
        this.walking = Objects.requireNonNull(walking, "walking");
    }

    private RouteProvider of(RouteProfile profile) {
        return profile == RouteProfile.PEDESTRIAN ? walking : vehicle;
    }

    @Override
    public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                             RouteProfile profile) {
        return of(profile).route(fromLat, fromLng, toLat, toLng, profile);
    }

    /** Phiên bản dữ liệu của nguồn xe; theo profile dùng {@link #dataVersion(RouteProfile)}. */
    @Override
    public String dataVersion() {
        return vehicle.dataVersion();
    }

    @Override
    public String dataVersion(RouteProfile profile) {
        return of(profile).dataVersion(profile);
    }

    @Override
    public Instant sourceUpdatedAt() {
        return vehicle.sourceUpdatedAt();
    }

    @Override
    public Instant sourceUpdatedAt(RouteProfile profile) {
        return of(profile).sourceUpdatedAt(profile);
    }

    @Override
    public String sourceName(RouteProfile profile) {
        return of(profile).sourceName(profile);
    }

    public RouteProvider vehicle() {
        return vehicle;
    }

    public RouteProvider walking() {
        return walking;
    }
}
