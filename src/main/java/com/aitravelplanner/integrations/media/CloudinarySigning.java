package com.aitravelplanner.integrations.media;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Ký theo luật Cloudinary, không dùng SDK (ADR-E11 mục 8 đường 1). Hàm thuần, test bằng giá trị tính độc lập.
 * <ul>
 *   <li>Tham số API: bỏ {@code file}, {@code cloud_name}, {@code resource_type}, {@code api_key}, {@code signature};
 *       sắp xếp theo tên, nối {@code name=value} bằng {@code &}, thêm {@code api_secret} ở cuối, SHA-256 hex.</li>
 *   <li>URL xem: chuỗi ký = {@code <biến đổi>/<public_id>.jpg} (không có phiên bản) + secret, SHA-256, base64 an toàn
 *       URL, 8 ký tự đầu (32 ký tự bị kho trả 401), đặt dạng {@code s--…--} sau kiểu phát.</li>
 * </ul>
 */
public final class CloudinarySigning {

    private static final Set<String> NOT_SIGNED = Set.of("file", "cloud_name", "resource_type", "api_key", "signature");

    private CloudinarySigning() {
    }

    public static String signParams(Map<String, String> params, String apiSecret) {
        StringBuilder sb = new StringBuilder();
        new TreeMap<>(params).forEach((k, v) -> {
            if (NOT_SIGNED.contains(k) || v == null || v.isEmpty()) {
                return;
            }
            if (!sb.isEmpty()) {
                sb.append('&');
            }
            sb.append(k).append('=').append(v.replace("&", "%26"));
        });
        return HexFormat.of().formatHex(sha256(sb + apiSecret));
    }

    /** URL ký của ảnh {@code type=authenticated}, định dạng {@code jpg}; {@code transformation} có thể null. */
    public static String deliveryUrl(String cloudName, String apiSecret, String transformation, String publicId) {
        String source = publicId + ".jpg";
        String toSign = transformation == null || transformation.isEmpty() ? source : transformation + "/" + source;
        String sig = Base64.getUrlEncoder().encodeToString(sha256(toSign + apiSecret)).substring(0, 8);
        String t = transformation == null || transformation.isEmpty() ? "" : transformation + "/";
        return "https://res.cloudinary.com/" + cloudName + "/image/authenticated/s--" + sig + "--/" + t + "v1/" + source;
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
