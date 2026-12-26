package com.aitravelplanner.integrations.media;

import com.aitravelplanner.common.api.ApiPaths;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Kho ảnh giả trong bộ nhớ ({@code media-api.md} §5, ADR-E07). Nhận tệp ở {@link ApiPaths#MOCK_MEDIA_UPLOAD} với cùng
 * luật như kho thật: chữ ký đúng, {@code timestamp} không quá 1 giờ, tối đa 10.485.760 byte, không ghi đè. Tệp mở đầu
 * bằng byte {@code MOCKREJECT} được coi là ảnh mẫu từ chối 7 × 7 px. Mất hết khi khởi động lại.
 */
public class MockMediaStorage implements MediaStorage {

    public static final String API_KEY = "000000000000000";
    static final String API_SECRET = "mock-media-secret";
    public static final long MAX_BYTES = 10_485_760L;
    /** Tổng byte giữ trong bộ nhớ; đầy ⇒ từ chối tệp mới (kho giả chạy trên staging cũng không làm đầy RAM). */
    static final long MAX_TOTAL_BYTES = 200L * 1024 * 1024;
    static final Duration SIGNATURE_TTL = Duration.ofHours(1);
    private static final byte[] REJECT_MARKER = "MOCKREJECT".getBytes(StandardCharsets.US_ASCII);

    /** Kết quả nhận tệp, map sang HTTP ở đường nhận tệp giả như Cloudinary. */
    public enum Receive { STORED, KEPT_EXISTING, BAD_SIGNATURE, MISSING_FILE, TOO_LARGE, STORE_FULL }

    private record Entry(StoredImage image, byte[] bytes, String token) {
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final AtomicInteger failDeletes = new AtomicInteger();
    private final Clock clock;
    private final String baseUrl;

    /** @param baseUrl gốc URL công khai của Backend; trống ⇒ lấy từ request đang chạy */
    public MockMediaStorage(Clock clock, String baseUrl) {
        this.clock = clock;
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
    }

    @Override
    public SignedUpload signUpload(String publicId, Instant timestamp, boolean moderate) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("allowed_formats", CloudinaryMediaStorage.ALLOWED_FORMATS);
        fields.put("overwrite", "false");
        fields.put("public_id", publicId);
        fields.put("timestamp", Long.toString(timestamp.getEpochSecond()));
        fields.put("transformation", CloudinaryMediaStorage.INCOMING_TRANSFORMATION);
        fields.put("type", "authenticated");
        String signature = CloudinarySigning.signParams(fields, API_SECRET);
        fields.put("api_key", API_KEY);
        fields.put("signature", signature);
        return new SignedUpload(base() + ApiPaths.MOCK_MEDIA_UPLOAD, "POST", "file", Map.copyOf(fields));
    }

    /** Đường nhận tệp giả gọi vào đây. */
    public Receive receive(Map<String, String> fields, byte[] bytes) {
        String signature = fields.get("signature");
        String ts = fields.get("timestamp");
        String publicId = fields.get("public_id");
        if (signature == null || ts == null || publicId == null || !API_KEY.equals(fields.get("api_key"))
                || !"false".equals(fields.get("overwrite")) || !"authenticated".equals(fields.get("type"))
                || !signature.equals(CloudinarySigning.signParams(fields, API_SECRET))) {
            return Receive.BAD_SIGNATURE;
        }
        Instant now = clock.instant();
        try {
            Instant signedAt = Instant.ofEpochSecond(Long.parseLong(ts));
            if (Duration.between(signedAt, now).compareTo(SIGNATURE_TTL) > 0) {
                return Receive.BAD_SIGNATURE;
            }
        } catch (NumberFormatException e) {
            return Receive.BAD_SIGNATURE;
        }
        if (bytes == null || bytes.length == 0) {
            return Receive.MISSING_FILE;
        }
        if (bytes.length > MAX_BYTES) {
            return Receive.TOO_LARGE;
        }
        if (entries.containsKey(publicId)) {
            return Receive.KEPT_EXISTING;
        }
        long total = entries.values().stream().mapToLong(e -> e.bytes().length).sum();
        if (total + bytes.length > MAX_TOTAL_BYTES) {
            return Receive.STORE_FULL;
        }
        int[] size = dimensions(bytes);
        StoredImage image = new StoredImage("jpg", bytes.length, size[0], size[1], now, false,
                StoredImage.Moderation.NONE);
        Entry previous = entries.putIfAbsent(publicId, new Entry(image, bytes, UUID.randomUUID().toString()));
        return previous == null ? Receive.STORED : Receive.KEPT_EXISTING;
    }

    private static int[] dimensions(byte[] bytes) {
        if (bytes.length >= REJECT_MARKER.length
                && Arrays.equals(bytes, 0, REJECT_MARKER.length, REJECT_MARKER, 0, REJECT_MARKER.length)) {
            return new int[]{REJECT_SAMPLE_SIZE, REJECT_SAMPLE_SIZE};
        }
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
            if (img != null) {
                return new int[]{img.getWidth(), img.getHeight()};
            }
        } catch (IOException | RuntimeException unreadable) {
            // kho giả dễ dãi: byte bất kỳ vẫn nhận
        }
        return new int[]{1024, 768};
    }

    @Override
    public StoredImage upload(String publicId, byte[] bytes) {
        Receive result = receive(signUpload(publicId, clock.instant(), false).fields(), bytes);
        if (result != Receive.STORED && result != Receive.KEPT_EXISTING) {
            throw new MediaStoreUnavailableException("mock store upload " + result);
        }
        return find(publicId).orElseThrow();
    }

    @Override
    public Optional<StoredImage> find(String publicId) {
        return Optional.ofNullable(entries.get(publicId)).map(Entry::image);
    }

    @Override
    public String resign(Map<String, String> fields) {
        return CloudinarySigning.signParams(fields, API_SECRET);
    }

    @Override
    public void delete(String publicId) {
        if (failDeletes.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new MediaStoreUnavailableException("mock store delete failure");
        }
        entries.remove(publicId);
    }

    @Override
    public String deliveryUrl(String publicId, boolean thumbnail) {
        Entry e = entries.get(publicId);
        String token = e == null ? "missing" : e.token();
        return base() + ApiPaths.MOCK_MEDIA_FILE.replace("{token}", token) + (thumbnail ? "?thumb=1" : "");
    }

    /** Byte ảnh theo mã trong URL xem giả. */
    public Optional<byte[]> file(String token) {
        return entries.values().stream().filter(e -> e.token().equals(token)).findFirst().map(Entry::bytes);
    }

    // --- dùng trong test ---

    /** Đặt sẵn tài nguyên như kho báo lại (thử các nhánh kiểm của §2.2). */
    public void put(String publicId, StoredImage image) {
        entries.put(publicId, new Entry(image, new byte[0], UUID.randomUUID().toString()));
    }

    public boolean contains(String publicId) {
        return entries.containsKey(publicId);
    }

    /** {@code n} lần xoá tiếp theo báo lỗi tạm. */
    public void failNextDeletes(int n) {
        failDeletes.set(n);
    }

    public void clear() {
        entries.clear();
        failDeletes.set(0);
    }

    private String base() {
        if (!baseUrl.isEmpty()) {
            return baseUrl;
        }
        if (RequestContextHolder.getRequestAttributes() != null) {
            return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        }
        return "http://localhost:8080";
    }
}
