package com.aitravelplanner.place.application;

import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MediaStoreUnavailableException;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.integrations.media.StoredImage;
import com.aitravelplanner.integrations.places.PhotoDownloader;
import com.aitravelplanner.place.application.PlaceFileValidator.Issue;
import com.aitravelplanner.place.application.PlaceLoadService.LoadRejectedException;
import com.aitravelplanner.place.persistence.PlacePhotoStore;
import com.aitravelplanner.place.persistence.PlaceStore;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.domain.Destination;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Kiểm và nạp ảnh địa điểm (TASK-115 FR-T115-3 → 5, ADR-E11 mục 10). Mọi ảnh vào kho trước, ngoài giao dịch; CSDL chỉ
 * ghi khi đủ ảnh; ảnh không còn dùng xoá ở kho sau khi commit. Mã ảnh theo mã băm của {@code imageUrl} nên lần chạy
 * lại dùng tiếp ảnh đã có. Ảnh không thuộc tài khoản nào, không có dòng trong bảng {@code media}.
 */
@Service
public class PlacePhotoLoadService {

    private static final Logger log = LoggerFactory.getLogger(PlacePhotoLoadService.class);

    /**
     * @param uploaded   số ảnh tải mới vào kho lần này
     * @param deleted    số ảnh đã xoá ở kho
     * @param notDeleted mã ảnh không còn dùng nhưng kho chưa xoá được
     */
    public record LoadResult(String destination, int places, int photos, int uploaded, int deleted,
                             List<String> notDeleted) {
    }

    private record Size(int width, int height) {
    }

    private final DestinationService destinations;
    private final PlaceStore places;
    private final PlacePhotoStore photos;
    private final MediaStorage storage;
    private final PhotoDownloader downloader;
    private final TransactionTemplate tx;
    private final String folder;

    public PlacePhotoLoadService(DestinationService destinations, PlaceStore places, PlacePhotoStore photos,
                                 MediaStorage storage, PhotoDownloader downloader, TransactionTemplate tx,
                                 @Value("${app.media.folder:afp-dev}") String folder) {
        this.destinations = destinations;
        this.places = places;
        this.photos = photos;
        this.storage = storage;
        this.downloader = downloader;
        this.tx = tx;
        this.folder = folder.replaceAll("^/+|/+$", "");
    }

    /** Kho giả mất ảnh khi tiến trình kết thúc ⇒ lệnh không nạp vào đó. */
    public boolean storageIsTemporary() {
        return storage instanceof MockMediaStorage;
    }

    public List<Issue> validate(PlacePhotoFile file) {
        return file.validate(destinations.all().stream().map(Destination::code).collect(Collectors.toSet()));
    }

    public LoadResult load(PlacePhotoFile file) {
        List<Issue> issues = validate(file);
        if (!issues.isEmpty()) {
            throw new LoadRejectedException(issues);
        }
        UUID destinationId = destinations.all().stream().filter(d -> d.code().equals(file.destination())).findFirst()
                .orElseThrow().id();
        placeIds(destinationId, file);

        Map<String, Size> known = new HashMap<>();
        photos.photosOf(destinationId).forEach(r -> known.put(r.publicId(), new Size(r.width(), r.height())));
        int uploaded = 0;
        for (PlacePhotoFile.Entry e : file.photos()) {
            String publicId = publicId(e.imageUrl());
            if (known.containsKey(publicId)) {
                continue;
            }
            Optional<StoredImage> stored = storage.find(publicId);
            if (stored.isEmpty()) {
                stored = Optional.of(storage.upload(publicId, downloader.download(e.imageUrl())));
                uploaded++;
            }
            known.put(publicId, size(publicId, stored.get()));
        }

        Set<String> unused = new LinkedHashSet<>();
        List<PlacePhotoStore.Row> rows = tx.execute(s -> {
            places.lockDestination(destinationId);
            List<PlacePhotoStore.Row> next = rows(file, placeIds(destinationId, file), known);
            photos.photosOf(destinationId).forEach(r -> unused.add(r.publicId()));
            photos.replace(destinationId, next);
            unused.removeAll(photos.inUse(unused));
            return next;
        });

        List<String> notDeleted = new ArrayList<>();
        for (String publicId : unused) {
            try {
                storage.delete(publicId);
            } catch (MediaStoreUnavailableException e) {
                log.warn("place photo not deleted from store publicId={}: {}", publicId, e.getMessage());
                notDeleted.add(publicId);
            }
        }
        return new LoadResult(file.destination(),
                (int) rows.stream().map(PlacePhotoStore.Row::placeId).distinct().count(), rows.size(), uploaded,
                unused.size() - notDeleted.size(), notDeleted);
    }

    /** Địa điểm theo {@code sourceRef}; thiếu địa điểm nào ⇒ từ chối cả tệp. */
    private Map<String, UUID> placeIds(UUID destinationId, PlacePhotoFile file) {
        Map<String, UUID> ids = places.idsBySourceRef(destinationId);
        List<Issue> missing = file.photos().stream().map(PlacePhotoFile.Entry::sourceRef).distinct()
                .filter(ref -> !ids.containsKey(ref))
                .map(ref -> new Issue(ref, "sourceRef", "chưa có địa điểm này, nạp dữ liệu địa điểm trước")).toList();
        if (!missing.isEmpty()) {
            throw new LoadRejectedException(missing);
        }
        return ids;
    }

    private List<PlacePhotoStore.Row> rows(PlacePhotoFile file, Map<String, UUID> ids, Map<String, Size> sizes) {
        Map<UUID, Integer> next = new HashMap<>();
        List<PlacePhotoStore.Row> out = new ArrayList<>();
        for (PlacePhotoFile.Entry e : file.photos()) {
            UUID placeId = ids.get(e.sourceRef());
            int position = next.merge(placeId, 1, Integer::sum) - 1;
            String publicId = publicId(e.imageUrl());
            Size size = sizes.get(publicId);
            out.add(new PlacePhotoStore.Row(placeId, position, publicId, size.width(), size.height(),
                    e.author().trim(), e.license(), e.licenseUrl(), e.sourceUrl()));
        }
        return out;
    }

    private static Size size(String publicId, StoredImage image) {
        if (image.width() == null || image.height() == null) {
            throw new MediaStoreUnavailableException("kho không đọc được cỡ ảnh " + publicId);
        }
        return new Size(image.width(), image.height());
    }

    private String publicId(String imageUrl) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(imageUrl.getBytes(StandardCharsets.UTF_8));
            return folder + "/places/" + HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
