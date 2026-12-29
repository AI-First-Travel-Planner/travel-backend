package com.aitravelplanner.community.api;

import com.aitravelplanner.common.idempotency.IdempotentBodyCodec;
import com.aitravelplanner.community.application.CommunityProfileService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * Kết quả idempotency của {@code POST …/comments} lưu <b>không</b> có {@code author.avatar} ({@code media-api.md} §3.4:
 * URL ký không lưu); phát lại thì gắn ảnh hiện tại của tác giả ({@code community-api.md} v0.2 §3.2, TASK-177).
 */
@Component
public class CommentBodyCodec implements IdempotentBodyCodec {

    private static final String AVATAR = "avatar";

    private final ObjectMapper json;
    private final CommunityProfileService profiles;

    public CommentBodyCodec(ObjectMapper json, CommunityProfileService profiles) {
        this.json = json;
        this.profiles = profiles;
    }

    @Override
    public String forStorage(String body) {
        return editAuthor(body, author -> author.putNull(AVATAR));
    }

    @Override
    public String forReplay(String body) {
        return editAuthor(body, author -> author.set(AVATAR, json.valueToTree(
                profiles.avatarOf(UUID.fromString(author.path("accountId").asText())))));
    }

    /** Body lỗi (không có {@code data.author}) giữ nguyên. Không đọc được ⇒ ném lỗi, không bao giờ lưu nhầm URL ký. */
    private String editAuthor(String body, Consumer<ObjectNode> change) {
        if (body == null) {
            return null;
        }
        try {
            JsonNode root = json.readTree(body);
            if (!(root.path("data").path("author") instanceof ObjectNode author)) {
                return body;
            }
            change.accept(author);
            return json.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot edit avatar in idempotent result", e);
        }
    }
}
