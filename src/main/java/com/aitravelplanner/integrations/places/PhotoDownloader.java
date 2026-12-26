package com.aitravelplanner.integrations.places;

/** Tải tệp ảnh gốc để nạp vào kho (ADR-E11 mục 10). Chỉ lệnh {@code load-photos} dùng; API không gọi ra trang nguồn. */
public interface PhotoDownloader {

    /** Ảnh lớn hơn bị từ chối, bằng giới hạn một tệp của kho. */
    int MAX_BYTES = 10_485_760;

    /** @throws DownloadException không tải được, không phải ảnh, hoặc quá {@link #MAX_BYTES} */
    byte[] download(String url);

    final class DownloadException extends RuntimeException {
        public DownloadException(String message) {
            super(message);
        }
    }
}
