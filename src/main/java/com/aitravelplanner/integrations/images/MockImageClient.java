package com.aitravelplanner.integrations.images;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Bản mock tất định của {@link ImageClient} (ADR-E07): ảnh SVG nhúng ghi chữ "ảnh mẫu" — hiển thị được trên trình
 * duyệt, không gọi mạng. Điểm đến luôn có ảnh; place chỉ có ảnh khi có mã Wikidata/Commons (giống bản thật).
 */
public class MockImageClient implements ImageClient {

    @Override
    public String source() {
        return "mock";
    }

    @Override
    public Optional<ImageInfo> forDestination(String name, BigDecimal latitude, BigDecimal longitude) {
        return Optional.of(sample());
    }

    @Override
    public Map<String, ImageInfo> forPlaces(List<ImageRef> refs) {
        Map<String, ImageInfo> out = new LinkedHashMap<>();
        for (ImageRef ref : refs) {
            if (ref.wikidataId() != null || ref.commonsFile() != null) {
                out.put(ref.key(), sample());
            }
        }
        return out;
    }

    private static ImageInfo sample() {
        String svg = "<svg xmlns='http://www.w3.org/2000/svg' width='800' height='450'>"
                + "<rect width='800' height='450' fill='#d8ece4'/>"
                + "<text x='400' y='235' font-family='sans-serif' font-size='36' text-anchor='middle' fill='#2f6f57'>"
                + "Ảnh mẫu (mock)</text></svg>";
        String uri = "data:image/svg+xml," + URLEncoder.encode(svg, StandardCharsets.UTF_8).replace("+", "%20");
        return new ImageInfo(uri, null, "Ảnh mẫu (mock)", "mock", null);
    }
}
