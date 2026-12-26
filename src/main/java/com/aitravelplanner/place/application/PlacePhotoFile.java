package com.aitravelplanner.place.application;

import com.aitravelplanner.place.application.PlaceFileValidator.Issue;

import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Tệp ảnh {@code data/places/photos/<code>.json} của một điểm đến (TASK-115 §5, §6). Ảnh cùng {@code sourceRef} theo
 * thứ tự trong tệp, ảnh đầu là ảnh bìa.
 */
public record PlacePhotoFile(String destination, List<Entry> photos) {

    static final int MAX_PER_PLACE = 5;
    private static final int MAX_AUTHOR = 255;
    private static final int MAX_URL = 1024;
    /** Ảnh gốc và bản thu nhỏ của Wikimedia Commons. */
    private static final Set<String> IMAGE_HOSTS = Set.of("upload.wikimedia.org", "thumb.wikimedia.org");
    private static final Set<String> PAGE_HOSTS = Set.of("commons.wikimedia.org");
    private static final String PUBLIC_DOMAIN = "Public domain";
    /** Giấy phép cho dùng lại (ADR-E11 mục 10). {@code NC}, {@code ND} không khớp. */
    private static final Pattern LICENSE = Pattern.compile("CC0( 1\\.0)?|Public domain|CC BY(-SA)? \\d\\.\\d( [a-z]{2,3})?");

    public record Entry(String sourceRef, String imageUrl, String author, String license, String licenseUrl,
                        String sourceUrl) {
    }

    public static PlacePhotoFile read(InputStream in) throws PlaceFile.ParseException {
        return PlaceFile.read(in, PlacePhotoFile.class);
    }

    /** Lỗi của tệp, rỗng khi đạt. Không gọi mạng, không đọc CSDL. */
    public List<Issue> validate(Set<String> destinationCodes) {
        List<Issue> issues = new ArrayList<>();
        if (destination == null || !destinationCodes.contains(destination)) {
            issues.add(new Issue(null, "destination", "không có trong danh mục điểm đến"));
        }
        if (photos == null) {
            issues.add(new Issue(null, "photos", "bắt buộc"));
            return issues;
        }
        Map<String, Set<String>> byPlace = new HashMap<>();
        for (Entry e : photos) {
            if (e == null) {
                issues.add(new Issue(null, "photos", "phần tử rỗng"));
                continue;
            }
            check(e, issues);
            if (blank(e.sourceRef())) {
                continue;
            }
            Set<String> seen = byPlace.computeIfAbsent(e.sourceRef(), k -> new HashSet<>());
            if (e.imageUrl() != null && !seen.add(e.imageUrl())) {
                issues.add(new Issue(e.sourceRef(), "imageUrl", "trùng trong một địa điểm"));
            } else if (seen.size() == MAX_PER_PLACE + 1) {
                issues.add(new Issue(e.sourceRef(), "photos", "quá " + MAX_PER_PLACE + " ảnh"));
            }
        }
        return issues;
    }

    private static void check(Entry e, List<Issue> issues) {
        String ref = e.sourceRef();
        if (blank(ref)) {
            issues.add(new Issue(null, "sourceRef", "bắt buộc"));
        }
        if (!https(e.imageUrl(), IMAGE_HOSTS)) {
            issues.add(new Issue(ref, "imageUrl", "phải là https ở upload.wikimedia.org hoặc thumb.wikimedia.org"));
        }
        if (!https(e.sourceUrl(), PAGE_HOSTS)) {
            issues.add(new Issue(ref, "sourceUrl", "phải là https ở commons.wikimedia.org"));
        }
        if (blank(e.author()) || e.author().length() > MAX_AUTHOR) {
            issues.add(new Issue(ref, "author", "bắt buộc, tối đa " + MAX_AUTHOR + " ký tự"));
        }
        if (e.license() == null || !LICENSE.matcher(e.license()).matches()) {
            issues.add(new Issue(ref, "license", "chỉ nhận CC0, Public domain, CC BY, CC BY-SA"));
        } else if (e.licenseUrl() == null ? !PUBLIC_DOMAIN.equals(e.license()) : !https(e.licenseUrl(), null)) {
            issues.add(new Issue(ref, "licenseUrl", "phải là https; chỉ Public domain được để trống"));
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static boolean https(String url, Set<String> hosts) {
        if (blank(url) || url.length() > MAX_URL) {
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
