package com.aitravelplanner.integrations.routes;

/** Profile tính tuyến của Valhalla dùng cho chặng nội thành (ADR-E05 sửa 08/12/2026 S2). */
public enum RouteProfile {
    MOTOR_SCOOTER("motor_scooter"),
    PEDESTRIAN("pedestrian"),
    AUTO("auto");

    private final String value;

    RouteProfile(String value) {
        this.value = value;
    }

    /** Tên {@code costing} của Valhalla, cũng là giá trị cột {@code route_cache.profile}. */
    public String value() {
        return value;
    }

    public static RouteProfile fromValue(String value) {
        for (RouteProfile p : values()) {
            if (p.value.equals(value)) {
                return p;
            }
        }
        throw new IllegalArgumentException("unknown route profile " + value);
    }
}
