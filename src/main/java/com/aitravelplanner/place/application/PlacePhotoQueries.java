package com.aitravelplanner.place.application;

import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.persistence.PlaceStore;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Ảnh địa điểm theo mã nguồn {@code source_ref}, cho module khác mượn ảnh (TASK-218). */
@Component
public class PlacePhotoQueries {

    private final PlaceStore store;
    private final PlaceService places;

    public PlacePhotoQueries(PlaceStore store, PlaceService places) {
        this.store = store;
        this.places = places;
    }

    /** Nơi không có, đã ẩn hoặc chưa có ảnh ⇒ không có khoá. */
    public Map<String, List<Place.Photo>> bySourceRef(Collection<String> sourceRefs) {
        Map<String, UUID> ids = store.idsBySourceRefs(sourceRefs);
        Map<UUID, Place> found = places.activePlaces(ids.values());
        Map<String, List<Place.Photo>> out = new HashMap<>();
        ids.forEach((ref, id) -> {
            Place place = found.get(id);
            if (place != null && !place.photos().isEmpty()) {
                out.put(ref, place.photos());
            }
        });
        return out;
    }
}
