package com.aitravelplanner.integrations.geocoding;

import java.math.BigDecimal;

/**
 * Một kết quả geocoding (thành phố, tỉnh, khu vực).
 *
 * @param providerRef id ổn định của nhà cung cấp (Mapbox: {@code mapbox_id})
 * @param fullName    tên đầy đủ để hiển thị ("Nha Trang, Khánh Hòa, Việt Nam")
 * @param featureType loại của nhà cung cấp: place · locality · district · region
 * @param countryCode ISO 3166-1 alpha-2, chữ hoa; {@code null} nếu không có
 */
public record GeocodedPlace(String providerRef, String name, String fullName, String featureType, String region,
                            String countryCode, BigDecimal latitude, BigDecimal longitude) {
}
