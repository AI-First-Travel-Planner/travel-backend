package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.integrations.media.StoredImage;
import com.aitravelplanner.media.TestMediaHolders;
import com.aitravelplanner.media.application.MediaCleanupJob;
import com.aitravelplanner.media.application.MediaModerationPoller;
import com.aitravelplanner.media.application.MediaStoreDeleter;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.community.AvatarFixtures.ME_AVATAR;
import static com.aitravelplanner.community.AvatarFixtures.media;
import static com.aitravelplanner.community.AvatarFixtures.publicId;
import static com.aitravelplanner.community.AvatarFixtures.putAvatar;
import static com.aitravelplanner.community.AvatarFixtures.readyAvatar;
import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityBlockIT.blockPath;
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-176 · FR-BE-63 · {@code community-api.md} v0.2 §2.1 (avatar), §3.1; {@code media-api.md} v0.1.2 §1.3, §4.
 * {@code mock:user-a} chưa có hồ sơ; {@code mock:user-b} có hồ sơ {@code public}.
 */
@WebLayerTest
class CommunityAvatarIT {

    private static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    private static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    private static final Duration FRESH = Duration.ZERO;
    private static final Duration TWO_DAYS = Duration.ofHours(48);

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    @Autowired
    MediaModerationPoller poller;

    @Autowired
    MediaCleanupJob cleanup;

    @Autowired
    MediaStoreDeleter deleter;

    @Autowired
    TransactionTemplate tx;

    MockMediaStorage store;

    @BeforeEach
    @AfterEach
    void reset() {
        store = (MockMediaStorage) storage;
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        jdbc.update("DELETE FROM media_store_deletion");
        jdbc.update("DELETE FROM media");
        TestData.reset(jdbc);
        seeder.seed();
        store.clear();
        TestMediaHolders.HELD.clear();
    }

    // TC-01: tải ảnh tới ready rồi gắn, chưa có username
    @Test
    void uploadThenAttach_withoutUsername() throws Exception {
        String created = mvc.perform(authed(post(ApiPaths.MEDIA_UPLOADS), TOKEN_USER_A)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"avatar\",\"contentType\":\"image/jpeg\",\"sizeBytes\":1000}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(created, "$.data.mediaId"));
        store.put(JsonPath.read(created, "$.data.upload.fields.public_id"), new StoredImage("jpg", 900, 1024, 1024,
                Instant.now(), false, StoredImage.Moderation.NONE));
        mvc.perform(authed(post(ApiPaths.MEDIA_UPLOAD_COMPLETE.replace("{mediaId}", id.toString())), TOKEN_USER_A)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.data.status").value("processing"));
        mvc.perform(putAvatar(TOKEN_USER_A, id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("MEDIA_NOT_READY"));
        poller.poll(Instant.now().plusSeconds(3));

        ResultActions put = mvc.perform(putAvatar(TOKEN_USER_A, id)).andExpect(status().isOk());
        for (ResultActions r : List.of(put, myProfile(TOKEN_USER_A))) {
            r.andExpect(jsonPath("$.data.accountId").value(USER_A.toString()))
                    .andExpect(jsonPath("$.data.username").value(nullValue()))
                    .andExpect(jsonPath("$.data.profileVisibility").value("private"))
                    .andExpect(jsonPath("$.data.isMe").value(true))
                    .andExpect(jsonPath("$.data.avatar.length()").value(5))
                    .andExpect(jsonPath("$.data.avatar.mediaId").value(id.toString()))
                    .andExpect(jsonPath("$.data.avatar.url").value(startsWith("http")))
                    .andExpect(jsonPath("$.data.avatar.thumbUrl").value(startsWith("http")))
                    .andExpect(jsonPath("$.data.avatar.width").value(1024))
                    .andExpect(jsonPath("$.data.avatar.height").value(1024));
        }
    }

    @Test
    void noAvatar_keyPresentAndNull() throws Exception {
        myProfile(TOKEN_USER_A)
                .andExpect(jsonPath("$.data").value(hasKey("avatar")))
                .andExpect(jsonPath("$.data.avatar").value(nullValue()));
    }

    // TC-02
    @Test
    void sameAvatarAgain_changesNothing() throws Exception {
        UUID a = readyAvatar(jdbc, store, USER_A, FRESH);
        mvc.perform(putAvatar(TOKEN_USER_A, a)).andExpect(status().isOk());
        Instant before = profileUpdatedAt(USER_A);
        mvc.perform(putAvatar(TOKEN_USER_A, a))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar.mediaId").value(a.toString()));
        assertThat(profileUpdatedAt(USER_A)).isEqualTo(before);
        assertThat(released(a)).isFalse();
    }

    // TC-03: khi đang có ảnh ⇒ ảnh giữ nguyên
    @Test
    void invalidMedia_keepsCurrentAvatar() throws Exception {
        UUID current = readyAvatar(jdbc, store, USER_B, FRESH);
        mvc.perform(putAvatar(TOKEN_USER_B, current)).andExpect(status().isOk());
        assertRejections(TOKEN_USER_B, USER_B, USER_A);
        myProfile(TOKEN_USER_B).andExpect(jsonPath("$.data.avatar.mediaId").value(current.toString()));
        assertThat(released(current)).isFalse();
    }

    // TC-03: chưa có hồ sơ ⇒ không để lại dòng
    @Test
    void invalidMedia_leavesNoProfileRow() throws Exception {
        assertRejections(TOKEN_USER_A, USER_A, USER_B);
        assertThat(count("SELECT count(*) FROM community_profile WHERE account_id = ?", USER_A)).isZero();
    }

    // TC-04: hoàn tác về ảnh cũ tải đã lâu, bộ dọn vừa chạy
    @Test
    void undo_afterCleanup_stillWorks() throws Exception {
        UUID a = readyAvatar(jdbc, store, USER_A, TWO_DAYS);
        UUID b = readyAvatar(jdbc, store, USER_A, FRESH);
        mvc.perform(putAvatar(TOKEN_USER_A, a)).andExpect(status().isOk());
        mvc.perform(putAvatar(TOKEN_USER_A, b)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar.mediaId").value(b.toString()));
        cleanup.run(Instant.now());
        mvc.perform(putAvatar(TOKEN_USER_A, a))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar.mediaId").value(a.toString()));
        assertThat(released(a)).isFalse();
        assertThat(released(b)).isTrue();
    }

    // TC-05
    @Test
    void replacedAvatar_removedAfter24Hours_currentKept() throws Exception {
        UUID a = readyAvatar(jdbc, store, USER_A, TWO_DAYS);
        UUID b = readyAvatar(jdbc, store, USER_A, TWO_DAYS);
        mvc.perform(putAvatar(TOKEN_USER_A, a)).andExpect(status().isOk());
        mvc.perform(putAvatar(TOKEN_USER_A, b)).andExpect(status().isOk());
        Instant later = Instant.now().plus(Duration.ofHours(25));
        assertThat(cleanup.run(later)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM media WHERE id = ?", a)).isZero();
        assertThat(count("SELECT count(*) FROM media WHERE id = ?", b)).isEqualTo(1);
        deleter.run(later);
        assertThat(store.contains(publicId(a))).isFalse();
        assertThat(store.contains(publicId(b))).isTrue();
        mvc.perform(putAvatar(TOKEN_USER_A, a)).andExpect(status().isNotFound());
    }

    // TC-06
    @Test
    void deleteTwice_andWithoutProfile() throws Exception {
        mvc.perform(authed(delete(ME_AVATAR), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(USER_A.toString()))
                .andExpect(jsonPath("$.data.avatar").value(nullValue()));
        assertThat(count("SELECT count(*) FROM community_profile WHERE account_id = ?", USER_A)).isZero();

        UUID a = readyAvatar(jdbc, store, USER_A, TWO_DAYS);
        mvc.perform(putAvatar(TOKEN_USER_A, a)).andExpect(status().isOk());
        for (int i = 0; i < 2; i++) {
            mvc.perform(authed(delete(ME_AVATAR), TOKEN_USER_A))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data").value(hasKey("avatar")))
                    .andExpect(jsonPath("$.data.avatar").value(nullValue()));
        }
        assertThat(released(a)).isTrue();
        // Hoàn tác sau khi bỏ
        cleanup.run(Instant.now());
        mvc.perform(putAvatar(TOKEN_USER_A, a)).andExpect(status().isOk());
    }

    // TC-07
    @Test
    void deletingMediaInUse_409() throws Exception {
        UUID a = readyAvatar(jdbc, store, USER_A, FRESH);
        String path = ApiPaths.MEDIA_BY_ID.replace("{mediaId}", a.toString());
        mvc.perform(putAvatar(TOKEN_USER_A, a)).andExpect(status().isOk());
        mvc.perform(authed(delete(path), TOKEN_USER_A))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("MEDIA_IN_USE"));
        mvc.perform(authed(delete(ME_AVATAR), TOKEN_USER_A)).andExpect(status().isOk());
        mvc.perform(authed(delete(path), TOKEN_USER_A)).andExpect(status().isOk());
    }

    // TC-08
    @Test
    void replacingProfile_keepsAvatar() throws Exception {
        UUID a = readyAvatar(jdbc, store, USER_A, FRESH);
        mvc.perform(putAvatar(TOKEN_USER_A, a)).andExpect(status().isOk());
        mvc.perform(authed(put(ApiPaths.COMMUNITY_ME_PROFILE), TOKEN_USER_A).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"An\",\"username\":\"an_avatar\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar.mediaId").value(a.toString()));
        myProfile(TOKEN_USER_A)
                .andExpect(jsonPath("$.data.username").value("an_avatar"))
                .andExpect(jsonPath("$.data.avatar.mediaId").value(a.toString()));
    }

    // TC-09: hồ sơ private vẫn trả ảnh; người gọi đã chặn ⇒ null
    @Test
    void otherViewer_seesAvatar_unlessBlocked() throws Exception {
        UUID a = readyAvatar(jdbc, store, USER_A, FRESH);
        mvc.perform(putAvatar(TOKEN_USER_A, a)).andExpect(status().isOk());
        String path = ApiPaths.COMMUNITY_PROFILE.replace("{accountId}", USER_A.toString());
        mvc.perform(authed(get(path), TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profileVisibility").value("private"))
                .andExpect(jsonPath("$.data.bio").value(nullValue()))
                .andExpect(jsonPath("$.data.avatar.mediaId").value(a.toString()));

        mvc.perform(authed(put(blockPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());
        mvc.perform(authed(get(path), TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isBlocked").value(true))
                .andExpect(jsonPath("$.data").value(hasKey("avatar")))
                .andExpect(jsonPath("$.data.avatar").value(nullValue()));
    }

    // TC-10: hơn một lô ảnh cũ đang được giữ không chặn ảnh bỏ quên phía sau
    @Test
    void cleanup_passesHeldBatch() {
        List<UUID> held = jdbc.queryForList("INSERT INTO media (id, account_id, kind, status, moderation, "
                + "content_type, size_bytes, store_public_id, upload_expires_at, created_at, updated_at) "
                + "SELECT gen_random_uuid(), ?, 'receipt', 'ready', 'not_required', 'image/jpeg', 1, 'held/' || i, "
                + "now(), now() - interval '10 days', now() FROM generate_series(1, 501) i RETURNING id",
                UUID.class, USER_A);
        TestMediaHolders.HELD.addAll(held);
        UUID forgotten = readyAvatar(jdbc, store, USER_A, TWO_DAYS);
        assertThat(cleanup.run(Instant.now())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM media WHERE id = ?", forgotten)).isZero();
        assertThat(count("SELECT count(*) FROM media")).isEqualTo(501);
    }

    // TC-11
    @Test
    void concurrentChanges_oneHeld_othersReleased() throws Exception {
        UUID a = readyAvatar(jdbc, store, USER_A, FRESH);
        mvc.perform(putAvatar(TOKEN_USER_A, a)).andExpect(status().isOk());
        for (int round = 0; round < 5; round++) {
            UUID b = readyAvatar(jdbc, store, USER_A, FRESH);
            UUID c = readyAvatar(jdbc, store, USER_A, FRESH);
            CountDownLatch start = new CountDownLatch(1);
            CompletableFuture<Integer> first = putAsync(b, start);
            CompletableFuture<Integer> second = putAsync(c, start);
            start.countDown();
            assertThat(first.get(20, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(second.get(20, TimeUnit.SECONDS)).isEqualTo(200);
            UUID current = jdbc.queryForObject("SELECT avatar_media_id FROM community_profile WHERE account_id = ?",
                    UUID.class, USER_A);
            assertThat(current).isIn(b, c);
            assertThat(count("SELECT count(*) FROM media WHERE released_at IS NULL")).isEqualTo(1);
            assertThat(released(current)).isFalse();
        }
    }

    // TC-12: bộ dọn chạy khi giao dịch gắn ảnh chưa commit
    @Test
    void cleanupDuringUncommittedAttach_keepsMedia() throws Exception {
        UUID a = readyAvatar(jdbc, store, USER_A, TWO_DAYS);
        tx.executeWithoutResult(s -> {
            try {
                // MockMvc chạy cùng luồng nên dùng chung giao dịch đang mở
                mvc.perform(putAvatar(TOKEN_USER_A, a)).andExpect(status().isOk());
                int removed = CompletableFuture.supplyAsync(() -> cleanup.run(Instant.now())).get(20, TimeUnit.SECONDS);
                assertThat(removed).isZero();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        myProfile(TOKEN_USER_A).andExpect(jsonPath("$.data.avatar.mediaId").value(a.toString()));
    }

    // TC-13
    @Test
    void accountDeletion_removesAvatar() throws Exception {
        UUID c = register(mvc, TOKEN_GOOGLE_NEW);
        UUID a = readyAvatar(jdbc, store, c, TWO_DAYS);
        mvc.perform(putAvatar(TOKEN_GOOGLE_NEW, a)).andExpect(status().isOk());
        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM media WHERE id = ?", a)).isZero();
        deleter.run(Instant.now());
        assertThat(store.contains(publicId(a))).isFalse();
    }

    private void assertRejections(String token, UUID me, UUID other) throws Exception {
        for (String body : List.of("{}", "{\"mediaId\":null}", "{\"mediaId\":12}", "{\"mediaId\":\"abc\"}", "[]")) {
            mvc.perform(putAvatar(token, body))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("mediaId"));
        }
        assertRejected(token, UUID.randomUUID(), 404, "MEDIA_NOT_FOUND");
        assertRejected(token, readyAvatar(jdbc, store, other, FRESH), 404, "MEDIA_NOT_FOUND");
        assertRejected(token, media(jdbc, store, me, "checkin", "ready", null, FRESH), 422, "MEDIA_KIND_MISMATCH");
        assertRejected(token, media(jdbc, store, me, "checkin", "processing", null, FRESH), 422,
                "MEDIA_KIND_MISMATCH");
        assertRejected(token, media(jdbc, store, me, "avatar", "rejected", "moderation_failed", FRESH), 422,
                "MEDIA_REJECTED");
        assertRejected(token, media(jdbc, store, me, "avatar", "rejected", "too_large", FRESH), 409,
                "MEDIA_NOT_READY");
        assertRejected(token, media(jdbc, store, me, "avatar", "awaiting_upload", null, FRESH), 409,
                "MEDIA_NOT_READY");
        assertRejected(token, media(jdbc, store, me, "avatar", "failed", null, FRESH), 409, "MEDIA_NOT_READY");
    }

    private void assertRejected(String token, UUID id, int status, String code) throws Exception {
        mvc.perform(putAvatar(token, id))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.error.code").value(code));
    }

    private CompletableFuture<Integer> putAsync(UUID id, CountDownLatch start) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                start.await();
                return mvc.perform(putAvatar(TOKEN_USER_A, id)).andReturn().getResponse().getStatus();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private ResultActions myProfile(String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_PROFILE), token)).andExpect(status().isOk());
    }

    private Instant profileUpdatedAt(UUID account) {
        return jdbc.queryForObject("SELECT updated_at FROM community_profile WHERE account_id = ?",
                java.sql.Timestamp.class, account).toInstant();
    }

    private boolean released(UUID media) {
        return count("SELECT count(*) FROM media WHERE id = ? AND released_at IS NOT NULL", media) == 1;
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
