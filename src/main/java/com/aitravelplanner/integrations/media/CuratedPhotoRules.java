package com.aitravelplanner.integrations.media;

import java.net.URI;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;

/**
 * Luật chung cho một dòng ảnh do đội chọn từ Wikimedia Commons (ADR-E11 mục 10, 11): ảnh địa điểm (TASK-115 §6), ảnh
 * điểm đến (TASK-174 §6). Không gọi mạng.
 */
public final class CuratedPhotoRules {

    private static final int MAX_AUTHOR = 255;
    private static final int MAX_URL = 1024;
    /** Ảnh gốc và bản thu nhỏ của Wikimedia Commons. */
    private static final Set<String> IMAGE_HOSTS = Set.of("upload.wikimedia.org", "thumb.wikimedia.org");
    private static final Set<String> PAGE_HOSTS = Set.of("commons.wikimedia.org");
    private static final String PUBLIC_DOMAIN = "Public domain";
    /** Giấy phép cho dùng lại. {@code NC}, {@code ND} không khớp. */
    private static final Pattern LICENSE = Pattern.compile("CC0( 1\\.0)?|Public domain|CC BY(-SA)? \\d\\.\\d( [a-z]{2,3})?");

    private CuratedPhotoRules() {
    }

    /** @param issue nhận tên field và lý do của từng lỗi */
    public static void check(String imageUrl, String author, String license, String licenseUrl, String sourceUrl,
                             BiConsumer<String, String> issue) {
        if (!https(imageUrl, IMAGE_HOSTS)) {
            issue.accept("imageUrl", "phải là https ở upload.wikimedia.org hoặc thumb.wikimedia.org");
        }
        if (!https(sourceUrl, PAGE_HOSTS)) {
            issue.accept("sourceUrl", "phải là https ở commons.wikimedia.org");
        }
        if (author == null || author.isBlank() || author.length() > MAX_AUTHOR) {
            issue.accept("author", "bắt buộc, tối đa " + MAX_AUTHOR + " ký tự");
        }
        if (license == null || !LICENSE.matcher(license).matches()) {
            issue.accept("license", "chỉ nhận CC0, Public domain, CC BY, CC BY-SA");
        } else if (licenseUrl == null ? !PUBLIC_DOMAIN.equals(license) : !https(licenseUrl, null)) {
            issue.accept("licenseUrl", "phải là https; chỉ Public domain được để trống");
        }
    }

    private static boolean https(String url, Set<String> hosts) {
        if (url == null || url.isBlank() || url.length() > MAX_URL) {
            return false;
        }
        try {
            URI uri = URI.create(url);
            return "https".equals(uri.getScheme()) && uri.getHost() != null
                    && (hosts == null || hosts.contains(uri.getHost()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
