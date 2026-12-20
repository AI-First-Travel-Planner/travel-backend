package com.aitravelplanner.integrations.media;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tách {@code CLOUDINARY_URL} dạng {@code cloudinary://<api_key>:<api_secret>@<cloud_name>} (ADR-E11 Việc phát sinh).
 * Lỗi và {@link #toString()} không bao giờ chứa khoá.
 */
public record CloudinaryCredentials(String apiKey, String apiSecret, String cloudName) {

    private static final Pattern URL = Pattern.compile("^cloudinary://([^:@/\\s]+):([^@/\\s]+)@([A-Za-z0-9_-]+)$");

    public static CloudinaryCredentials parse(String url) {
        if (url == null) {
            throw new IllegalStateException("CLOUDINARY_URL is required when INTEGRATION_MEDIA=cloudinary");
        }
        Matcher m = URL.matcher(url.trim());
        if (!m.matches()) {
            throw new IllegalStateException("CLOUDINARY_URL must look like cloudinary://<key>:<secret>@<cloud>");
        }
        return new CloudinaryCredentials(m.group(1), m.group(2), m.group(3));
    }

    @Override
    public String toString() {
        return "CloudinaryCredentials[cloudName=" + cloudName + "]";
    }
}
