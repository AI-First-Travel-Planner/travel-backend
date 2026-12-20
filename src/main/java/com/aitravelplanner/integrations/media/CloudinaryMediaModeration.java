package com.aitravelplanner.integrations.media;

import java.time.Duration;

/**
 * Kiểm nội dung bằng add-on của Cloudinary (ADR-E11 mục 4, 9 đường 1): ký {@code moderation=aws_rek} lúc tải, rồi hỏi
 * lại Admin API theo lịch, mỗi ảnh tối đa một lần mỗi 5 giây. Cần đăng ký add-on trước khi bật (CQ-ME-05).
 */
public class CloudinaryMediaModeration implements MediaModeration {

    static final Duration INTERVAL = Duration.ofSeconds(5);

    private final MediaStorage storage;

    public CloudinaryMediaModeration(MediaStorage storage) {
        this.storage = storage;
    }

    @Override
    public boolean requestedAtUpload() {
        return true;
    }

    @Override
    public Duration minInterval() {
        return INTERVAL;
    }

    @Override
    public Verdict check(String publicId, int width, int height, Duration elapsed) {
        return storage.find(publicId).map(img -> switch (img.moderation()) {
            case APPROVED -> Verdict.PASSED;
            case REJECTED -> Verdict.REJECTED;
            case PENDING, NONE -> Verdict.PENDING;
        }).orElse(Verdict.PENDING);
    }
}
