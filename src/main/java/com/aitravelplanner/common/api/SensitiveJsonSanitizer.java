package com.aitravelplanner.common.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Bỏ khoá nhạy cảm khỏi JSON trước khi trả cho client (API-21: "không rò prompt/token/PII") — hàm thuần.
 * So khoá không phân biệt hoa thường, bỏ {@code _} và {@code -}: {@code access_token} ≡ {@code accessToken}.
 */
public final class SensitiveJsonSanitizer {

    /** Khoá bị bỏ khi trùng khớp hoàn toàn (toạ độ, vị trí — rule 04 không lưu/không lộ vị trí). */
    private static final Set<String> EXACT = Set.of(
            "lat", "lng", "lon", "latitude", "longitude", "location", "coordinates", "origin", "gps");

    /** Khoá bị bỏ khi chứa một trong các đoạn này. */
    private static final List<String> CONTAINS = List.of(
            "token", "password", "secret", "prompt", "email", "apikey", "authorization");

    private SensitiveJsonSanitizer() {
    }

    /** Trả bản sao đã lọc; {@code null} ⇒ {@code null}. Không sửa node gốc. */
    public static JsonNode sanitize(JsonNode node) {
        if (node == null) {
            return null;
        }
        JsonNode copy = node.deepCopy();
        strip(copy);
        return copy;
    }

    static boolean isSensitive(String key) {
        String k = key.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
        if (EXACT.contains(k)) {
            return true;
        }
        for (String part : CONTAINS) {
            if (k.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private static void strip(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            List<String> drop = new ArrayList<>();
            Iterator<String> names = obj.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                if (isSensitive(name)) {
                    drop.add(name);
                } else {
                    strip(obj.get(name));
                }
            }
            obj.remove(drop);
        } else if (node instanceof ArrayNode arr) {
            arr.forEach(SensitiveJsonSanitizer::strip);
        }
    }
}
