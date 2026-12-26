package com.aitravelplanner.integrations.media;

import java.time.Instant;
import java.util.Optional;

/**
 * Adapter kho ảnh (ADR-E11 mục 7): bản thật Cloudinary, bản giả trong bộ nhớ. Chỉ lớp này biết kho; module
 * {@code media} chỉ thấy {@code publicId} và kết quả đã chuẩn hoá.
 */
public interface MediaStorage {

    /** Ảnh mẫu dùng để thử từ chối khi kiểm nội dung giả: bản lưu đúng 7 × 7 px (TASK-070 FR-T070-5). */
    int REJECT_SAMPLE_SIZE = 7;

    /**
     * Ký tham số tải một ảnh (ADR-E11 mục 2). Không gọi kho.
     *
     * @param moderate thêm yêu cầu kiểm nội dung của kho vào tham số ký
     */
    SignedUpload signUpload(String publicId, Instant timestamp, boolean moderate);

    /**
     * Ký lại {@code fields} đã ký trước đó (thiếu {@code signature}) — cùng tham số ⇒ cùng chữ ký. Dùng khi phát lại
     * §2.1 vì chữ ký không được lưu ({@code media-api.md} §3.4).
     */
    String resign(java.util.Map<String, String> fields);

    /**
     * Tải ảnh do đội dự án chọn lên kho bằng tham số đã ký (ADR-E11 mục 10), không kiểm nội dung. Đã có ⇒ giữ bản cũ.
     * Chỉ lệnh vận hành dùng; ảnh của người dùng đi thẳng từ App.
     *
     * @throws MediaStoreUnavailableException kho không nhận
     */
    StoredImage upload(String publicId, byte[] bytes);

    /**
     * Đọc tài nguyên đã tải.
     *
     * @return rỗng khi kho chưa có tài nguyên
     * @throws MediaStoreUnavailableException kho không đọc được
     */
    Optional<StoredImage> find(String publicId);

    /**
     * Xoá tài nguyên cùng các bản biến đổi, kèm xoá cache CDN. Không có ⇒ coi như đã xoá.
     *
     * @throws MediaStoreUnavailableException kho không xoá được, cần thử lại
     */
    void delete(String publicId);

    /** URL ký để xem ảnh; {@code thumbnail} ⇒ bản nhỏ. Không lưu lâu, không log. */
    String deliveryUrl(String publicId, boolean thumbnail);
}
