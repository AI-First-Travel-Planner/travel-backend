package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.trip.application.DestinationPhotoService.SignedPhoto;
import com.aitravelplanner.trip.domain.Destination;

import java.util.List;
import java.util.UUID;

/** {@code Destination} của {@code trip-api.md} §3.1. {@code coverPhoto} là bản thu nhỏ của ảnh đầu. */
public record DestinationResponse(UUID id, String code, String name, String timezone,
                                  List<DestinationPhotoResponse> photos, DestinationPhotoResponse coverPhoto,
                                  Coordinates coordinates) {

    public record Coordinates(double lat, double lng) {
    }

    public static DestinationResponse from(Destination d, List<SignedPhoto> photos) {
        Destination.Coordinates c = d.coordinates();
        return new DestinationResponse(d.id(), d.code(), d.name(), d.timezone(),
                photos.stream().map(DestinationPhotoResponse::large).toList(),
                photos.isEmpty() ? null : DestinationPhotoResponse.thumbnail(photos.getFirst()),
                c == null ? null : new Coordinates(c.lat(), c.lng()));
    }
}
