package com.aitravelplanner.chat.api;

import com.aitravelplanner.chat.application.ChatService;
import com.aitravelplanner.common.idempotency.IdempotentBodyCodec;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Function;

/**
 * Kết quả idempotency của gửi tin chỉ lưu id: không lưu chữ, không lưu URL ký ({@code media-api.md} §3.4). Phát lại thì
 * dựng tin theo trạng thái hiện tại ({@code chat-api.md} §2.5).
 */
@Component
public class ChatMessageBodyCodec implements IdempotentBodyCodec {

    private static final String DATA = "data";
    private static final String ID = "id";
    private static final String CONVERSATION = "conversationId";
    private static final String SENDER = "senderId";

    private final ObjectMapper json;
    private final ChatService service;

    public ChatMessageBodyCodec(ObjectMapper json, ChatService service) {
        this.json = json;
        this.service = service;
    }

    @Override
    public String forStorage(String body) {
        return edit(body, data -> json.createObjectNode().put(ID, data.path(ID).asText())
                .put(CONVERSATION, data.path(CONVERSATION).asText())
                .put(SENDER, data.path("sender").path("accountId").asText()));
    }

    @Override
    public String forReplay(String body) {
        return edit(body, data -> json.valueToTree(service.replay(UUID.fromString(data.path(CONVERSATION).asText()),
                UUID.fromString(data.path(ID).asText()), UUID.fromString(data.path(SENDER).asText()))));
    }

    /** Body lỗi (không có {@code data}) giữ nguyên. Không đọc được ⇒ ném lỗi, không bao giờ lưu nhầm chữ của tin. */
    private String edit(String body, Function<ObjectNode, JsonNode> change) {
        if (body == null) {
            return null;
        }
        try {
            JsonNode root = json.readTree(body);
            if (!(root instanceof ObjectNode envelope) || !(root.path(DATA) instanceof ObjectNode data)) {
                return body;
            }
            envelope.set(DATA, change.apply(data));
            return json.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot edit message in idempotent result", e);
        }
    }
}
