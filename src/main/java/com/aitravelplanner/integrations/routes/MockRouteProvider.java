package com.aitravelplanner.integrations.routes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * {@link RouteProvider} mock (ADR-E07, TASK-030 FR-T030-3): tất định, không mạng. Khoảng cách = chim bay × 1,3; đi bộ
 * 5 km/h, xe máy và ô tô 24 km/h; đường vẽ 2 điểm.
 */
public class MockRouteProvider implements RouteProvider {

    public static final String DATA_VERSION = "mock";
    private static final double EARTH_RADIUS_M = 6_371_000;
    private static final double DETOUR = 1.3;

    @Override
    public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                             RouteProfile profile) {
        double meters = haversine(fromLat.doubleValue(), fromLng.doubleValue(), toLat.doubleValue(),
                toLng.doubleValue()) * DETOUR;
        double metersPerSecond = (profile == RouteProfile.PEDESTRIAN ? 5.0 : 24.0) / 3.6;
        int m = (int) Math.round(meters);
        int s = (int) Math.round(meters / metersPerSecond);
        String line = Polyline.encode(List.of(
                new long[]{scale(fromLat), scale(fromLng)}, new long[]{scale(toLat), scale(toLng)}));
        return RouteResult.available(s, m, line);
    }

    private static long scale(BigDecimal degrees) {
        return degrees.movePointRight(5).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
    }

    static double haversine(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    @Override
    public String dataVersion() {
        return DATA_VERSION;
    }

    @Override
    public Instant sourceUpdatedAt() {
        return null;
    }
}
