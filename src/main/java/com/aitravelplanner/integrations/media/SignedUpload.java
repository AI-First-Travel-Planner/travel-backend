package com.aitravelplanner.integrations.media;

import java.util.Map;

/**
 * Tham số để app tải thẳng một ảnh lên kho ({@code media-api.md} §3.2). {@code fields} là bí mật ngắn hạn: không log.
 */
public record SignedUpload(String url, String method, String fileField, Map<String, String> fields) {

    @Override
    public String toString() {
        return "SignedUpload[url=" + url + ", fields=<redacted>]";
    }
}
