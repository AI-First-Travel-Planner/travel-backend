package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.trip.application.DestinationPhotoService.SignedPhoto;
import com.aitravelplanner.trip.domain.DestinationPhoto;

/** {@code Photo} ({@code place-api.md} §3.7) của điểm đến ({@code trip-api.md} v0.5 §3.1). {@code url} là URL ký. */
public record DestinationPhotoResponse(String url, int width, int height, String author, String license,
                                       String licenseUrl, String sourceUrl) {

    /** Cạnh bản thu nhỏ ở kho ảnh ({@code MediaStorage.deliveryUrl(…, true)}). */
    private static final int THUMBNAIL_PX = 320;

    static DestinationPhotoResponse large(SignedPhoto s) {
        return of(s.photo(), s.url(), s.photo().width(), s.photo().height());
    }

    public static DestinationPhotoResponse thumbnail(SignedPhoto s) {
        return of(s.photo(), s.thumbnailUrl(), THUMBNAIL_PX, THUMBNAIL_PX);
    }

    private static DestinationPhotoResponse of(DestinationPhoto p, String url, int width, int height) {
        return new DestinationPhotoResponse(url, width, height, p.author(), p.license(), p.licenseUrl(),
                p.sourceUrl());
    }
}
