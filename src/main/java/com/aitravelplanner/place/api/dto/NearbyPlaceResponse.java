package com.aitravelplanner.place.api.dto;

import com.aitravelplanner.place.application.PlaceService;

/** {@code NearbyPlace} ({@code place-api.md} v0.2 §3.6). Khoảng cách đường chim bay, làm tròn tới mét. */
public record NearbyPlaceResponse(PlaceResponse place, int distanceMeters) {

    public static NearbyPlaceResponse from(PlaceService.Nearby n) {
        return new NearbyPlaceResponse(PlaceResponse.from(n.place()), n.distanceMeters());
    }
}
