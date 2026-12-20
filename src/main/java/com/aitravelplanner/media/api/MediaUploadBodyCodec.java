package com.aitravelplanner.media.api;

import com.aitravelplanner.common.idempotency.IdempotentBodyCodec;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * §2.1 lưu kết quả idempotency <b>không</b> có {@code upload.fields.signature} ({@code media-api.md} §3.4: chữ ký không
 * lưu); phát lại thì ký lại từ chính các tham số đã lưu, nên cùng key vẫn nhận cùng {@code upload} (§2.1 "Gọi lại").
 */
@Component
public class MediaUploadBodyCodec implements IdempotentBodyCodec {

    private static final String SIGNATURE = "signature";

    private final ObjectMapper json;
    private final MediaStorage storage;

    public MediaUploadBodyCodec(ObjectMapper json, MediaStorage storage) {
        this.json = json;
        this.storage = storage;
    }

    /** Không đọc được body ⇒ ném lỗi để bản ghi bị bỏ, không bao giờ lưu nhầm chữ ký. */
    @Override
    public String forStorage(String body) {
        String stored = edit(body, fields -> fields.remove(SIGNATURE));
        if (stored != null && stored == body && body.contains("\"" + SIGNATURE + "\"")) {
            throw new IllegalStateException("cannot strip upload signature before storing idempotent result");
        }
        return stored;
    }

    @Override
    public String forReplay(String body) {
        return edit(body, fields -> {
            Map<String, String> params = new LinkedHashMap<>();
            fields.fields().forEachRemaining(e -> params.put(e.getKey(), e.getValue().asText()));
            params.remove(SIGNATURE);
            fields.put(SIGNATURE, storage.resign(params));
        });
    }

    private String edit(String body, java.util.function.Consumer<ObjectNode> change) {
        if (body == null) {
            return null;
        }
        try {
            JsonNode root = json.readTree(body);
            JsonNode fields = root.path("data").path("upload").path("fields");
            if (!(fields instanceof ObjectNode node)) {
                return body;
            }
            change.accept(node);
            return json.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            return body;
        }
    }
}
