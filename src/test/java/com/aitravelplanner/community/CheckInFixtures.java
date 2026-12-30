package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.support.TestData;
import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.SavedPlaceIT.loadPlace;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dọn dữ liệu, tạo ảnh và gọi API bài check-in cho test (TASK-187, TASK-188). */
public final class CheckInFixtures {

    public static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    public static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    public static final String HA_NOI = "01900000-0000-7000-8000-000000000001";
    public static final String DA_NANG = "01900000-0000-7000-8000-000000000002";
    /** Điểm tham quan Hà Nội, toạ độ 21.0295, 105.8552. */
    public static final UUID ATTRACTION = UUID.fromString("01900000-0000-7000-8000-0000000e0101");
    /** Điểm tham quan Hà Nội thiếu toạ độ. */
    public static final UUID NO_COORDINATES = UUID.fromString("01900000-0000-7000-8000-0000000e0105");
    /** Quán ăn Hà Nội. */
    public static final UUID DINING = UUID.fromString("01900000-0000-7000-8000-0000000e0109");
    /** Điểm tham quan Đà Nẵng. */
    public static final UUID DA_NANG_PLACE = UUID.fromString("01900000-0000-7000-8000-0000000e0201");
    public static final String NEAR_ATTRACTION = "{\"lat\":21.0296,\"lng\":105.8553}";

    private final MockMvc mvc;
    private final JdbcTemplate jdbc;
    private final MockMediaStorage store;

    public CheckInFixtures(MockMvc mvc, JdbcTemplate jdbc, MockMediaStorage store) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.store = store;
    }

    /** Về đúng dữ liệu mẫu, không có bài check-in, không ai theo dõi ai. */
    public void reset(CommunityMockSeeder seeder) {
        for (String table : new String[]{"notification", "community_saved_check_in", "community_check_in",
                "community_saved_trip", "community_saved_place", "community_trip_copy", "community_post_like",
                "community_comment_like", "community_comment", "community_hidden_post", "community_hidden_author",
                "community_report", "community_link_access", "community_shared_trip", "community_block",
                "community_follow", "community_profile", "media_store_deletion", "media"}) {
            jdbc.update("DELETE FROM " + table);
        }
        jdbc.update("DELETE FROM place WHERE source_ref LIKE 'manual:it-%'");
        TestData.reset(jdbc);
        seeder.seed();
        jdbc.update("DELETE FROM community_follow");
    }

    public void loadPlaces() {
        loadPlace(jdbc, ATTRACTION, HA_NOI, "manual:it-check-in-1");
        loadPlace(jdbc, NO_COORDINATES, HA_NOI, "manual:it-check-in-2");
        loadPlace(jdbc, DINING, HA_NOI, "manual:it-check-in-3");
        loadPlace(jdbc, DA_NANG_PLACE, DA_NANG, "manual:it-check-in-4");
    }

    public UUID photo(UUID account) {
        return photo(account, "checkin", "ready", null);
    }

    public UUID photo(UUID account, String kind, String status, String rejection) {
        return AvatarFixtures.media(jdbc, store, account, kind, status, rejection, Duration.ZERO);
    }

    public static String body(UUID place, String visibility, String extra, UUID... photos) {
        return "{\"placeId\":\"" + place + "\",\"mediaIds\":" + ids(photos) + ",\"visibility\":\"" + visibility + "\""
                + (extra.isEmpty() ? "" : "," + extra) + "}";
    }

    public static String ids(UUID... photos) {
        return Arrays.stream(photos).map(p -> "\"" + p + "\"").collect(Collectors.joining(",", "[", "]"));
    }

    public ResultActions create(String token, String body) throws Exception {
        return create(token, UUID.randomUUID().toString(), body);
    }

    public ResultActions create(String token, String key, String body) throws Exception {
        return mvc.perform(authed(post(ApiPaths.COMMUNITY_POSTS), token).header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    public ResultActions edit(String token, UUID post, String body) throws Exception {
        return mvc.perform(authed(patch(ApiPaths.COMMUNITY_POST.replace("{postId}", post.toString())), token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Đăng một bài một ảnh, trả id. */
    public UUID posted(String token, UUID account, UUID place, String visibility) throws Exception {
        return id(create(token, body(place, visibility, "", photo(account))).andExpect(status().isCreated()));
    }

    public static UUID id(ResultActions created) throws Exception {
        return UUID.fromString(JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.data.id"));
    }

    public void follow(UUID follower, UUID followee) {
        jdbc.update("INSERT INTO community_follow (follower_id, followee_id, created_at) VALUES (?, ?, now())",
                follower, followee);
    }

    public void block(UUID blocker, UUID blocked) {
        jdbc.update("INSERT INTO community_block (blocker_id, blocked_id, created_at) VALUES (?, ?, now())",
                blocker, blocked);
    }

    public int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
