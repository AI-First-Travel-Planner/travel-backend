package com.aitravelplanner.integrations.images;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Ảnh cho điểm đến và place (rule 03 luật 1, ADR-E07 mock-first; journal 2026-11-04-images-wikimedia-mock-replace).
 * Chỉ trả ảnh gắn đúng đối tượng (bài viết cùng vị trí, mã Wikidata/Commons của chính place) — không có ⇒ rỗng,
 * không lấy ảnh "gần giống". Lỗi nguồn ⇒ rỗng (ảnh là phụ, không được làm hỏng việc nạp place).
 */
public interface ImageClient {

    /** Ghi vào {@code place_image.source}: {@code wikimedia} | {@code mock}. */
    String source();

    Optional<ImageInfo> forDestination(String name, BigDecimal latitude, BigDecimal longitude);

    /** Ảnh theo {@link ImageRef#key()}; ref không có ảnh thì không có trong map. */
    Map<String, ImageInfo> forPlaces(List<ImageRef> refs);
}
