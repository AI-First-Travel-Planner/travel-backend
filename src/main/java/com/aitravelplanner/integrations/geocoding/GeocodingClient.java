package com.aitravelplanner.integrations.geocoding;

import java.util.List;
import java.util.Optional;

/**
 * Tìm điểm đến theo tên (rule 03 luật 1, ADR-E05 Mapbox, ADR-E07 mock-first).
 *
 * <p>Điều khoản Mapbox Geocoding: kết quả <em>temporary</em> chỉ để hiển thị, không được lưu; muốn lưu phải gọi với
 * {@code permanent=true} (journal 2026-11-04-destination-search-osm — chưa spike, rule 02).
 * Chỉ gửi chữ người dùng gõ; không gửi vị trí người dùng.
 */
public interface GeocodingClient {

    /** Ghi vào {@code destination.source}: {@code mapbox} | {@code mock}. */
    String source();

    /** Gợi ý khi gõ — temporary, <strong>không được lưu</strong>. Lỗi ⇒ {@link GeocodingException}. */
    List<GeocodedPlace> search(String query, int limit);

    /**
     * Geocode lại với {@code permanent=true} để được phép lưu, chọn đúng kết quả có {@code providerRef}.
     * Không thấy ⇒ rỗng. Lỗi ⇒ {@link GeocodingException}.
     */
    Optional<GeocodedPlace> resolveForStorage(String query, String providerRef);
}
