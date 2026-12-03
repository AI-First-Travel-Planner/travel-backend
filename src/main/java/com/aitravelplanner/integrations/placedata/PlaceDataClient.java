package com.aitravelplanner.integrations.placedata;

import java.math.BigDecimal;
import java.util.List;

/**
 * Nguồn dữ liệu địa điểm để nạp vào bảng {@code place} (rule 03 luật 1, ADR-E07 mock-first).
 * B-02 / ADR-E04 chưa chốt — OpenStreetMap (Overpass) là lựa chọn tạm (journal 2026-11-04-destination-search-osm).
 * Chỉ gửi toạ độ tâm điểm đến, không bao giờ gửi vị trí người dùng.
 */
public interface PlaceDataClient {

    /** Ghi vào {@code place.data_source}: {@code osm} | {@code mock}. */
    String source();

    /** Địa điểm quanh tâm điểm đến, đã lọc + cắt theo cấu hình. Lỗi nguồn ⇒ {@link PlaceDataException}. */
    List<ExternalPlace> fetchAround(BigDecimal latitude, BigDecimal longitude);
}
