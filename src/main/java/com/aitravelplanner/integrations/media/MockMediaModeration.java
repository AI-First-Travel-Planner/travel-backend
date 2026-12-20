package com.aitravelplanner.integrations.media;

import java.time.Duration;

/**
 * Kiểm nội dung giả (Bình chốt 19/12/2026, ADR-E11 mục 4): mất 2 giây; mọi ảnh đạt trừ ảnh mẫu 7 × 7 px. Dùng được cùng
 * kho thật. <b>Không</b> kiểm nội dung thật: prod không khởi động với bản này.
 */
public class MockMediaModeration implements MediaModeration {

    static final Duration DELAY = Duration.ofSeconds(2);

    @Override
    public boolean requestedAtUpload() {
        return false;
    }

    @Override
    public Duration minInterval() {
        return Duration.ZERO;
    }

    @Override
    public Verdict check(String publicId, int width, int height, Duration elapsed) {
        if (elapsed.compareTo(DELAY) < 0) {
            return Verdict.PENDING;
        }
        boolean sample = width == MediaStorage.REJECT_SAMPLE_SIZE && height == MediaStorage.REJECT_SAMPLE_SIZE;
        return sample ? Verdict.REJECTED : Verdict.PASSED;
    }
}
