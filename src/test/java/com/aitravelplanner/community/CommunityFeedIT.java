package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.persistence.CommunityFeedRepository;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-056 · FR-BE-53 · {@code community-api.md} v0.1.2 §2.7, §3.7 ({@code FeedTab}, {@code FeedItemKind}), §3.8.
 * Người xem là B. Người đăng: A (user-a), C (google-new), D, E (tài khoản dựng bằng SQL).
 */
@WebLayerTest
class CommunityFeedIT {

    static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final String HA_NOI = "01900000-0000-7000-8000-000000000001";
    static final String DA_NANG = "01900000-0000-7000-8000-000000000002";
    static final String DA_LAT = "01900000-0000-7000-8000-000000000004";
    static final String FEED_SUB = "feed-it-";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    CommunityFeedRepository feedRepository;

    UUID userC;
    UUID userD;
    UUID userE;
    UUID postA;
    UUID postC;
    UUID postD;
    UUID postE;

    @BeforeEach
    void setUp() throws Exception {
        reset();
        // Bỏ chia sẻ và theo dõi mẫu: bảng tin chỉ có các bài dựng dưới đây.
        jdbc.update("DELETE FROM community_link_access");
        jdbc.update("DELETE FROM community_shared_trip");
        jdbc.update("DELETE FROM community_follow");
        userC = register(mvc, TOKEN_GOOGLE_NEW);
        userD = account("d");
        userE = account("e");
        // C cũ nhất, rồi A, rồi D (mới nhất).
        postC = share(userC, trip(userC, DA_LAT), "public", at("2026-12-01T01:00:00Z"));
        postA = share(USER_A, trip(USER_A, DA_NANG), "public", at("2026-12-01T02:00:00Z"));
        postD = share(userD, trip(userD, HA_NOI), "public", at("2026-12-01T03:00:00Z"));
        postE = share(userE, trip(userE, HA_NOI), "link", at("2026-12-01T04:00:00Z"));
        follow(USER_B, userC);
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_hidden_post");
        jdbc.update("DELETE FROM community_hidden_author");
        jdbc.update("DELETE FROM community_report");
        jdbc.update("DELETE FROM community_link_access");
        jdbc.update("DELETE FROM community_shared_trip");
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        TestData.reset(jdbc);
        jdbc.update("DELETE FROM account WHERE firebase_uid LIKE ?", FEED_SUB + "%");
        seeder.seed();
    }

    // TC-01
    @Test
    void forYou_allPublic_newestFirst_following_onlyFollowed() throws Exception {
        feed(TOKEN_USER_B, "for_you")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].kind").value("shared_trip"))
                .andExpect(jsonPath("$.data[0].sharedTrip.author.accountId").value(userD.toString()))
                .andExpect(jsonPath("$.data[0].sharedTrip", org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.hasKey("itinerary"))))
                .andExpect(jsonPath("$.pagination.total").value(3));
        assertThat(ids(TOKEN_USER_B, "for_you")).containsExactly(postD, postA, postC);
        assertThat(ids(TOKEN_USER_B, "following")).containsExactly(postC);
        feed(TOKEN_USER_B, "following").andExpect(jsonPath("$.pagination.total").value(1));
    }

    // TC-01 (bài của mình: có ở Dành cho bạn, không có ở Bạn bè)
    @Test
    void ownPost_inForYou_notInFollowing() throws Exception {
        UUID mine = share(USER_B, trip(USER_B, HA_NOI), "public", at("2026-12-01T05:00:00Z"));
        follow(USER_B, USER_A);

        assertThat(ids(TOKEN_USER_B, "for_you")).containsExactly(mine, postD, postA, postC);
        assertThat(ids(TOKEN_USER_B, "following")).containsExactly(postA, postC);
    }

    // TC-02
    @Test
    void hiddenPostAndAuthor_removed() throws Exception {
        mvc.perform(authed(put(ApiPaths.COMMUNITY_HIDDEN_POST.replace("{postId}", postD.toString())), TOKEN_USER_B))
                .andExpect(status().isOk());
        mvc.perform(authed(put(ApiPaths.COMMUNITY_HIDDEN_AUTHOR.replace("{accountId}", USER_A.toString())),
                TOKEN_USER_B)).andExpect(status().isOk());

        assertThat(ids(TOKEN_USER_B, "for_you")).containsExactly(postC);
        feed(TOKEN_USER_B, "for_you").andExpect(jsonPath("$.pagination.total").value(1));
        // Chỉ ảnh hưởng người ẩn.
        assertThat(ids(TOKEN_USER_A, "for_you")).containsExactly(postD, postA, postC);
    }

    // TC-03
    @Test
    void blockEitherWay_hidesPostsBothWays() throws Exception {
        UUID postB = share(USER_B, trip(USER_B, HA_NOI), "public", at("2026-12-01T05:00:00Z"));
        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_B.toString())), TOKEN_USER_A))
                .andExpect(status().isOk());

        assertThat(ids(TOKEN_USER_B, "for_you")).containsExactly(postB, postD, postC);
        assertThat(ids(TOKEN_USER_A, "for_you")).containsExactly(postD, postA, postC);
    }

    // TC-04
    @Test
    void captionChange_movesPostToTop() throws Exception {
        UUID tripC = jdbc.queryForObject("SELECT trip_id FROM community_shared_trip WHERE id = ?", UUID.class, postC);
        mvc.perform(authed(put(ApiPaths.COMMUNITY_TRIP_SHARE.replace("{tripId}", tripC.toString())), TOKEN_GOOGLE_NEW)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"level\":\"public\",\"caption\":\"Mới\"}"))
                .andExpect(status().isOk());

        assertThat(ids(TOKEN_USER_B, "for_you")).containsExactly(postC, postD, postA);
    }

    // TC-05
    @Test
    void destinationFilter() throws Exception {
        assertThat(ids(TOKEN_USER_B, "for_you", "destinationId", DA_LAT)).containsExactly(postC);
        mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED).param("tab", "for_you").param("destinationId", DA_LAT),
                        TOKEN_USER_B))
                .andExpect(jsonPath("$.data[0].sharedTrip.destinations[0].id").value(DA_LAT))
                .andExpect(jsonPath("$.pagination.total").value(1));
        assertThat(ids(TOKEN_USER_B, "for_you", "destinationId", UUID.randomUUID().toString())).isEmpty();
        assertThat(ids(TOKEN_USER_B, "following", "destinationId", HA_NOI)).isEmpty();
    }

    // TC-06
    @Test
    void invalidParams_422() throws Exception {
        mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED), TOKEN_USER_B))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED).param("tab", "x"), TOKEN_USER_B))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED).param("tab", "for_you").param("limit", "51"), TOKEN_USER_B))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED).param("tab", "for_you").param("offset", "-1"), TOKEN_USER_B))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED).param("tab", "for_you").param("destinationId", "x"),
                TOKEN_USER_B)).andExpect(status().isUnprocessableEntity());
    }

    // Phân trang
    @Test
    void pagination() throws Exception {
        mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED).param("tab", "for_you").param("limit", "2")
                        .param("offset", "1"), TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].sharedTrip.id").value(postA.toString()))
                .andExpect(jsonPath("$.data[1].sharedTrip.id").value(postC.toString()))
                .andExpect(jsonPath("$.pagination.limit").value(2))
                .andExpect(jsonPath("$.pagination.offset").value(1))
                .andExpect(jsonPath("$.pagination.total").value(3));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED).param("tab", "for_you").param("offset", "10"),
                        TOKEN_USER_B))
                .andExpect(jsonPath("$.data.length()").value(0))
                .andExpect(jsonPath("$.pagination.total").value(3));
    }

    // Review: lọc điểm đến với tập id rất lớn (vượt giới hạn tham số bind của JDBC) không được lỗi.
    @Test
    void destinationFilter_hugeTripIdSet_doesNotFail() {
        java.util.Set<UUID> tripIds = new java.util.HashSet<>();
        UUID tripC = jdbc.queryForObject("SELECT trip_id FROM community_shared_trip WHERE id = ?", UUID.class, postC);
        tripIds.add(tripC);
        for (int i = 0; i < 70_000; i++) {
            tripIds.add(UUID.randomUUID());
        }
        var page = feedRepository.page(USER_B, com.aitravelplanner.community.domain.FeedTab.FOR_YOU, tripIds, 20, 0);
        assertThat(page.items()).extracting(r -> r.id()).containsExactly(postC);
        assertThat(page.total()).isEqualTo(1);
    }

    // Chưa đăng nhập
    @Test
    void unauthenticated_401() throws Exception {
        mvc.perform(get(ApiPaths.COMMUNITY_FEED).param("tab", "for_you")).andExpect(status().isUnauthorized());
    }

    private ResultActions feed(String token, String tab) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED).param("tab", tab), token));
    }

    private List<UUID> ids(String token, String tab, String... extra) throws Exception {
        var req = get(ApiPaths.COMMUNITY_FEED).param("tab", tab);
        for (int i = 0; i + 1 < extra.length; i += 2) {
            req = req.param(extra[i], extra[i + 1]);
        }
        MockHttpServletResponse r = mvc.perform(authed(req, token)).andReturn().getResponse();
        assertThat(r.getStatus()).isEqualTo(200);
        List<String> raw = JsonPath.read(r.getContentAsString(), "$.data[*].sharedTrip.id");
        return raw.stream().map(UUID::fromString).toList();
    }

    private UUID account(String suffix) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO account (id, firebase_uid, email, email_verification, sign_in_methods, created_at, "
                + "updated_at) VALUES (?, ?, ?, 'not_required', ARRAY['google']::varchar(32)[], now(), now())",
                id, FEED_SUB + suffix, FEED_SUB + suffix + "@example.com");
        return id;
    }

    /** Chuyến một ngày, một điểm đến, có lịch một hoạt động. */
    private UUID trip(UUID owner, String destination) {
        UUID trip = UUID.randomUUID();
        jdbc.update("INSERT INTO trip (id, account_id, version, start_date, end_date, budget_vnd, traveler_count, "
                + "timezone, created_at, updated_at) VALUES (?, ?, 1, DATE '2027-04-01', DATE '2027-04-01', 3000000, "
                + "1, 'Asia/Ho_Chi_Minh', now(), now())", trip, owner);
        jdbc.update("INSERT INTO trip_destination (trip_id, position, destination_id) VALUES (?, 1, ?::uuid)", trip,
                destination);
        UUID itinerary = UUID.randomUUID();
        UUID day = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary (id, trip_id, version, source_option_kind, source_option_id, timezone, "
                + "unscheduled_suggestions, lodging_options, selected_at, updated_at) "
                + "VALUES (?, ?, 1, 'valid', ?, 'Asia/Ho_Chi_Minh', '[]'::jsonb, '[]'::jsonb, now(), now())",
                itinerary, trip, UUID.randomUUID());
        jdbc.update("INSERT INTO itinerary_day (id, itinerary_id, day_date, day_index, destination_id, "
                + "is_intercity_travel_day, dining_options) VALUES (?, ?, DATE '2027-04-01', 1, ?::uuid, false, "
                + "'[]'::jsonb)", day, itinerary, destination);
        jdbc.update("INSERT INTO itinerary_activity (id, day_id, place_id, start_time, end_time, is_pinned, "
                + "is_manually_edited, created_at, updated_at) VALUES (?, ?, ?::uuid, '09:00', '09:45', false, false, "
                + "now(), now())", UUID.randomUUID(), day, placeOf(destination));
        return trip;
    }

    private UUID share(UUID owner, UUID trip, String level, Instant contentUpdatedAt) {
        UUID id = UUID.randomUUID();
        Timestamp t = Timestamp.from(contentUpdatedAt);
        jdbc.update("INSERT INTO community_shared_trip (id, trip_id, owner_id, level, link_token, show_dates, "
                        + "show_cost, caption, published_at, content_updated_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, true, true, NULL, ?, ?, ?, ?)",
                id, trip, owner, level, "f" + id.toString().replace("-", ""), "public".equals(level) ? t : null, t, t, t);
        return id;
    }

    private void follow(UUID follower, UUID followee) {
        jdbc.update("INSERT INTO community_follow (follower_id, followee_id, created_at) VALUES (?, ?, now())",
                follower, followee);
    }

    /** Địa điểm mock đầu tiên của điểm đến ({@code MockPlaceSource}: {@code …e{DD}01}). */
    private static String placeOf(String destination) {
        return "01900000-0000-7000-8000-0000000e" + destination.substring(destination.length() - 2) + "01";
    }

    private static Instant at(String iso) {
        return Instant.parse(iso);
    }
}
