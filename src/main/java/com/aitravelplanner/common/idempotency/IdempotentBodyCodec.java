package com.aitravelplanner.common.idempotency;

/**
 * Đổi body trước khi lưu làm kết quả idempotency và khi phát lại, cho response có phần không được lưu (vd chữ ký tải
 * ảnh, {@code media-api.md} §3.4 — TASK-070). Bean Spring; chọn qua {@link Idempotent#codec()}.
 */
public interface IdempotentBodyCodec {

    /** Body sẽ lưu; bỏ phần bí mật. {@code null} ⇒ không có body. */
    String forStorage(String body);

    /** Body phát lại; dựng lại phần đã bỏ. */
    String forReplay(String body);

    /** Mặc định: lưu và phát lại nguyên văn. */
    final class Identity implements IdempotentBodyCodec {
        @Override
        public String forStorage(String body) {
            return body;
        }

        @Override
        public String forReplay(String body) {
            return body;
        }
    }
}
