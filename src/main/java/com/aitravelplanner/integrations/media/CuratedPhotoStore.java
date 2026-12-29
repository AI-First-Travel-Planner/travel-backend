package com.aitravelplanner.integrations.media;

import com.aitravelplanner.integrations.places.PhotoDownloader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Đưa ảnh do đội chọn vào kho và xoá khỏi kho (ADR-E11 mục 10, 11), dùng chung cho lệnh nạp ảnh địa điểm (TASK-115) và
 * ảnh điểm đến (TASK-174). Ảnh không thuộc tài khoản nào, không có dòng trong bảng {@code media}.
 */
@Component
public class CuratedPhotoStore {

    private static final Logger log = LoggerFactory.getLogger(CuratedPhotoStore.class);

    /** Cỡ ảnh ở kho. {@code uploaded}: vừa tải lên trong lần gọi này. */
    public record Stored(int width, int height, boolean uploaded) {
    }

    private final MediaStorage storage;
    private final PhotoDownloader downloader;
    private final String root;

    public CuratedPhotoStore(MediaStorage storage, PhotoDownloader downloader,
                             @Value("${app.media.folder:afp-dev}") String root) {
        this.storage = storage;
        this.downloader = downloader;
        this.root = root.replaceAll("^/+|/+$", "");
    }

    /** Kho giả mất ảnh khi tiến trình kết thúc ⇒ lệnh không nạp vào đó. */
    public boolean isTemporary() {
        return storage instanceof MockMediaStorage;
    }

    /** Mã ảnh theo mã băm của {@code imageUrl}, nên lần chạy lại dùng tiếp ảnh đã có. */
    public String publicId(String folder, String imageUrl) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(imageUrl.getBytes(StandardCharsets.UTF_8));
            return root + "/" + folder + "/" + HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Ảnh đã có ở kho thì dùng lại, chưa có thì tải từ {@code imageUrl} rồi đẩy lên.
     *
     * @throws PhotoDownloader.DownloadException không tải được ảnh gốc
     * @throws MediaStoreUnavailableException    kho không nhận hoặc không đọc được cỡ ảnh
     */
    public Stored ensure(String publicId, String imageUrl) {
        Optional<StoredImage> found = storage.find(publicId);
        StoredImage image = found.orElseGet(() -> storage.upload(publicId, downloader.download(imageUrl)));
        if (image.width() == null || image.height() == null) {
            throw new MediaStoreUnavailableException("kho không đọc được cỡ ảnh " + publicId);
        }
        return new Stored(image.width(), image.height(), found.isEmpty());
    }

    /** Xoá ảnh ở kho; trả mã ảnh kho chưa xoá được. */
    public List<String> delete(Collection<String> publicIds) {
        List<String> notDeleted = new ArrayList<>();
        for (String publicId : publicIds) {
            try {
                storage.delete(publicId);
            } catch (MediaStoreUnavailableException e) {
                log.warn("curated photo not deleted from store publicId={}: {}", publicId, e.getMessage());
                notDeleted.add(publicId);
            }
        }
        return notDeleted;
    }
}
