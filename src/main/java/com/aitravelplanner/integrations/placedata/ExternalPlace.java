package com.aitravelplanner.integrations.placedata;

import java.math.BigDecimal;

/**
 * Một địa điểm lấy từ nguồn dữ liệu ngoài, đã map sang từ vựng của hệ thống.
 *
 * @param sourceRef     khoá ổn định trong nguồn (OSM: {@code node/123}) — dùng để nạp lại không tạo trùng
 * @param type          ATTRACTION · ACTIVITY · RESTAURANT ({@code PlaceService.PLANNABLE_TYPES})
 * @param category      nhóm chi tiết snake_case (museum, park, cafe…) — dùng khớp sở thích
 * @param opensAt       "HH:mm" mỗi ngày; {@code null} = chưa biết (không đoán)
 * @param estimatedCost VND/người; {@code null} = chưa biết, {@code 0} chỉ khi nguồn ghi rõ miễn phí
 * @param notability    điểm ưu tiên khi phải cắt bớt (có wikidata, wikipedia, giờ mở cửa…)
 * @param wikidataId    mã Wikidata ({@code Q123}) để tìm ảnh; {@code null} nếu không có
 * @param commonsFile   file ảnh Commons ({@code File:…}) ghi sẵn trong nguồn; {@code null} nếu không có
 */
public record ExternalPlace(String sourceRef, String name, String type, String category, String address,
                            BigDecimal latitude, BigDecimal longitude, String opensAt, String closesAt,
                            Long estimatedCost, String priceSource, String providerUrl, int notability,
                            String wikidataId, String commonsFile) {
}
