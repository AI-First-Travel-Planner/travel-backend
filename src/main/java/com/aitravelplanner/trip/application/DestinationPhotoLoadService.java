package com.aitravelplanner.trip.application;

import com.aitravelplanner.integrations.media.CuratedPhotoStore;
import com.aitravelplanner.trip.domain.Destination;
import com.aitravelplanner.trip.domain.DestinationPhoto;
import com.aitravelplanner.trip.persistence.DestinationPhotoStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Kiểm và nạp ảnh điểm đến (TASK-174 FR-T174-2 → 4, ADR-E11 mục 11). Mọi ảnh vào kho trước, ngoài giao dịch; CSDL chỉ
 * ghi khi đủ ảnh; ảnh không còn dùng xoá ở kho sau khi commit.
 */
@Service
public class DestinationPhotoLoadService {

    static final String FOLDER = "destinations";

    /**
     * @param uploaded   số ảnh tải mới vào kho lần này
     * @param deleted    số ảnh đã xoá ở kho
     * @param notDeleted mã ảnh không còn dùng nhưng kho chưa xoá được
     */
    public record LoadResult(Map<String, Integer> photosByDestination, int uploaded, int deleted,
                             List<String> notDeleted) {
    }

    /** Tệp hoặc ảnh không đạt; CSDL giữ nguyên. */
    public static final class LoadRejectedException extends RuntimeException {
        private final transient List<String> issues;

        LoadRejectedException(List<String> issues) {
            super(issues.size() + " lỗi");
            this.issues = List.copyOf(issues);
        }

        public List<String> issues() {
            return issues;
        }
    }

    private final DestinationService destinations;
    private final DestinationPhotoStore photos;
    private final CuratedPhotoStore store;
    private final TransactionTemplate tx;

    public DestinationPhotoLoadService(DestinationService destinations, DestinationPhotoStore photos,
                                       CuratedPhotoStore store, TransactionTemplate tx) {
        this.destinations = destinations;
        this.photos = photos;
        this.store = store;
        this.tx = tx;
    }

    public boolean storageIsTemporary() {
        return store.isTemporary();
    }

    public List<String> validate(DestinationPhotoFile file) {
        return file.validate(destinations.all().stream().map(Destination::code).collect(Collectors.toSet()));
    }

    public LoadResult load(DestinationPhotoFile file) {
        List<String> issues = validate(file);
        if (!issues.isEmpty()) {
            throw new LoadRejectedException(issues);
        }
        Map<String, CuratedPhotoStore.Stored> stored = storeAll(file);

        Map<String, UUID> ids = destinations.all().stream().collect(Collectors.toMap(Destination::code, Destination::id));
        Map<UUID, List<DestinationPhoto>> next = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (DestinationPhotoFile.Entry e : file.photos()) {
            String publicId = store.publicId(FOLDER, e.imageUrl());
            CuratedPhotoStore.Stored image = stored.get(publicId);
            next.computeIfAbsent(ids.get(e.destination()), k -> new ArrayList<>())
                    .add(new DestinationPhoto(publicId, image.width(), image.height(), e.author().trim(), e.license(),
                            e.licenseUrl(), e.sourceUrl()));
            counts.merge(e.destination(), 1, Integer::sum);
        }

        Set<String> unused = new LinkedHashSet<>();
        tx.executeWithoutResult(s -> {
            photos.lock();
            photos.all().values().forEach(list -> list.forEach(p -> unused.add(p.publicId())));
            photos.replaceAll(next);
        });
        unused.removeAll(stored.keySet());

        List<String> notDeleted = store.delete(unused);
        return new LoadResult(counts, (int) stored.values().stream().filter(CuratedPhotoStore.Stored::uploaded).count(),
                unused.size() - notDeleted.size(), notDeleted);
    }

    /**
     * Đưa đủ ảnh vào kho và kiểm cỡ. Có ảnh không đạt ⇒ từ chối cả tệp. Ảnh không đạt mà vừa tải thì xoá ở kho ngay, để
     * ảnh sau tải lỗi cũng không bỏ sót nó; không xoá được thì
     * báo mã ảnh, vì lần chạy sau thấy ảnh có sẵn sẽ không xoá nữa.
     */
    private Map<String, CuratedPhotoStore.Stored> storeAll(DestinationPhotoFile file) {
        Map<String, CuratedPhotoStore.Stored> stored = new HashMap<>();
        List<String> issues = new ArrayList<>();
        for (DestinationPhotoFile.Entry e : file.photos()) {
            String publicId = store.publicId(FOLDER, e.imageUrl());
            if (stored.containsKey(publicId)) {
                continue;
            }
            CuratedPhotoStore.Stored image = store.ensure(publicId, e.imageUrl());
            stored.put(publicId, image);
            if (!DestinationPhoto.isLargeLandscape(image.width(), image.height())) {
                issues.add(e.destination() + " · imageUrl · phải là ảnh ngang, rộng từ " + DestinationPhoto.MIN_WIDTH_PX
                        + " px, nhận " + image.width() + "×" + image.height() + ": " + e.imageUrl());
                if (image.uploaded()) {
                    store.delete(List.of(publicId)).forEach(id -> issues.add(
                            e.destination() + " · imageUrl · chưa xoá được ở kho, cần xoá tay: " + id));
                }
            }
        }
        if (!issues.isEmpty()) {
            throw new LoadRejectedException(issues);
        }
        return stored;
    }
}
