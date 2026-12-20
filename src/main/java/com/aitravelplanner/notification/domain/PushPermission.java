package com.aitravelplanner.notification.domain;

/** {@code PushPermission} ({@code notification-api.md} §3.5): chỉ máy {@code granted} nhận đẩy. */
public enum PushPermission {

    GRANTED("granted"),
    DENIED("denied"),
    UNKNOWN("unknown");

    private final String value;

    PushPermission(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    /** {@code null} khi không khớp. */
    public static PushPermission fromValue(String value) {
        for (PushPermission p : values()) {
            if (p.value.equals(value)) {
                return p;
            }
        }
        return null;
    }
}
