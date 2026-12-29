package com.aitravelplanner.place.application;

import com.aitravelplanner.integrations.media.CuratedPhotoRules;
import com.aitravelplanner.place.application.PlaceFileValidator.Issue;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tệp ảnh {@code data/places/photos/<code>.json} của một điểm đến (TASK-115 §5, §6). Ảnh cùng {@code sourceRef} theo
 * thứ tự trong tệp, ảnh đầu là ảnh bìa.
 */
public record PlacePhotoFile(String destination, List<Entry> photos) {

    static final int MAX_PER_PLACE = 5;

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
        CuratedPhotoRules.check(e.imageUrl(), e.author(), e.license(), e.licenseUrl(), e.sourceUrl(),
                (field, reason) -> issues.add(new Issue(ref, field, reason)));
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
