package com.aitravelplanner.trip.application;

import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.trip.domain.DestinationPhoto;
import com.aitravelplanner.trip.persistence.DestinationPhotoStore;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Ảnh của danh mục điểm đến kèm URL ký, sinh mỗi lần trả (TASK-174 FR-T174-1, 5). Không gọi kho ảnh. */
@Service
public class DestinationPhotoService {

    /** @param thumbnailUrl bản 320×320 cắt giữa. Hai URL không lưu, không log. */
    public record SignedPhoto(DestinationPhoto photo, String url, String thumbnailUrl) {
    }

    private final DestinationPhotoStore photos;
    private final MediaStorage storage;

    public DestinationPhotoService(DestinationPhotoStore photos, MediaStorage storage) {
        this.photos = photos;
        this.storage = storage;
    }

    /** Một truy vấn cho mọi điểm đến; điểm đến chưa có ảnh ⇒ không có khoá. */
    public Map<UUID, List<SignedPhoto>> byDestination() {
        return photos.all().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                e -> e.getValue().stream().map(p -> new SignedPhoto(p, storage.deliveryUrl(p.publicId(), false),
                        storage.deliveryUrl(p.publicId(), true))).toList()));
    }
}
