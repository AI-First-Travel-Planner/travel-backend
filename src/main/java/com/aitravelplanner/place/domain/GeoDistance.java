package com.aitravelplanner.place.domain;

import com.aitravelplanner.place.domain.Place.Coordinates;

/** Khoảng cách đường chim bay giữa hai toạ độ (haversine), tính bằng mét. */
public final class GeoDistance {

    private static final double EARTH_RADIUS_METERS = 6_371_000;

    private GeoDistance() {
    }

    public static double meters(Coordinates a, Coordinates b) {
        double lat1 = Math.toRadians(a.lat().doubleValue());
        double lat2 = Math.toRadians(b.lat().doubleValue());
        double dLat = lat2 - lat1;
        double dLng = Math.toRadians(b.lng().doubleValue() - a.lng().doubleValue());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(h)));
    }
}
