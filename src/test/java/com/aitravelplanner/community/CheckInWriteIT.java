package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.time.ClockConfig;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.community.CheckInFixtures.ATTRACTION;
import static com.aitravelplanner.community.CheckInFixtures.DINING;
import static com.aitravelplanner.community.CheckInFixtures.HA_NOI;
import static com.aitravelplanner.community.CheckInFixtures.NEAR_ATTRACTION;
import static com.aitravelplanner.community.CheckInFixtures.NO_COORDINATES;
import static com.aitravelplanner.community.CheckInFixtures.USER_A;
import static com.aitravelplanner.community.CheckInFixtures.USER_B;
import static com.aitravelplanner.community.CheckInFixtures.body;
import static com.aitravelplanner.community.CheckInFixtures.id;
import static com.aitravelplanner.community.CheckInFixtures.ids;
import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-187 · FR-BE-65 · {@code community-api.md} v0.3 §2.12: đăng, sửa, xoá bài check-in, danh sách theo người.
 * A = {@code mock:user-a} (hồ sơ mặc định {@code private}), B = {@code mock:user-b} (hồ sơ {@code public}),
 * C = {@code mock:google-new}.
 */
@WebLayerTest
class CheckInWriteIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    CheckInFixtures fx;

    @BeforeEach
    void setUp() {
        fx = new CheckInFixtures(mvc, jdbc, (MockMediaStorage) storage);
        fx.reset(seeder);
        fx.loadPlaces();
    }

    @AfterEach
    void tearDown() {
        fx.reset(seeder);
    }

    // TC-01
    @Test
    void create_allFields_nearPlace_verified() throws Exception {
        UUID p1 = fx.photo(USER_B);
        UUID p2 = fx.photo(USER_B);
        UUID post = id(fx.create(TOKEN_USER_B, body(DINING, "public", "\"story\":\"  Mì **đậm vị** <b>quá</b>  \","
                        + "\"ratings\":{\"food\":5,\"price\":4,\"space\":null,\"service\":3},\"costVnd\":60000,"
                        + "\"location\":{\"lat\":21.0375,\"lng\":105.8632}", p2, p1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.author.accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data.author.displayName").value("Mock User 2"))
                .andExpect(jsonPath("$.data.isMine").value(true))
                .andExpect(jsonPath("$.data.place.placeId").value(DINING.toString()))
                .andExpect(jsonPath("$.data.place.name").value("Quán ăn mẫu 01-09"))
                .andExpect(jsonPath("$.data.place.type").value("dining"))
                .andExpect(jsonPath("$.data.place.destinationId").value(HA_NOI))
                .andExpect(jsonPath("$.data.place.destinationName").value("Hà Nội"))
                .andExpect(jsonPath("$.data.photos[*].mediaId", contains(p2.toString(), p1.toString())))
                .andExpect(jsonPath("$.data.photos[0].url", startsWith("http")))
                .andExpect(jsonPath("$.data.story").value("Mì **đậm vị** quá"))
                .andExpect(jsonPath("$.data.ratings.food").value(5))
                .andExpect(jsonPath("$.data.ratings.space").isEmpty())
                .andExpect(jsonPath("$.data.costVnd").value(60000))
                .andExpect(jsonPath("$.data.visibility").value("public"))
                .andExpect(jsonPath("$.data.isVerified").value(true))
                .andExpect(jsonPath("$.data.visitedOn").value(today().toString()))
                .andExpect(jsonPath("$.data.likeCount").value(0))
                .andExpect(jsonPath("$.data.commentCount").value(0))
                .andExpect(jsonPath("$.data.saveCount").value(0))
                .andExpect(jsonPath("$.data.isLiked").value(false))
                .andExpect(jsonPath("$.data.isSaved").value(false))
                .andExpect(jsonPath("$.data.version").value(1)));

        assertThat(fx.count("SELECT count(*) FROM community_check_in WHERE id = ?", post)).isEqualTo(1);
        // Vị trí không được lưu ở cột nào của bài.
        assertThat(jdbc.queryForObject("SELECT row_to_json(c)::text FROM community_check_in c WHERE id = ?",
                String.class, post)).doesNotContain("21.03").doesNotContain("105.86");
    }

    // TC-02
    @Test
    void create_farNoLocationOrPastDay_notVerified() throws Exception {
        String far = "\"location\":{\"lat\":21.0500,\"lng\":105.8553}";
        fx.create(TOKEN_USER_B, body(ATTRACTION, "public", far, fx.photo(USER_B)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.isVerified").value(false));
        fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "", fx.photo(USER_B)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.isVerified").value(false))
                .andExpect(jsonPath("$.data.story").isEmpty()).andExpect(jsonPath("$.data.ratings").isEmpty())
                .andExpect(jsonPath("$.data.costVnd").isEmpty());
        String yesterday = today().minusDays(1).toString();
        fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "\"visitedOn\":\"" + yesterday + "\",\"location\":"
                        + NEAR_ATTRACTION, fx.photo(USER_B)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.isVerified").value(false))
                .andExpect(jsonPath("$.data.visitedOn").value(yesterday));
        fx.create(TOKEN_USER_B, body(NO_COORDINATES, "public", "\"location\":" + NEAR_ATTRACTION, fx.photo(USER_B)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.isVerified").value(false));
    }

    // TC-03
    @Test
    void create_invalidFields_422_nothingWritten() throws Exception {
        UUID p = fx.photo(USER_B);
        String longStory = "a".repeat(2001);
        for (String[] c : new String[][]{
                {"\"story\":\"" + longStory + "\"", "story"},
                {"\"story\":\"a\\u0000b\"", "story"},
                {"\"story\":\"a\\ud800b\"", "story"},
                {"\"story\":5", "story"},
                {"\"ratings\":{\"price\":6}", "ratings.price"},
                {"\"ratings\":{\"space\":2.5}", "ratings.space"},
                {"\"ratings\":[1]", "ratings"},
                {"\"costVnd\":0", "costVnd"},
                {"\"costVnd\":10000000001", "costVnd"},
                {"\"costVnd\":\"60000\"", "costVnd"},
                {"\"visitedOn\":\"" + today().plusDays(1) + "\"", "visitedOn"},
                {"\"visitedOn\":\"2026-02-30\"", "visitedOn"},
                {"\"location\":{\"lat\":21.0}", "location"},
                {"\"location\":{\"lat\":91,\"lng\":105}", "location"}}) {
            invalid(body(ATTRACTION, "public", c[0], p), c[1]);
        }
        invalid(body(ATTRACTION, "friends", "", p), "visibility");
        invalid(body(ATTRACTION, "public", ""), "mediaIds");
        invalid(body(ATTRACTION, "public", "", p, p), "mediaIds");
        invalid("{\"placeId\":\"x\",\"mediaIds\":[1]}", "placeId");
        invalid("{\"placeId\":\"x\",\"mediaIds\":[1]}", "mediaIds");
        invalid("{\"placeId\":\"x\",\"mediaIds\":[1]}", "visibility");
        // Nơi không bán đồ ăn
        invalid(body(ATTRACTION, "public", "\"ratings\":{\"food\":5}", p), "ratings.food");

        fx.create(TOKEN_USER_B, body(ATTRACTION, "x", "", new UUID[]{p, UUID.randomUUID(), UUID.randomUUID(),
                        UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()}))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PHOTO_LIMIT_EXCEEDED"));
        fx.create(TOKEN_USER_B, body(UUID.randomUUID(), "public", "", p))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
        assertThat(fx.count("SELECT count(*) FROM community_check_in")).isZero();
    }

    @Test
    void create_storyAtLimit_countsCharacters() throws Exception {
        fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "\"story\":\"" + "😀".repeat(2000) + "\"",
                fx.photo(USER_B))).andExpect(status().isCreated());
    }

    // TC-04
    @Test
    void create_badPhoto_exactCode_goodPhotoNotHeld() throws Exception {
        UUID good = fx.photo(USER_B);
        photoError(good, fx.photo(USER_A), 404, "MEDIA_NOT_FOUND");
        photoError(good, UUID.randomUUID(), 404, "MEDIA_NOT_FOUND");
        photoError(good, fx.photo(USER_B, "avatar", "ready", null), 422, "MEDIA_KIND_MISMATCH");
        photoError(good, fx.photo(USER_B, "checkin", "processing", null), 409, "MEDIA_NOT_READY");
        photoError(good, fx.photo(USER_B, "checkin", "rejected", "moderation_failed"), 422, "MEDIA_REJECTED");
        UUID used = fx.photo(USER_B);
        fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "", used)).andExpect(status().isCreated());
        photoError(good, used, 409, "MEDIA_IN_USE");
        // Ảnh tốt vẫn xoá được: không bài nào giữ nó.
        mvc.perform(authed(delete(ApiPaths.MEDIA_BY_ID.replace("{mediaId}", good.toString())), TOKEN_USER_B))
                .andExpect(status().isOk());
        assertThat(fx.count("SELECT count(*) FROM community_check_in")).isEqualTo(1);
    }

    // TC-05
    @Test
    void create_sameKey_sameCheckIn_noSignedUrlStored() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = body(ATTRACTION, "public", "\"location\":" + NEAR_ATTRACTION, fx.photo(USER_B));
        UUID first = id(fx.create(TOKEN_USER_B, key, body).andExpect(status().isCreated()));
        fx.create(TOKEN_USER_B, key, body).andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.id").value(first.toString()))
                .andExpect(jsonPath("$.data.photos", hasSize(1)))
                .andExpect(jsonPath("$.data.photos[0].url", startsWith("http")));
        assertThat(fx.count("SELECT count(*) FROM community_check_in")).isEqualTo(1);
        String stored = jdbc.queryForObject("SELECT row_to_json(k)::text FROM idempotency_key k", String.class);
        assertThat(stored).contains(first.toString()).doesNotContain("thumbUrl").doesNotContain("105.855");

        // Bài đã xoá: phát lại vẫn cùng bài, không còn ảnh.
        remove(TOKEN_USER_B, first).andExpect(status().isOk());
        fx.create(TOKEN_USER_B, key, body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(first.toString()))
                .andExpect(jsonPath("$.data.photos", hasSize(0)));
    }

    // TC-06
    @Test
    void edit_partial_nullClears_photosSwapped() throws Exception {
        UUID keep = fx.photo(USER_B);
        UUID drop = fx.photo(USER_B);
        UUID post = id(fx.create(TOKEN_USER_B, body(DINING, "public", "\"story\":\"Cũ\",\"costVnd\":50000,"
                + "\"ratings\":{\"food\":5},\"location\":{\"lat\":21.0375,\"lng\":105.8632}", keep, drop)));

        fx.edit(TOKEN_USER_B, post, "{\"version\":1,\"story\":\"Mới\",\"visibility\":\"followers\",\"placeId\":\"x\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.story").value("Mới"))
                .andExpect(jsonPath("$.data.visibility").value("followers"))
                .andExpect(jsonPath("$.data.costVnd").value(50000))
                .andExpect(jsonPath("$.data.ratings.food").value(5))
                .andExpect(jsonPath("$.data.isVerified").value(true))
                .andExpect(jsonPath("$.data.photos", hasSize(2)));

        UUID added = fx.photo(USER_B);
        fx.edit(TOKEN_USER_B, post, "{\"version\":2,\"story\":null,\"costVnd\":null,\"ratings\":null,\"mediaIds\":"
                        + ids(added, keep) + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(3))
                .andExpect(jsonPath("$.data.story").isEmpty())
                .andExpect(jsonPath("$.data.costVnd").isEmpty())
                .andExpect(jsonPath("$.data.ratings").isEmpty())
                .andExpect(jsonPath("$.data.photos[*].mediaId", contains(added.toString(), keep.toString())));
        assertThat(released(drop)).isTrue();
        assertThat(released(keep)).isFalse();
        assertThat(released(added)).isFalse();
    }

    @Test
    void edit_invalid_422_unchanged() throws Exception {
        UUID post = fx.posted(TOKEN_USER_B, USER_B, ATTRACTION, "public");
        for (String[] c : new String[][]{
                {"{\"story\":\"x\"}", "version"},
                {"{\"version\":1,\"visibility\":null}", "visibility"},
                {"{\"version\":1,\"mediaIds\":null}", "mediaIds"},
                {"{\"version\":1,\"mediaIds\":[]}", "mediaIds"},
                {"{\"version\":1,\"costVnd\":-1}", "costVnd"},
                {"{\"version\":1,\"ratings\":{\"food\":4}}", "ratings.food"}}) {
            fx.edit(TOKEN_USER_B, post, c[0]).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.details.fieldErrors[*].field", hasItem(c[1])));
        }
        // Một ảnh hỏng ⇒ không đổi gì.
        fx.edit(TOKEN_USER_B, post, "{\"version\":1,\"story\":\"x\",\"mediaIds\":" + ids(fx.photo(USER_A)) + "}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error.code").value("MEDIA_NOT_FOUND"));
        assertThat(fx.count("SELECT count(*) FROM community_check_in WHERE version = 1 AND story IS NULL")).isEqualTo(1);
        assertThat(fx.count("SELECT count(*) FROM community_check_in_photo")).isEqualTo(1);
    }

    // TC-07
    @Test
    void edit_staleVersion_409_and_concurrent_oneWins() throws Exception {
        UUID post = fx.posted(TOKEN_USER_B, USER_B, ATTRACTION, "public");
        fx.edit(TOKEN_USER_B, post, "{\"version\":1,\"story\":\"một\"}").andExpect(status().isOk());
        fx.edit(TOKEN_USER_B, post, "{\"version\":1,\"story\":\"hai\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.error.details.currentVersion").value(2));

        UUID p1 = fx.photo(USER_B);
        UUID p2 = fx.photo(USER_B);
        List<Integer> codes = together(
                () -> code(fx.edit(TOKEN_USER_B, post, "{\"version\":2,\"mediaIds\":" + ids(p1) + "}")),
                () -> code(fx.edit(TOKEN_USER_B, post, "{\"version\":2,\"mediaIds\":" + ids(p2) + "}")));
        assertThat(codes).containsExactlyInAnyOrder(200, 409);
        assertThat(fx.count("SELECT count(*) FROM community_check_in_photo WHERE check_in_id = ?", post)).isEqualTo(1);
        assertThat(fx.count("SELECT count(*) FROM community_check_in WHERE version = 3")).isEqualTo(1);
    }

    /** Hai bài đăng song song cùng một ảnh: một bên được, bên kia {@code MEDIA_IN_USE}, không lỗi máy chủ. */
    @Test
    void create_samePhotoConcurrently_oneWins() throws Exception {
        UUID p1 = fx.photo(USER_B);
        UUID p2 = fx.photo(USER_B);
        List<Integer> codes = together(
                () -> code(fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "", p1, p2))),
                () -> code(fx.create(TOKEN_USER_B, body(DINING, "public", "", p2, p1))));
        assertThat(codes).containsExactlyInAnyOrder(201, 409);
        assertThat(fx.count("SELECT count(*) FROM community_check_in")).isEqualTo(1);
    }

    // TC-08
    @Test
    void delete_releasesPhotos_repeat404_othersPost404() throws Exception {
        UUID photo = fx.photo(USER_B);
        UUID post = id(fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "", photo)));
        remove(TOKEN_USER_A, post).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        fx.edit(TOKEN_USER_A, post, "{\"version\":1}").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        remove(TOKEN_USER_B, post).andExpect(status().isOk()).andExpect(jsonPath("$.data.deletedAt").isNotEmpty());
        assertThat(released(photo)).isTrue();
        assertThat(fx.count("SELECT count(*) FROM community_check_in")).isZero();
        remove(TOKEN_USER_B, post).andExpect(status().isNotFound());
        // Chuyến được chia sẻ không xoá, không sửa ở đây.
        remove(TOKEN_USER_A, CommunityMockSeeder.SHARED_TRIP_1).andExpect(status().isNotFound());
        fx.edit(TOKEN_USER_A, CommunityMockSeeder.SHARED_TRIP_1, "{\"version\":1}").andExpect(status().isNotFound());
        remove(TOKEN_USER_B, "x").andExpect(status().isNotFound());
    }

    // TC-09
    @Test
    void create_twentyFirstToday_429_concurrentAtTwenty_oneWins() throws Exception {
        UUID post = fx.posted(TOKEN_USER_B, USER_B, ATTRACTION, "private");
        copies(post, 18, "now()");
        // Bài hôm trước không tính.
        copies(post, 5, "now() - interval '25 hours'");
        List<Integer> codes = together(
                () -> code(fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "", fx.photo(USER_B)))),
                () -> code(fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "", fx.photo(USER_B)))));
        assertThat(codes).containsExactlyInAnyOrder(201, 429);
        fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "", fx.photo(USER_B)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("COMMON_RATE_LIMITED"))
                .andExpect(header().exists("Retry-After"));
        // Người khác vẫn đăng được.
        fx.create(TOKEN_USER_A, body(ATTRACTION, "public", "", fx.photo(USER_A))).andExpect(status().isCreated());
    }

    /** Lỗi tạm thời không giữ làm kết quả của khoá: ảnh xử lý xong thì gọi lại cùng khoá đăng được. */
    @Test
    void create_sameKeyAfterPhotoReady_isCreated() throws Exception {
        UUID photo = fx.photo(USER_B, "checkin", "processing", null);
        String key = UUID.randomUUID().toString();
        String body = body(ATTRACTION, "public", "", photo);
        fx.create(TOKEN_USER_B, key, body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("MEDIA_NOT_READY"));
        jdbc.update("UPDATE media SET status = 'ready', moderation = 'passed', ready_at = now() WHERE id = ?", photo);
        fx.create(TOKEN_USER_B, key, body).andExpect(status().isCreated());
    }

    @Test
    void create_sameKeyAfterDailyLimitPassed_isCreated() throws Exception {
        UUID post = fx.posted(TOKEN_USER_B, USER_B, ATTRACTION, "private");
        copies(post, 19, "now()");
        String key = UUID.randomUUID().toString();
        String body = body(ATTRACTION, "public", "", fx.photo(USER_B));
        fx.create(TOKEN_USER_B, key, body).andExpect(status().isTooManyRequests());
        jdbc.update("UPDATE community_check_in SET created_at = now() - interval '25 hours'");
        fx.create(TOKEN_USER_B, key, body).andExpect(status().isCreated());
    }

    /** Nơi có ở nguồn dữ liệu nhưng không có dòng trong bảng nơi (vừa bị xoá). */
    @Test
    void create_placeRowMissing_404() throws Exception {
        jdbc.update("DELETE FROM place WHERE id = ?", ATTRACTION);
        fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "", fx.photo(USER_B))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
    }

    // TC-10
    @Test
    void listOfAuthor_filtersByViewer() throws Exception {
        UUID pub = fx.posted(TOKEN_USER_B, USER_B, ATTRACTION, "public");
        UUID friends = fx.posted(TOKEN_USER_B, USER_B, DINING, "followers");
        UUID mine = fx.posted(TOKEN_USER_B, USER_B, ATTRACTION, "private");

        list(USER_B, TOKEN_USER_B).andExpect(jsonPath("$.pagination.total").value(3))
                .andExpect(jsonPath("$.data[*].id", contains(mine.toString(), friends.toString(), pub.toString())));
        list(USER_B, TOKEN_USER_A).andExpect(jsonPath("$.pagination.total").value(1))
                .andExpect(jsonPath("$.data[*].id", contains(pub.toString())))
                .andExpect(jsonPath("$.data[0].isMine").value(false));
        fx.follow(USER_A, USER_B);
        list(USER_B, TOKEN_USER_A).andExpect(jsonPath("$.pagination.total").value(2))
                .andExpect(jsonPath("$.data[*].id", contains(friends.toString(), pub.toString())));
        mvc.perform(authed(get(path(USER_B)).param("limit", "1").param("offset", "1"), TOKEN_USER_A))
                .andExpect(jsonPath("$.data[*].id", contains(pub.toString())))
                .andExpect(jsonPath("$.pagination.total").value(2));

        // Hồ sơ riêng tư: chỉ chủ xem được danh sách.
        fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        list(USER_A, TOKEN_USER_B).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_PRIVATE"));
        list(USER_A, TOKEN_USER_A).andExpect(jsonPath("$.data", hasSize(1)));

        fx.block(USER_B, USER_A);
        list(USER_B, TOKEN_USER_A).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
        list(UUID.randomUUID(), TOKEN_USER_A).andExpect(status().isNotFound());
    }

    // TC-11
    @Test
    void deleteAccount_removesCheckInsAndPhotos() throws Exception {
        UUID c = CommunityHideIT.register(mvc, TOKEN_GOOGLE_NEW);
        fx.posted(TOKEN_GOOGLE_NEW, c, ATTRACTION, "public");
        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().is2xxSuccessful());
        assertThat(fx.count("SELECT count(*) FROM community_check_in")).isZero();
        assertThat(fx.count("SELECT count(*) FROM community_check_in_photo")).isZero();
        assertThat(fx.count("SELECT count(*) FROM media WHERE account_id = ?", c)).isZero();
    }

    // TC-14
    @Test
    void deleteMedia_heldByCheckIn_409() throws Exception {
        UUID photo = fx.photo(USER_B);
        fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "", photo)).andExpect(status().isCreated());
        mvc.perform(authed(delete(ApiPaths.MEDIA_BY_ID.replace("{mediaId}", photo.toString())), TOKEN_USER_B))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("MEDIA_IN_USE"));
    }

    private void invalid(String body, String field) throws Exception {
        fx.create(TOKEN_USER_B, body).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field", hasItem(field)));
    }

    private void photoError(UUID good, UUID bad, int status, String code) throws Exception {
        fx.create(TOKEN_USER_B, body(ATTRACTION, "public", "", good, bad)).andExpect(status().is(status))
                .andExpect(jsonPath("$.error.code").value(code));
    }

    private void copies(UUID post, int n, String createdAt) {
        jdbc.update("INSERT INTO community_check_in (id, owner_id, place_id, destination_id, visibility, is_verified, "
                + "visited_on, version, created_at, updated_at) SELECT gen_random_uuid(), owner_id, place_id, "
                + "destination_id, 'private', false, visited_on, 1, " + createdAt + ", now() "
                + "FROM community_check_in, generate_series(1, ?) WHERE id = ?", n, post);
    }

    private ResultActions list(UUID author, String token) throws Exception {
        return mvc.perform(authed(get(path(author)), token));
    }

    private static String path(UUID author) {
        return ApiPaths.COMMUNITY_PROFILE_CHECK_INS.replace("{accountId}", author.toString());
    }

    private ResultActions remove(String token, Object post) throws Exception {
        return mvc.perform(authed(delete(ApiPaths.COMMUNITY_POST.replace("{postId}", post.toString())), token));
    }

    private boolean released(UUID media) {
        return fx.count("SELECT count(*) FROM media WHERE id = ? AND released_at IS NOT NULL", media) == 1;
    }

    private static LocalDate today() {
        return LocalDate.now(ClockConfig.BUSINESS_ZONE);
    }

    private static int code(ResultActions r) {
        return r.andReturn().getResponse().getStatus();
    }

    /** Chạy hai việc cùng lúc, trả mã HTTP của cả hai. */
    static List<Integer> together(Callable<Integer> one, Callable<Integer> two) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<Integer> a = async(one, start);
        CompletableFuture<Integer> b = async(two, start);
        start.countDown();
        return List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
    }

    private static CompletableFuture<Integer> async(Callable<Integer> work, CountDownLatch start) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                start.await();
                return work.call();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
