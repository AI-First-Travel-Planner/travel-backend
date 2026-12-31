package com.aitravelplanner.place.api.dto;

import com.aitravelplanner.place.domain.Place;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** {@code Photo} ({@code place-api.md} v0.4 §3.7). {@code url} là URL ký, không lưu, không log. */
public record PhotoResponse(String url, int width, int height, String author, String license, String licenseUrl,
                            String sourceUrl) {

    public static PhotoResponse from(Place.Photo p) {
        return new PhotoResponse(p.url(), p.width(), p.height(), p.author(), p.license(), p.licenseUrl(),
                p.sourceUrl());
    }

    /** Bản thu nhỏ của ảnh đầu, {@code null} khi chưa có ảnh. */
    public static PhotoResponse coverOf(Place p) {
        return p.photos().isEmpty() ? null : thumbnail(p.photos().getFirst());
    }

    public static PhotoResponse thumbnail(Place.Photo f) {
        return new PhotoResponse(f.thumbnailUrl(), Place.Photo.THUMBNAIL_PX, Place.Photo.THUMBNAIL_PX, f.author(),
                f.license(), f.licenseUrl(), f.sourceUrl());
    }

    ObjectNode toJson(ObjectNode out) {
        return out.put("url", url).put("width", width).put("height", height).put("author", author)
                .put("license", license).put("licenseUrl", licenseUrl).put("sourceUrl", sourceUrl);
    }
}
