package com.aitravelplanner.integrations.routes;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Cổng tính tuyến (INT-03, ADR-E05 sửa 08/12/2026 S1): bản thật Valhalla tự dựng, bản mock tất định (ADR-E07).
 * Chỉ module {@code routing} gọi.
 */
public interface RouteProvider {

    /**
     * @return có tuyến hoặc {@link RouteResult#noRoute()}
     * @throws RouteUnavailableException khi dịch vụ không trả lời được
     */
    RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                      RouteProfile profile);

    /** Phiên bản dữ liệu tuyến (Valhalla + mốc bản trích OSM); đổi ⇒ kết quả lưu đệm cũ không còn đọc (S4). */
    String dataVersion();

    /** Mốc dữ liệu nguồn cho {@code Leg.source.updatedAt}; {@code null} khi không có. */
    Instant sourceUpdatedAt();
}
