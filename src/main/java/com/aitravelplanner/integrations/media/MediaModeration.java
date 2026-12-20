package com.aitravelplanner.integrations.media;

import java.time.Duration;

/**
 * Kiểm nội dung ảnh (ADR-E11 mục 4, 9): {@code mock} hoặc add-on của Cloudinary. Không có kết quả "đạt vì hết giờ":
 * quá 60 giây là việc của module {@code media}.
 */
public interface MediaModeration {

    enum Verdict { PENDING, PASSED, REJECTED }

    /** Có ký kèm yêu cầu kiểm vào tham số tải lên không. */
    boolean requestedAtUpload();

    /** Khoảng tối thiểu giữa hai lần hỏi cùng một ảnh (Admin API giới hạn lượt gọi). */
    Duration minInterval();

    /**
     * @param elapsed thời gian từ lúc ảnh vào {@code processing}
     * @throws MediaStoreUnavailableException kho không đọc được ⇒ hỏi lại lần sau
     */
    Verdict check(String publicId, int width, int height, Duration elapsed);
}
