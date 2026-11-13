package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.trip.domain.Destination;

import java.util.UUID;

/** {@code Destination} của {@code trip-api.md} §3.1. */
public record DestinationResponse(UUID id, String code, String name, String timezone) {

    public static DestinationResponse from(Destination d) {
        return new DestinationResponse(d.id(), d.code(), d.name(), d.timezone());
    }
}
