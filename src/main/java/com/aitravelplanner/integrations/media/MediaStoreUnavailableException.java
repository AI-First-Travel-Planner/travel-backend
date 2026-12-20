package com.aitravelplanner.integrations.media;

/** Kho ảnh không trả lời hoặc trả lỗi không phải "không có". Message không chứa khoá, chữ ký, URL ký. */
public class MediaStoreUnavailableException extends RuntimeException {

    public MediaStoreUnavailableException(String message) {
        super(message);
    }
}
