package com.aitravelplanner.trip.domain;

import com.fasterxml.jackson.annotation.JsonValue;

/** Vai trò trong chuyến ({@code collab-api.md} §1.2, §3.6). */
public enum MemberRole {

    OWNER("owner"),
    EDITOR("editor"),
    VIEWER("viewer"),
    /** Người chưa có tài khoản, chỉ có tên. */
    NAMED_ONLY("named_only");

    private final String value;

    MemberRole(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public boolean canEditItinerary() {
        return this == OWNER || this == EDITOR;
    }

    /** Vai trò Trưởng nhóm trao cho người khác được: {@code editor}, {@code viewer}. */
    public boolean isAssignable() {
        return this == EDITOR || this == VIEWER;
    }

    public static MemberRole fromValue(String value) {
        for (MemberRole r : values()) {
            if (r.value.equals(value)) {
                return r;
            }
        }
        throw new IllegalArgumentException("unknown member role");
    }
}
