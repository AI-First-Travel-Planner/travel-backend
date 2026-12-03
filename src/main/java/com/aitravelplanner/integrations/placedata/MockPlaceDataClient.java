package com.aitravelplanner.integrations.placedata;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Bản mock tất định của {@link PlaceDataClient} (ADR-E07): 8 địa điểm mẫu, toạ độ lệch cố định quanh tâm điểm đến,
 * tên có hậu tố "(mock)" để không nhầm với dữ liệu thật. Dùng cho test và local khi {@code INTEGRATION_PLACES=mock}.
 */
public class MockPlaceDataClient implements PlaceDataClient {

    private record Sample(String name, String type, String category, double dLat, double dLng, String opens,
                          String closes, Long cost) {
    }

    private static final List<Sample> SAMPLES = List.of(
            new Sample("Bảo tàng mẫu (mock)", "ATTRACTION", "museum", 0.004, 0.003, "08:00", "17:00", null),
            new Sample("Công viên mẫu (mock)", "ATTRACTION", "park", -0.006, 0.002, null, null, 0L),
            new Sample("Điểm ngắm cảnh mẫu (mock)", "ATTRACTION", "viewpoint", 0.010, -0.008, null, null, null),
            new Sample("Chùa mẫu (mock)", "ATTRACTION", "place_of_worship", -0.003, -0.009, "06:00", "18:00", 0L),
            new Sample("Núi mẫu (mock)", "ACTIVITY", "peak", 0.020, 0.015, null, null, null),
            new Sample("Chợ mẫu (mock)", "ATTRACTION", "marketplace", 0.001, -0.002, "06:00", "19:00", null),
            new Sample("Quán ăn mẫu (mock)", "RESTAURANT", "restaurant", 0.002, 0.001, "10:00", "21:00", null),
            new Sample("Quán cà phê mẫu (mock)", "RESTAURANT", "cafe", -0.001, 0.003, "07:00", "22:00", null));

    @Override
    public String source() {
        return "mock";
    }

    @Override
    public List<ExternalPlace> fetchAround(BigDecimal latitude, BigDecimal longitude) {
        List<ExternalPlace> out = new ArrayList<>();
        for (int i = 0; i < SAMPLES.size(); i++) {
            Sample s = SAMPLES.get(i);
            out.add(new ExternalPlace("mock/" + (i + 1), s.name(), s.type(), s.category(), null,
                    shift(latitude, s.dLat()), shift(longitude, s.dLng()), s.opens(), s.closes(), s.cost(),
                    s.cost() == null ? null : "mock", null, 0,
                    // Một place có mã Wikidata giả để luồng ảnh chạy được ở chế độ mock (như bản thật: ít place có ảnh)
                    i == 0 ? "Q0" : null, null));
        }
        return out;
    }

    private static BigDecimal shift(BigDecimal base, double delta) {
        return base.add(BigDecimal.valueOf(delta)).setScale(6, RoundingMode.HALF_UP);
    }
}
