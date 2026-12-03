package com.aitravelplanner.integrations.geocoding;

import com.aitravelplanner.common.text.TextFold;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Bản mock tất định của {@link GeocodingClient} (ADR-E07): danh sách cố định một số thành phố du lịch Việt Nam với toạ
 * độ trung tâm, khớp tên không phân biệt dấu. Dùng cho test và local khi {@code INTEGRATION_MAPS=mock}.
 */
public class MockGeocodingClient implements GeocodingClient {

    public static final String NHA_TRANG_REF = "mock.place.nha-trang";

    private static GeocodedPlace city(String slug, String name, String region, String lat, String lng) {
        String full = region == null ? name + ", Việt Nam" : name + ", " + region + ", Việt Nam";
        return new GeocodedPlace("mock.place." + slug, name, full, "place", region, "VN", new BigDecimal(lat),
                new BigDecimal(lng));
    }

    static final List<GeocodedPlace> CITIES = List.of(
            city("da-lat", "Đà Lạt", "Lâm Đồng", "11.940400", "108.458300"),
            city("nha-trang", "Nha Trang", "Khánh Hòa", "12.238800", "109.196700"),
            city("da-nang", "Đà Nẵng", null, "16.054400", "108.202200"),
            city("hoi-an", "Hội An", "Quảng Nam", "15.880100", "108.338000"),
            city("hue", "Huế", "Thừa Thiên Huế", "16.463700", "107.590900"),
            city("ha-noi", "Hà Nội", null, "21.028500", "105.854200"),
            city("ho-chi-minh", "Thành phố Hồ Chí Minh", null, "10.776900", "106.700900"),
            city("phu-quoc", "Phú Quốc", "Kiên Giang", "10.289900", "103.984000"),
            city("sa-pa", "Sa Pa", "Lào Cai", "22.336400", "103.843800"),
            city("vung-tau", "Vũng Tàu", "Bà Rịa – Vũng Tàu", "10.346000", "107.084300"),
            city("ha-long", "Hạ Long", "Quảng Ninh", "20.951700", "107.080000"));

    @Override
    public String source() {
        return "mock";
    }

    @Override
    public List<GeocodedPlace> search(String query, int limit) {
        return CITIES.stream().filter(c -> TextFold.contains(c.name(), query)).limit(limit).toList();
    }

    @Override
    public Optional<GeocodedPlace> resolveForStorage(String query, String providerRef) {
        return CITIES.stream().filter(c -> c.providerRef().equals(providerRef)).findFirst();
    }
}
