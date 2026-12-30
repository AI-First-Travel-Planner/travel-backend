package com.aitravelplanner.community;

import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.integrations.media.StoredImage;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Ảnh dựng thẳng trong CSDL và kho giả cho test ảnh đại diện (TASK-176, TASK-177). */
final class AvatarFixtures {

    static final String ME_AVATAR = "/api/app/v1/community/me/profile/avatar";

    private AvatarFixtures() {
    }

    /** Ảnh {@code avatar} đã {@code ready}, tạo cách đây {@code age}. */
    static UUID readyAvatar(JdbcTemplate jdbc, MockMediaStorage store, UUID account, Duration age) {
        return media(jdbc, store, account, "avatar", "ready", null, age);
    }

    static UUID media(JdbcTemplate jdbc, MockMediaStorage store, UUID account, String kind, String status,
                      String rejection, Duration age) {
        UUID id = UuidV7.next();
        String publicId = publicId(id);
        Instant created = Instant.now().minus(age);
        boolean ready = status.equals("ready");
        jdbc.update("INSERT INTO media (id, account_id, kind, status, moderation, rejection_reason, failure_reason, "
                        + "content_type, size_bytes, width, height, store_public_id, upload_expires_at, created_at, "
                        + "ready_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, 'image/jpeg', 1000, ?, ?, ?, ?, ?, ?, ?)",
                id, account, kind, status, ready ? "passed" : "pending", rejection,
                status.equals("failed") ? "moderation_timeout" : null, ready ? 640 : null, ready ? 480 : null,
                publicId, ts(created.plus(Duration.ofMinutes(15))), ts(created), ready ? ts(created) : null,
                ts(created));
        store.put(publicId, new StoredImage("jpg", 1000, 640, 480, created, false, StoredImage.Moderation.NONE));
        return id;
    }

    static String publicId(UUID media) {
        return "test/" + media;
    }

    static MockHttpServletRequestBuilder putAvatar(String token, UUID media) {
        return putAvatar(token, "{\"mediaId\":\"" + media + "\"}");
    }

    static MockHttpServletRequestBuilder putAvatar(String token, String body) {
        return authed(put(ME_AVATAR), token).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static java.sql.Timestamp ts(Instant i) {
        return java.sql.Timestamp.from(i);
    }
}
