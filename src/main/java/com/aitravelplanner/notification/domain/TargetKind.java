package com.aitravelplanner.notification.domain;

/** {@code TargetKind} ({@code notification-api.md} §3.5). */
public enum TargetKind {

    PLAN_OPTIONS("plan_options"),
    PROFILE("profile"),
    POST("post"),
    CHAT_CONVERSATION("chat_conversation"),
    TRIP_INVITATIONS("trip_invitations"),
    TRIP_MEMBERS("trip_members"),
    TRIP("trip");

    private final String value;

    TargetKind(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static TargetKind fromValue(String value) {
        for (TargetKind k : values()) {
            if (k.value.equals(value)) {
                return k;
            }
        }
        throw new IllegalArgumentException("unknown target kind " + value);
    }
}
