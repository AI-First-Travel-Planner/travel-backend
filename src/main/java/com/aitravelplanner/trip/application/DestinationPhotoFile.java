package com.aitravelplanner.trip.application;

import com.aitravelplanner.integrations.media.CuratedPhotoRules;
import com.aitravelplanner.trip.domain.DestinationPhoto;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tệp ảnh {@code data/destinations/photos.json} của mọi điểm đến (TASK-174 §5, §6). Ảnh cùng {@code destination} theo
 * thứ tự trong tệp, ảnh đầu là ảnh đại diện.
 */
public record DestinationPhotoFile(List<Entry> photos) {

    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    /** {@code destination} là {@code Destination.code}. */
    public record Entry(String destination, String imageUrl, String author, String license, String licenseUrl,
                        String sourceUrl) {
    }

    /** Đọc JSON chặt: field lạ, sai kiểu, thừa nội dung ⇒ {@link IOException}. */
    public static DestinationPhotoFile read(InputStream in) throws IOException {
        DestinationPhotoFile file = JSON.readValue(in, DestinationPhotoFile.class);
        if (file == null) {
            throw new IOException("tệp rỗng");
        }
        return file;
    }

    /** Lỗi của tệp, rỗng khi đạt. Không gọi mạng, không đọc CSDL. */
    public List<String> validate(Set<String> destinationCodes) {
        if (photos == null) {
            return List.of("(tệp) · photos · bắt buộc");
        }
        List<String> issues = new ArrayList<>();
        Map<String, Set<String>> byDestination = new HashMap<>();
        for (int i = 0; i < photos.size(); i++) {
            Entry e = photos.get(i);
            String line = "photos[" + i + "]";
            if (e == null) {
                issues.add(line + " · photos · phần tử rỗng");
                continue;
            }
            if (e.destination() == null || !destinationCodes.contains(e.destination())) {
                issues.add(line + " · destination · không có trong danh mục điểm đến");
            }
            CuratedPhotoRules.check(e.imageUrl(), e.author(), e.license(), e.licenseUrl(), e.sourceUrl(),
                    (field, reason) -> issues.add(line + " · " + field + " · " + reason));
            Set<String> seen = byDestination.computeIfAbsent(e.destination(), k -> new HashSet<>());
            if (e.imageUrl() != null && !seen.add(e.imageUrl())) {
                issues.add(line + " · imageUrl · trùng trong một điểm đến");
            } else if (seen.size() == DestinationPhoto.MAX_PER_DESTINATION + 1) {
                issues.add(line + " · photos · quá " + DestinationPhoto.MAX_PER_DESTINATION + " ảnh của "
                        + e.destination());
            }
        }
        return issues;
    }
}
