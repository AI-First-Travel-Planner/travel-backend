package com.aitravelplanner.community.api;

import com.aitravelplanner.common.idempotency.IdempotentBodyCodec;
import com.aitravelplanner.community.application.CheckInQueryService;
import com.aitravelplanner.community.application.CommunityProfileService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * Kết quả idempotency của {@code POST /community/posts} lưu <b>không</b> có URL ký ({@code media-api.md} §3.4): ảnh của
 * bài và ảnh đại diện bỏ ra khi lưu, gắn lại ảnh hiện tại khi phát lại; bài đã xoá ⇒ {@code photos = []}.
 */
@Component
public class CheckInBodyCodec implements IdempotentBodyCodec {

    private static final String AVATAR = "avatar";
    private static final String PHOTOS = "photos";

    private final ObjectMapper json;
    private final CommunityProfileService profiles;
    private final CheckInQueryService checkIns;

    public CheckInBodyCodec(ObjectMapper json, CommunityProfileService profiles, CheckInQueryService checkIns) {
        this.json = json;
        this.profiles = profiles;
        this.checkIns = checkIns;
    }

    @Override
    public String forStorage(String body) {
        return edit(body, data -> {
            data.putArray(PHOTOS);
            author(data).putNull(AVATAR);
        });
    }

    @Override
    public String forReplay(String body) {
        return edit(body, data -> {
            data.set(PHOTOS, json.valueToTree(checkIns.photosOf(UUID.fromString(data.path("id").asText()))));
            author(data).set(AVATAR, json.valueToTree(
                    profiles.avatarOf(UUID.fromString(author(data).path("accountId").asText()))));
        });
    }

    private static ObjectNode author(ObjectNode data) {
        return (ObjectNode) data.get("author");
    }

    /** Body lỗi (không có {@code data.author}) giữ nguyên. Không đọc được ⇒ ném lỗi, không bao giờ lưu nhầm URL ký. */
    private String edit(String body, Consumer<ObjectNode> change) {
        if (body == null) {
            return null;
        }
        try {
            JsonNode root = json.readTree(body);
            if (!(root.path("data") instanceof ObjectNode data) || !data.path("author").isObject()) {
                return body;
            }
            change.accept(data);
            return json.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot edit photos in idempotent result", e);
        }
    }
}
