package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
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

import java.time.Duration;
import java.util.UUID;

import static com.aitravelplanner.community.AvatarFixtures.ME_AVATAR;
import static com.aitravelplanner.community.AvatarFixtures.putAvatar;
import static com.aitravelplanner.community.AvatarFixtures.readyAvatar;
import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityBlockIT.blockPath;
import static com.aitravelplanner.community.CommunityBlockIT.followPath;
import static com.aitravelplanner.community.SavedPlaceIT.HA_NOI;
import static com.aitravelplanner.community.SavedPlaceIT.loadPlace;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-177 · FR-BE-63 · {@code community-api.md} v0.2 §3.2, {@code notification-api.md} v0.1.1 §3.1. Dữ liệu §5: bài
 * {@code …c0001} public của A, bình luận gốc của B, câu trả lời của A; B theo dõi A; đánh giá của A, B ở
 * {@code …e0101}.
 */
@WebLayerTest
class CommunityAvatarSummaryIT {

    private static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    private static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    private static final UUID POST = CommunityMockSeeder.SHARED_TRIP_1;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    MockMediaStorage store;

    @BeforeEach
    void setUp() {
        reset();
        loadPlace(jdbc, CommunityMockSeeder.REVIEW_PLACE, HA_NOI, "manual:it-avatar-1");
        seeder.seed();
    }

    @AfterEach
    void reset() {
        store = (MockMediaStorage) storage;
        jdbc.update("DELETE FROM notification");
        jdbc.update("DELETE FROM community_post_like");
        jdbc.update("DELETE FROM community_comment");
        jdbc.update("DELETE FROM community_review");
        jdbc.update("DELETE FROM place WHERE source_ref LIKE 'manual:it-%'");
        jdbc.update("DELETE FROM community_link_access");
        jdbc.update("DELETE FROM community_shared_trip");
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        jdbc.update("DELETE FROM media_store_deletion");
        jdbc.update("DELETE FROM media");
        TestData.reset(jdbc);
        seeder.seed();
        store.clear();
    }

    // TC-01, TC-02
    @Test
    void everySummary_showsCurrentAvatar() throws Exception {
        // A chưa có ảnh: khoá có mặt, null
        getAs(commentsPath(), TOKEN_USER_B)
                .andExpect(jsonPath("$.data[0].replies[0].author").value(hasKey("avatar")))
                .andExpect(jsonPath("$.data[0].replies[0].author.avatar").value(nullValue()));

        for (int round = 0; round < 2; round++) {
            String avatar = attach(TOKEN_USER_A, USER_A).toString();
            getAs(commentsPath(), TOKEN_USER_B)
                    .andExpect(jsonPath("$.data[0].author.accountId").value(USER_B.toString()))
                    .andExpect(jsonPath("$.data[0].author.avatar").value(nullValue()))
                    .andExpect(jsonPath("$.data[0].replies[0].author.accountId").value(USER_A.toString()))
                    .andExpect(jsonPath("$.data[0].replies[0].author.avatar.length()").value(5))
                    .andExpect(jsonPath("$.data[0].replies[0].author.avatar.mediaId").value(avatar))
                    .andExpect(jsonPath("$.data[0].replies[0].author.avatar.url").value(startsWith("http")))
                    .andExpect(jsonPath("$.data[0].replies[0].author.avatar.thumbUrl").value(startsWith("http")))
                    .andExpect(jsonPath("$.data[1].author.avatar.mediaId").value(avatar));
            getAs(ApiPaths.COMMUNITY_SHARED_TRIP.replace("{sharedTripId}", POST.toString()), TOKEN_USER_B)
                    .andExpect(jsonPath("$.data.author.avatar.mediaId").value(avatar));
            getAs(ApiPaths.COMMUNITY_PLACE_REVIEWS.replace("{placeId}",
                    CommunityMockSeeder.REVIEW_PLACE.toString()), TOKEN_USER_B)
                    .andExpect(jsonPath("$.data[2].author.accountId").value(USER_A.toString()))
                    .andExpect(jsonPath("$.data[2].author.avatar.mediaId").value(avatar));
            getAs(ApiPaths.COMMUNITY_PROFILE_FOLLOWING.replace("{accountId}", USER_B.toString()), TOKEN_USER_B)
                    .andExpect(jsonPath("$.data[0].accountId").value(USER_A.toString()))
                    .andExpect(jsonPath("$.data[0].avatar.mediaId").value(avatar));
            String feed = mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED), TOKEN_USER_B).param("tab", "for_you"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(feed).contains("\"mediaId\":\"" + avatar + "\"");
        }

        mvc.perform(authed(delete(ME_AVATAR), TOKEN_USER_A)).andExpect(status().isOk());
        getAs(commentsPath(), TOKEN_USER_B).andExpect(jsonPath("$.data[1].author.avatar").value(nullValue()));
    }

    // TC-03
    @Test
    void blockedList_hidesAvatar() throws Exception {
        attach(TOKEN_USER_A, USER_A);
        mvc.perform(authed(put(blockPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());
        getAs(ApiPaths.COMMUNITY_ME_BLOCKS, TOKEN_USER_B)
                .andExpect(jsonPath("$.data[0].accountId").value(USER_A.toString()))
                .andExpect(jsonPath("$.data[0]").value(hasKey("avatar")))
                .andExpect(jsonPath("$.data[0].avatar").value(nullValue()));
    }

    // TC-04
    @Test
    void notificationActor_hasAvatar() throws Exception {
        jdbc.update("DELETE FROM community_follow");
        mvc.perform(authed(put(followPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());
        getAs(ApiPaths.NOTIFICATION_NOTIFICATIONS, TOKEN_USER_A)
                .andExpect(jsonPath("$.data[0].actor").value(hasKey("avatar")))
                .andExpect(jsonPath("$.data[0].actor.avatar").value(nullValue()));
        String avatar = attach(TOKEN_USER_B, USER_B).toString();
        getAs(ApiPaths.NOTIFICATION_NOTIFICATIONS, TOKEN_USER_A)
                .andExpect(jsonPath("$.data[0].actor.accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data[0].actor.avatar.mediaId").value(avatar))
                .andExpect(jsonPath("$.data[0].actor.avatar.url").value(startsWith("http")));
    }

    // TC-05: URL ký không nằm trong bản ghi idempotency; phát lại trả ảnh hiện tại
    @Test
    void commentReplay_doesNotStoreSignedUrl() throws Exception {
        String first = attach(TOKEN_USER_B, USER_B).toString();
        String key = UUID.randomUUID().toString();
        String created = comment(key).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.author.avatar.mediaId").value(first))
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(created, "$.data.author.avatar.url");
        String token = url.substring(url.lastIndexOf('/') + 1);
        assertThat(count("SELECT count(*) FROM idempotency_key WHERE response_body LIKE '%\"author\"%'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM idempotency_key WHERE response_body LIKE ?", "%" + token + "%"))
                .isZero();

        comment(key).andExpect(status().isCreated())
                .andExpect(header().string(IdempotencyInterceptor.REPLAYED_HEADER, "true"))
                .andExpect(jsonPath("$.data.id").value((String) JsonPath.read(created, "$.data.id")))
                .andExpect(jsonPath("$.data.author.avatar.mediaId").value(first))
                .andExpect(jsonPath("$.data.author.avatar.url").value(startsWith("http")));
        String second = attach(TOKEN_USER_B, USER_B).toString();
        comment(key).andExpect(jsonPath("$.data.author.avatar.mediaId").value(second));
        mvc.perform(authed(delete(ME_AVATAR), TOKEN_USER_B)).andExpect(status().isOk());
        comment(key).andExpect(jsonPath("$.data.author").value(hasKey("avatar")))
                .andExpect(jsonPath("$.data.author.avatar").value(nullValue()));
    }

    private UUID attach(String token, UUID account) throws Exception {
        UUID id = readyAvatar(jdbc, store, account, Duration.ZERO);
        mvc.perform(putAvatar(token, id)).andExpect(status().isOk());
        return id;
    }

    private ResultActions comment(String key) throws Exception {
        return mvc.perform(authed(post(commentsPath()), TOKEN_USER_B).header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Đẹp quá\"}"));
    }

    private ResultActions getAs(String path, String token) throws Exception {
        return mvc.perform(authed(get(path), token)).andExpect(status().isOk());
    }

    private static String commentsPath() {
        return PostCommentIT.commentsPath(POST);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
