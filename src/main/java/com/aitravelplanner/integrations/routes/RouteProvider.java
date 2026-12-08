package com.aitravelplanner.integrations.routes;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Cổng tính tuyến (INT-03, ADR-E05 sửa 08/12/2026 S1, sửa 09/12/2026 S9–S13): bản thật Valhalla tự dựng hoặc Vietmap
 * cho xe kèm đi bộ Valhalla/ước lượng ({@link ModalRouteProvider}), bản mock tất định (ADR-E07). Chỉ module
 * {@code routing} gọi.
 */
public interface RouteProvider {

    /** {@code Leg.source.name} của Valhalla và mock (NFR-ATP-05; ODbL §4.3 — dữ liệu từ OpenStreetMap). */
    String OSM_SOURCE_NAME = "OpenStreetMap (Valhalla)";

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

    /** Phiên bản dữ liệu của nguồn phục vụ {@code profile} (khoá lưu đệm, nhận diện nguồn lỗi trong job). */
    default String dataVersion(RouteProfile profile) {
        return dataVersion();
    }

    default Instant sourceUpdatedAt(RouteProfile profile) {
        return sourceUpdatedAt();
    }

    /** {@code Leg.source.name} của nguồn phục vụ {@code profile} (TASK-031 FR-T031-6). */
    default String sourceName(RouteProfile profile) {
        return OSM_SOURCE_NAME;
    }
}
