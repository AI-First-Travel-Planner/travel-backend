package com.aitravelplanner.integrations.routes;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Chặng đi bộ ước lượng khi không có Valhalla (TASK-031 FR-T031-3; ADR-E05 sửa 09/12/2026 S10): đường chim bay × 1,3,
 * 5 km/h. Không gọi mạng, không có đường vẽ, không lưu đệm.
 */
public class EstimatedWalkingProvider implements RouteProvider {

    public static final String SOURCE_NAME = "Ước lượng theo đường chim bay";
    public static final String DATA_VERSION = "estimate";
    private static final double DETOUR = 1.3;
    private static final double METERS_PER_SECOND = 5.0 / 3.6;

    @Override
    public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                             RouteProfile profile) {
        if (profile != RouteProfile.PEDESTRIAN) {
            throw new IllegalArgumentException("walking estimate only: " + profile);
        }
        int meters = (int) Math.round(MockRouteProvider.haversine(fromLat.doubleValue(), fromLng.doubleValue(),
                toLat.doubleValue(), toLng.doubleValue()) * DETOUR);
        int seconds = (int) Math.round(meters / METERS_PER_SECOND);
        return RouteResult.estimated(seconds, meters);
    }

    @Override
    public String dataVersion() {
        return DATA_VERSION;
    }

    @Override
    public Instant sourceUpdatedAt() {
        return null;
    }

    @Override
    public String sourceName(RouteProfile profile) {
        return SOURCE_NAME;
    }
}
