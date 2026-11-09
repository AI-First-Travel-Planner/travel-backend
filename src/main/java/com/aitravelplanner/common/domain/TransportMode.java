package com.aitravelplanner.common.domain;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Optional;

/**
 * Enum {@code TransportMode} dùng chung GĐ1 ({@code account-api.md} §3.3, BRULE-ATP-32).
 * Liên tỉnh: plane, train, coach, private_car · Nội thành: walking, motorbike, taxi_ride_hailing, private_car.
 */
public enum TransportMode {
    PLANE("plane"),
    TRAIN("train"),
    COACH("coach"),
    PRIVATE_CAR("private_car"),
    WALKING("walking"),
    MOTORBIKE("motorbike"),
    TAXI_RIDE_HAILING("taxi_ride_hailing");

    private final String value;

    TransportMode(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public static Optional<TransportMode> parse(String value) {
        for (TransportMode m : values()) {
            if (m.value.equals(value)) {
                return Optional.of(m);
            }
        }
        return Optional.empty();
    }
}
