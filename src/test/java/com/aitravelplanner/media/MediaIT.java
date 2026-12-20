package com.aitravelplanner.media;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.integrations.media.StoredImage;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-070 · {@code media-api.md} v0.1.1 §2.1–2.4, §5; ADR-E11 mục 2–7. Kho giả trong bộ nhớ, kiểm nội dung giả. Bộ
 * hỏi kết quả kiểm, bộ xoá ở kho, bộ dọn được gọi trực tiếp với mốc thời gian.
 */
@WebLayerTest
class MediaIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MediaStorage storage;

    @Autowired
    MediaModerationPoller poller;

    @Autowired
    MediaStoreDeleter deleter;

    @Autowired
    MediaCleanupJob cleanup;

    MockMediaStorage store;

    @BeforeEach
    void setUp() {
        store = (MockMediaStorage) storage;
        reset();
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM media_store_deletion");
        jdbc.update("DELETE FROM media");
        TestData.reset(jdbc);
        store.clear();
        TestMediaHolders.HELD.clear();
    }

    // TC-01: xin chữ ký; receipt không kiểm; gọi lại cùng key ⇒ cùng mediaId, cùng upload
    @Test
    void requestUpload() throws Exception {
        String key = UUID.randomUUID().toString();
        String first = requestUpload(TOKEN_USER_A, "avatar", "image/jpeg", 2483201, key)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.kind").value("avatar"))
                .andExpect(jsonPath("$.data.status").value("awaiting_upload"))
                .andExpect(jsonPath("$.data.moderation").value("pending"))
                .andExpect(jsonPath("$.data.rejectionReason").isEmpty())
                .andExpect(jsonPath("$.data.failureReason").isEmpty())
                .andExpect(jsonPath("$.data.contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.data.sizeBytes").value(2483201))
                .andExpect(jsonPath("$.data.url").isEmpty())
                .andExpect(jsonPath("$.data.readyAt").isEmpty())
                .andExpect(jsonPath("$.data.upload.method").value("POST"))
                .andExpect(jsonPath("$.data.upload.fileField").value("file"))
                .andExpect(jsonPath("$.data.upload.url").value(startsWith("http")))
                .andExpect(jsonPath("$.data.upload.fields.signature").exists())
                .andExpect(jsonPath("$.data.upload.fields.type").value("authenticated"))
                .andExpect(jsonPath("$.data.upload.fields.overwrite").value("false"))
                .andExpect(jsonPath("$.data.upload.expiresAt").exists())
                .andReturn().getResponse().getContentAsString();
        String mediaId = JsonPath.read(first, "$.data.mediaId");
        String publicId = JsonPath.read(first, "$.data.upload.fields.public_id");
        assertThat(publicId).contains(MockAccountIds.USER_A.toString()).endsWith(mediaId);
        Instant created = Instant.parse(JsonPath.read(first, "$.data.createdAt"));
        Instant expires = Instant.parse(JsonPath.read(first, "$.data.upload.expiresAt"));
        assertThat(Duration.between(created, expires)).isEqualTo(Duration.ofMinutes(15));

        String again = requestUpload(TOKEN_USER_A, "avatar", "image/jpeg", 2483201, key)
                .andExpect(status().isCreated())
                .andExpect(header().string(IdempotencyInterceptor.REPLAYED_HEADER, "true"))
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(again, "$.data.mediaId")).isEqualTo(mediaId);
        assertThat((String) JsonPath.read(again, "$.data.upload.fields.signature"))
                .isEqualTo(JsonPath.read(first, "$.data.upload.fields.signature"));
        // §3.4: chữ ký không lưu, kể cả trong bản ghi idempotency
        String signature = JsonPath.read(first, "$.data.upload.fields.signature");
        assertThat(count("SELECT count(*) FROM idempotency_key WHERE response_body LIKE ?", "%" + signature + "%"))
                .isZero();

        requestUpload(TOKEN_USER_A, "receipt", "image/png", 1000, UUID.randomUUID().toString())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.moderation").value("not_required"));
        assertThat(count("SELECT count(*) FROM media")).isEqualTo(2);
    }

    // TC-02: kiểm đầu vào §2.1
    @Test
    void requestUploadValidation() throws Exception {
        mvc.perform(withKey(authed(post(ApiPaths.MEDIA_UPLOADS), TOKEN_USER_A))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"poster\",\"sizeBytes\":0}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field")
                        .value(hasItems("kind", "contentType", "sizeBytes")));
        mvc.perform(withKey(authed(post(ApiPaths.MEDIA_UPLOADS), TOKEN_USER_A))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contentType\":\"image/jpeg\",\"sizeBytes\":\"12\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field").value(hasItems("kind", "sizeBytes")));
        requestUpload(TOKEN_USER_A, "avatar", "application/pdf", 1000, UUID.randomUUID().toString())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("MEDIA_TYPE_UNSUPPORTED"));
        requestUpload(TOKEN_USER_A, "avatar", "image/jpeg", 10485761, UUID.randomUUID().toString())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("MEDIA_TOO_LARGE"));
        requestUpload(TOKEN_USER_A, "avatar", "image/heic", 10485760, UUID.randomUUID().toString())
                .andExpect(status().isCreated());
        mvc.perform(authed(post(ApiPaths.MEDIA_UPLOADS), TOKEN_USER_A).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"avatar\",\"contentType\":\"image/jpeg\",\"sizeBytes\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_IDEMPOTENCY_KEY_REQUIRED"));
    }

    // TC-03: luồng đủ với ảnh avatar: tải lên đường giả → báo xong → 2 giây → ready
    @Test
    void fullFlowModerated() throws Exception {
        Upload up = newUpload(TOKEN_USER_A, "avatar");
        upload(up, png(640, 480)).andExpect(status().isOk());

        Instant before = Instant.now();
        complete(up.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("processing"))
                .andExpect(jsonPath("$.data.moderation").value("pending"))
                .andExpect(jsonPath("$.data.upload").doesNotExist())
                .andExpect(jsonPath("$.data.contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.data.url").isEmpty());

        poller.poll(before.plusMillis(500));
        getMedia(up.mediaId(), TOKEN_USER_A).andExpect(jsonPath("$.data.status").value("processing"));

        poller.poll(Instant.now().plusSeconds(3));
        getMedia(up.mediaId(), TOKEN_USER_A)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ready"))
                .andExpect(jsonPath("$.data.moderation").value("passed"))
                .andExpect(jsonPath("$.data.width").value(640))
                .andExpect(jsonPath("$.data.height").value(480))
                .andExpect(jsonPath("$.data.url").value(startsWith("http")))
                .andExpect(jsonPath("$.data.thumbUrl").value(startsWith("http")))
                .andExpect(jsonPath("$.data.readyAt").exists())
                .andExpect(jsonPath("$.data.upload").doesNotExist());
    }

    // TC-04: receipt không kiểm ⇒ ready ngay
    @Test
    void receiptReadyImmediately() throws Exception {
        Upload up = newUpload(TOKEN_USER_A, "receipt");
        upload(up, png(100, 200)).andExpect(status().isOk());
        complete(up.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ready"))
                .andExpect(jsonPath("$.data.moderation").value("not_required"))
                .andExpect(jsonPath("$.data.width").value(100))
                .andExpect(jsonPath("$.data.height").value(200))
                .andExpect(jsonPath("$.data.url").value(startsWith("http")));
    }

    // TC-05: báo xong trước khi tải ⇒ 409 không lưu idempotency; tải xong gọi lại cùng key ⇒ 200
    @Test
    void completeBeforeUploadIsNotStored() throws Exception {
        Upload up = newUpload(TOKEN_USER_A, "receipt");
        String key = UUID.randomUUID().toString();
        complete(up.mediaId(), TOKEN_USER_A, key)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("MEDIA_UPLOAD_MISSING"));
        upload(up, png(10, 10)).andExpect(status().isOk());
        complete(up.mediaId(), TOKEN_USER_A, key)
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(IdempotencyInterceptor.REPLAYED_HEADER))
                .andExpect(jsonPath("$.data.status").value("ready"));
        // Lần ba cùng key ⇒ phát lại 200
        complete(up.mediaId(), TOKEN_USER_A, key)
                .andExpect(status().isOk())
                .andExpect(header().string(IdempotencyInterceptor.REPLAYED_HEADER, "true"));
    }

    // TC-06: tải sau expiresAt ⇒ xoá ở kho, 409
    @Test
    void uploadedAfterExpiry() throws Exception {
        Upload up = newUpload(TOKEN_USER_A, "avatar");
        store.put(up.publicId(), new StoredImage("jpg", 5000, 300, 300, up.expiresAt().plusSeconds(1), false,
                StoredImage.Moderation.NONE));
        complete(up.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("MEDIA_UPLOAD_MISSING"));
        deleter.run(Instant.now());
        assertThat(store.contains(up.publicId())).isFalse();
        getMedia(up.mediaId(), TOKEN_USER_A).andExpect(jsonPath("$.data.status").value("awaiting_upload"));
    }

    // TC-07: còn GPS, sai định dạng, quá cỡ, không đọc được
    @Test
    void storeChecks() throws Exception {
        Instant now = Instant.now();
        assertOutcome(new StoredImage("jpg", 5000, 300, 300, now, true, StoredImage.Moderation.NONE),
                "failed", null, "gps_strip_failed");
        assertOutcome(new StoredImage("png", 5000, 300, 300, now, false, StoredImage.Moderation.NONE),
                "rejected", "unsupported_type", null);
        assertOutcome(new StoredImage("jpg", 10485761, 300, 300, now, false, StoredImage.Moderation.NONE),
                "rejected", "too_large", null);
        assertOutcome(new StoredImage("jpg", 5000, null, null, now, false, StoredImage.Moderation.NONE),
                "rejected", "unreadable_image", null);
    }

    // TC-08: ảnh mẫu từ chối; quá 60 giây chưa có kết quả
    @Test
    void moderationRejectAndTimeout() throws Exception {
        Upload bad = newUpload(TOKEN_USER_A, "checkin");
        upload(bad, "MOCKREJECT-sample".getBytes(StandardCharsets.US_ASCII)).andExpect(status().isOk());
        complete(bad.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString())
                .andExpect(jsonPath("$.data.status").value("processing"));
        poller.poll(Instant.now().plusSeconds(3));
        getMedia(bad.mediaId(), TOKEN_USER_A)
                .andExpect(jsonPath("$.data.status").value("rejected"))
                .andExpect(jsonPath("$.data.moderation").value("failed"))
                .andExpect(jsonPath("$.data.rejectionReason").value("moderation_failed"))
                .andExpect(jsonPath("$.data.url").isEmpty());
        deleter.run(Instant.now());
        assertThat(store.contains(bad.publicId())).isFalse();

        Upload slow = newUpload(TOKEN_USER_A, "avatar");
        upload(slow, png(50, 50)).andExpect(status().isOk());
        complete(slow.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString());
        poller.poll(Instant.now().plusSeconds(61));
        getMedia(slow.mediaId(), TOKEN_USER_A)
                .andExpect(jsonPath("$.data.status").value("failed"))
                .andExpect(jsonPath("$.data.failureReason").value("moderation_timeout"))
                .andExpect(jsonPath("$.data.rejectionReason").isEmpty());
        deleter.run(Instant.now());
        assertThat(store.contains(slow.publicId())).isFalse();
    }

    // TC-09: gọi lại khi đã ready không kiểm lại; người khác ⇒ 404
    @Test
    void ownershipAndTerminalReplay() throws Exception {
        Upload up = newUpload(TOKEN_USER_A, "receipt");
        upload(up, png(20, 20)).andExpect(status().isOk());
        complete(up.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString())
                .andExpect(jsonPath("$.data.status").value("ready"));
        store.put(up.publicId(), new StoredImage("jpg", 5000, 20, 20, Instant.now(), true,
                StoredImage.Moderation.NONE));
        complete(up.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ready"));

        complete(up.mediaId(), TOKEN_USER_B, UUID.randomUUID().toString())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("MEDIA_NOT_FOUND"));
        getMedia(up.mediaId(), TOKEN_USER_B).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("MEDIA_NOT_FOUND"));
        mvc.perform(authed(delete(mediaPath(up.mediaId())), TOKEN_USER_B)).andExpect(status().isNotFound());
        getMedia("not-a-uuid", TOKEN_USER_A).andExpect(status().isNotFound());
        getMedia(UUID.randomUUID().toString(), TOKEN_USER_A).andExpect(status().isNotFound());
    }

    // TC-10: bỏ ảnh chưa gắn; ảnh đang giữ ⇒ 409
    @Test
    void deleteMedia() throws Exception {
        Upload up = newUpload(TOKEN_USER_A, "receipt");
        upload(up, png(20, 20)).andExpect(status().isOk());
        complete(up.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString());

        TestMediaHolders.HELD.add(UUID.fromString(up.mediaId()));
        mvc.perform(authed(delete(mediaPath(up.mediaId())), TOKEN_USER_A))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("MEDIA_IN_USE"));
        TestMediaHolders.HELD.clear();

        mvc.perform(authed(delete(mediaPath(up.mediaId())), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mediaId").value(up.mediaId()))
                .andExpect(jsonPath("$.data.deleted").value(true));
        mvc.perform(authed(delete(mediaPath(up.mediaId())), TOKEN_USER_A)).andExpect(status().isNotFound());
        assertThat(store.contains(up.publicId())).isTrue();
        deleter.run(Instant.now());
        assertThat(store.contains(up.publicId())).isFalse();
    }

    // TC-11: 60 lượt mỗi giờ
    @Test
    void rateLimit() throws Exception {
        for (int i = 0; i < 60; i++) {
            requestUpload(TOKEN_USER_A, "receipt", "image/jpeg", 1000, UUID.randomUUID().toString())
                    .andExpect(status().isCreated());
        }
        requestUpload(TOKEN_USER_A, "receipt", "image/jpeg", 1000, UUID.randomUUID().toString())
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("COMMON_RATE_LIMITED"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
        requestUpload(TOKEN_USER_B, "receipt", "image/jpeg", 1000, UUID.randomUUID().toString())
                .andExpect(status().isCreated());
        jdbc.update("UPDATE media SET created_at = created_at - interval '61 minutes'");
        requestUpload(TOKEN_USER_A, "receipt", "image/jpeg", 1000, UUID.randomUUID().toString())
                .andExpect(status().isCreated());
    }

    // TC-12: đường nhận tệp giả kiểm chữ ký, cỡ, không ghi đè
    @Test
    void mockUploadEndpoint() throws Exception {
        Upload up = newUpload(TOKEN_USER_A, "avatar");
        mvc.perform(uploadRequest(up, Map.of("public_id", up.publicId() + "-x"), png(10, 10)))
                .andExpect(status().isUnauthorized());
        mvc.perform(uploadRequest(up, Map.of("overwrite", "true"), png(10, 10)))
                .andExpect(status().isUnauthorized());
        byte[] big = new byte[10485761];
        Arrays.fill(big, (byte) 1);
        upload(up, big).andExpect(status().isBadRequest());
        assertThat(store.contains(up.publicId())).isFalse();
        mvc.perform(multipart(ApiPaths.MOCK_MEDIA_UPLOAD).params(toParams(up.fields())))
                .andExpect(status().isBadRequest());

        upload(up, png(30, 30)).andExpect(status().isOk());
        upload(up, "MOCKREJECT".getBytes(StandardCharsets.US_ASCII)).andExpect(status().isOk());
        complete(up.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString());
        poller.poll(Instant.now().plusSeconds(3));
        getMedia(up.mediaId(), TOKEN_USER_A)
                .andExpect(jsonPath("$.data.status").value("ready"))
                .andExpect(jsonPath("$.data.width").value(30));
    }

    // TC-13a: dọn ảnh chưa gắn quá 24 giờ, kể cả ảnh rejected
    @Test
    void cleanupUnattached() throws Exception {
        Upload old = newUpload(TOKEN_USER_A, "receipt");
        upload(old, png(20, 20)).andExpect(status().isOk());
        complete(old.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString());
        Upload held = newUpload(TOKEN_USER_A, "receipt");
        upload(held, png(20, 20)).andExpect(status().isOk());
        complete(held.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString());
        Upload fresh = newUpload(TOKEN_USER_A, "receipt");
        TestMediaHolders.HELD.add(UUID.fromString(held.mediaId()));
        jdbc.update("UPDATE media SET created_at = created_at - interval '25 hours' WHERE id IN (?, ?)",
                UUID.fromString(old.mediaId()), UUID.fromString(held.mediaId()));

        cleanup.run(Instant.now());
        getMedia(old.mediaId(), TOKEN_USER_A).andExpect(status().isNotFound());
        getMedia(held.mediaId(), TOKEN_USER_A).andExpect(status().isOk());
        getMedia(fresh.mediaId(), TOKEN_USER_A).andExpect(status().isOk());
        deleter.run(Instant.now());
        assertThat(store.contains(old.publicId())).isFalse();
        assertThat(store.contains(held.publicId())).isTrue();
    }

    // TC-13b: xoá ở kho lỗi ⇒ thử lại theo lịch
    @Test
    void storeDeletionRetries() throws Exception {
        Upload up = newUpload(TOKEN_USER_A, "receipt");
        upload(up, png(20, 20)).andExpect(status().isOk());
        complete(up.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString());
        mvc.perform(authed(delete(mediaPath(up.mediaId())), TOKEN_USER_A)).andExpect(status().isOk());

        store.failNextDeletes(1);
        Instant now = Instant.now();
        deleter.run(now);
        assertThat(store.contains(up.publicId())).isTrue();
        assertThat(count("SELECT count(*) FROM media_store_deletion WHERE attempts = 1")).isEqualTo(1);
        deleter.run(now.plusSeconds(30));
        assertThat(store.contains(up.publicId())).isTrue();
        deleter.run(now.plusSeconds(61));
        assertThat(store.contains(up.publicId())).isFalse();

        // Kho còn nhận chữ ký cũ tới 1 giờ: app tải lại sau khi đã xoá ⇒ lần xoá cuối ở mốc tạo + 65 phút dọn nốt
        assertThat(count("SELECT count(*) FROM media_store_deletion")).isEqualTo(1);
        upload(up, png(20, 20)).andExpect(status().isOk());
        deleter.run(now.plusSeconds(120));
        assertThat(store.contains(up.publicId())).isTrue();
        deleter.run(now.plus(Duration.ofMinutes(66)));
        assertThat(store.contains(up.publicId())).isFalse();
        assertThat(count("SELECT count(*) FROM media_store_deletion")).isZero();
    }

    // TC-13c: xoá tài khoản ⇒ bản ghi mất ngay, ảnh ở kho bị xếp xoá
    @Test
    void accountDeletion() throws Exception {
        register(TOKEN_GOOGLE_NEW);
        Upload up = newUpload(TOKEN_GOOGLE_NEW, "avatar");
        upload(up, png(20, 20)).andExpect(status().isOk());
        complete(up.mediaId(), TOKEN_GOOGLE_NEW, UUID.randomUUID().toString());
        Upload pending = newUpload(TOKEN_GOOGLE_NEW, "receipt");
        upload(pending, png(20, 20)).andExpect(status().isOk());

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM media")).isZero();
        deleter.run(Instant.now());
        assertThat(store.contains(up.publicId())).isFalse();
        assertThat(store.contains(pending.publicId())).isFalse();
    }

    // --- helpers ---

    private void assertOutcome(StoredImage image, String status, String rejection, String failure) throws Exception {
        Upload up = newUpload(TOKEN_USER_A, "avatar");
        store.put(up.publicId(), image);
        complete(up.mediaId(), TOKEN_USER_A, UUID.randomUUID().toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(status))
                .andExpect(rejection == null ? jsonPath("$.data.rejectionReason").isEmpty()
                        : jsonPath("$.data.rejectionReason").value(rejection))
                .andExpect(failure == null ? jsonPath("$.data.failureReason").isEmpty()
                        : jsonPath("$.data.failureReason").value(failure))
                .andExpect(jsonPath("$.data.url").isEmpty());
        deleter.run(Instant.now());
        assertThat(store.contains(up.publicId())).isFalse();
    }

    record Upload(String mediaId, String publicId, Map<String, String> fields, Instant expiresAt) {
    }

    private Upload newUpload(String token, String kind) throws Exception {
        String res = requestUpload(token, kind, "image/jpeg", 1000, UUID.randomUUID().toString())
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Map<String, String> fields = JsonPath.read(res, "$.data.upload.fields");
        return new Upload(JsonPath.read(res, "$.data.mediaId"), fields.get("public_id"), fields,
                Instant.parse(JsonPath.read(res, "$.data.upload.expiresAt")));
    }

    private ResultActions requestUpload(String token, String kind, String contentType, long size, String key)
            throws Exception {
        return mvc.perform(authed(post(ApiPaths.MEDIA_UPLOADS), token)
                .header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"" + kind + "\",\"contentType\":\"" + contentType + "\",\"sizeBytes\":" + size
                        + "}"));
    }

    private ResultActions complete(String mediaId, String token, String key) throws Exception {
        return mvc.perform(authed(post(ApiPaths.MEDIA_UPLOAD_COMPLETE.replace("{mediaId}", mediaId)), token)
                .header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    private ResultActions getMedia(String mediaId, String token) throws Exception {
        return mvc.perform(authed(get(mediaPath(mediaId)), token));
    }

    private ResultActions upload(Upload up, byte[] bytes) throws Exception {
        return mvc.perform(uploadRequest(up, Map.of(), bytes));
    }

    private MockMultipartHttpServletRequestBuilder uploadRequest(Upload up, Map<String, String> overrides,
                                                                 byte[] bytes) {
        Map<String, String> fields = new java.util.HashMap<>(up.fields());
        fields.putAll(overrides);
        return (MockMultipartHttpServletRequestBuilder) multipart(ApiPaths.MOCK_MEDIA_UPLOAD)
                .file(new MockMultipartFile("file", "photo", "application/octet-stream", bytes))
                .params(toParams(fields));
    }

    private static org.springframework.util.MultiValueMap<String, String> toParams(Map<String, String> fields) {
        org.springframework.util.LinkedMultiValueMap<String, String> params = new org.springframework.util.LinkedMultiValueMap<>();
        fields.forEach(params::add);
        return params;
    }

    private static String mediaPath(String mediaId) {
        return ApiPaths.MEDIA_BY_ID.replace("{mediaId}", mediaId);
    }

    private static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static MockHttpServletRequestBuilder withKey(MockHttpServletRequestBuilder b) {
        return b.header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString());
    }

    private static byte[] png(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private void register(String token) throws Exception {
        mvc.perform(authed(post(ApiPaths.ACCOUNT_ME), token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}"))
                .andExpect(status().isCreated());
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    /** Mã tài khoản seed của {@code mock:user-a}. */
    static final class MockAccountIds {
        static final UUID USER_A = com.aitravelplanner.account.persistence.MockAccountSeeder.USER_A_ID;
    }
}
