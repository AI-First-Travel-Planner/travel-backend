package com.aitravelplanner.place.api.dto;

import com.aitravelplanner.place.domain.Place;

import java.util.List;

/** {@code PlaceDetail} ({@code place-api.md} v0.4 §3.5). {@code introduction}, {@code phone} là {@code null}, {@code photos} rỗng khi chưa có. */
public record PlaceDetailResponse(PlaceResponse place, Introduction introduction, String phone,
                                  List<PhotoResponse> photos) {

    public record Introduction(String text, String sourceUrl) {
    }

    public static PlaceDetailResponse from(Place p) {
        return new PlaceDetailResponse(PlaceResponse.from(p), p.introduction() == null ? null
                : new Introduction(p.introduction().text(), p.introduction().sourceUrl()), p.phone(),
                p.photos().stream().map(PhotoResponse::from).toList());
    }
}
