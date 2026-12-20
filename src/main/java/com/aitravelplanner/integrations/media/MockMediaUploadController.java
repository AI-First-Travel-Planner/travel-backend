package com.aitravelplanner.integrations.media;

import com.aitravelplanner.common.api.ApiPaths;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Đường nhận tệp giả thay Cloudinary khi {@code INTEGRATION_MEDIA=mock} ({@code media-api.md} §5). Trả mã như kho thật:
 * {@code 200} nhận, {@code 401} sai chữ ký hoặc quá 1 giờ, {@code 400} thiếu tệp hoặc quá 10 MB. Không bọc envelope
 * vì app không đọc nội dung lỗi của kho (§2.1 quy tắc 2).
 */
@RestController
@ConditionalOnProperty(name = "app.integration.media.mode", havingValue = "mock", matchIfMissing = true)
public class MockMediaUploadController {

    private final MediaStorage storage;

    public MockMediaUploadController(MediaStorage storage) {
        this.storage = storage;
    }

    @PostMapping(path = ApiPaths.MOCK_MEDIA_UPLOAD, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> upload(@RequestParam Map<String, String> fields,
                                                      @RequestParam(name = "file", required = false) MultipartFile file)
            throws IOException {
        if (!(storage instanceof MockMediaStorage mock)) {
            return ResponseEntity.notFound().build();
        }
        Map<String, String> params = new HashMap<>(fields);
        params.remove("file");
        byte[] bytes = file == null ? null : file.getBytes();
        return switch (mock.receive(params, bytes)) {
            case STORED, KEPT_EXISTING -> ResponseEntity.ok(Map.of("public_id", params.get("public_id")));
            case BAD_SIGNATURE -> error(HttpStatus.UNAUTHORIZED, "Invalid Signature");
            case MISSING_FILE -> error(HttpStatus.BAD_REQUEST, "Missing required parameter - file");
            case TOO_LARGE -> error(HttpStatus.BAD_REQUEST, "File size too large");
            case STORE_FULL -> error(HttpStatus.BAD_REQUEST, "Mock storage is full");
        };
    }

    @GetMapping(ApiPaths.MOCK_MEDIA_FILE)
    public ResponseEntity<byte[]> file(@PathVariable String token) {
        if (!(storage instanceof MockMediaStorage mock)) {
            return ResponseEntity.notFound().build();
        }
        return mock.file(token)
                .map(b -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .contentType(MediaType.APPLICATION_OCTET_STREAM).body(b))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", Map.of("message", message)));
    }
}
