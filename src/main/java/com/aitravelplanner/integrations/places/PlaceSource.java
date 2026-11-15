package com.aitravelplanner.integrations.places;

import com.aitravelplanner.place.domain.Place;

import java.util.List;
import java.util.UUID;

/**
 * Adapter nguồn dữ liệu địa điểm (INT-02, architecture §5). Chỉ có bản mock tới khi ADR-E04 {@code Accepted}
 * (ADR-E07 mock-first). Module nghiệp vụ không gọi trực tiếp — đi qua {@code PlaceService} (rule 03 luật 4).
 */
public interface PlaceSource {

    /** Mọi địa điểm của một điểm đến; điểm đến không có dữ liệu ⇒ danh sách rỗng. */
    List<Place> placesOf(UUID destinationId);
}
