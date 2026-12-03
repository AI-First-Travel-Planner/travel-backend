package com.aitravelplanner.integrations.images;

/**
 * Tham chiếu để tìm ảnh của một place.
 *
 * @param key         khoá của bên gọi (vd {@code sourceRef} OSM) — kết quả trả theo khoá này
 * @param wikidataId  mã Wikidata ({@code Q123}) — ảnh lấy từ thuộc tính P18
 * @param commonsFile tên file Commons dạng {@code File:…}
 */
public record ImageRef(String key, String wikidataId, String commonsFile) {
}
