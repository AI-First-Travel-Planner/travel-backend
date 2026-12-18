package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-065 · FR-T065-4 · {@code community-api.md} v0.1.2 §2.11 ({@code places/{placeId}/shared-trips}). Bỏ chia sẻ mẫu;
 * chuyến dựng tại chỗ, mỗi chuyến một hoạt động. X = {@code …e0101}, Y = {@code …e0102} (Hà Nội, nguồn mock).
 */
@WebLayerTest
class PlaceSharedTripsIT {

    static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final String HA_NOI = "01900000-0000-7000-8000-000000000001";
    static final String X = "01900000-0000-7000-8000-0000000e0101";
    static final String Y = "01900000-0000-7000-8000-0000000e0102";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    UUID postA;

    @BeforeEach
    void setUp() throws Exception {
        reset();
        jdbc.update("DELETE FROM community_saved_trip");
        jdbc.update("DELETE FROM community_trip_copy");
        jdbc.update("DELETE FROM community_post_like");
        jdbc.update("DELETE FROM community_comment_like");
        jdbc.update("DELETE FROM community_comment");
        jdbc.update("DELETE FROM community_link_access");
        jdbc.update("DELETE FROM community_shared_trip");
        UUID userC = register(mvc, TOKEN_GOOGLE_NEW);
        postA = share(USER_A, trip(USER_A, X), "public", Instant.parse("2026-12-01T02:00:00Z"));
        share(USER_B, trip(USER_B, X), "link", Instant.parse("2026-12-01T03:00:00Z"));
        share(userC, trip(userC, Y), "public", Instant.parse("2026-12-01T04:00:00Z"));
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_saved_trip");
        jdbc.update("DELETE FROM community_trip_copy");
        jdbc.update("DELETE FROM community_post_like");
        jdbc.update("DELETE FROM community_comment_like");
        jdbc.update("DELETE FROM community_comment");
        jdbc.update("DELETE FROM community_hidden_post");
        jdbc.update("DELETE FROM community_hidden_author");
        jdbc.update("DELETE FROM community_report");
        jdbc.update("DELETE FROM community_link_access");
        jdbc.update("DELETE FROM community_shared_trip");
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        TestData.reset(jdbc);
        seeder.seed();
    }

    // TC-05
    @Test
    void onlyPublicTripsVisitingPlace() throws Exception {
        list(X, TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(postA.toString()))
                .andExpect(jsonPath("$.pagination.total").value(1));
        // Chuyến của mình chỉ khi public: B không thấy bài link của chính mình ở đây.
        list(X, TOKEN_USER_A).andExpect(jsonPath("$.data[0].id").value(postA.toString()));
        list(Y, TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(1)));
    }

    // TC-06
    @Test
    void removedFromItinerary_private_hidden_block_notListed() throws Exception {
        UUID trip = jdbc.queryForObject("SELECT trip_id FROM community_shared_trip WHERE id = ?", UUID.class, postA);
        jdbc.update("UPDATE itinerary_activity SET place_id = ?::uuid WHERE day_id IN (SELECT d.id FROM itinerary_day d "
                + "JOIN itinerary i ON i.id = d.itinerary_id WHERE i.trip_id = ?)", Y, trip);
        list(X, TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(0)));
        jdbc.update("UPDATE itinerary_activity SET place_id = ?::uuid WHERE day_id IN (SELECT d.id FROM itinerary_day d "
                + "JOIN itinerary i ON i.id = d.itinerary_id WHERE i.trip_id = ?)", X, trip);
        list(X, TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(1)));

        jdbc.update("UPDATE community_shared_trip SET level = 'private', link_token = NULL WHERE id = ?", postA);
        list(X, TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(0)));
        jdbc.update("UPDATE community_shared_trip SET level = 'public', link_token = ? WHERE id = ?",
                "p" + postA.toString().replace("-", ""), postA);
        list(X, TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(1)));

        jdbc.update("INSERT INTO community_hidden_post (account_id, shared_trip_id, created_at) VALUES (?, ?, now())",
                USER_B, postA);
        list(X, TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(0)));
        list(X, TOKEN_GOOGLE_NEW).andExpect(jsonPath("$.data", hasSize(1)));

        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_A.toString())), TOKEN_GOOGLE_NEW))
                .andExpect(status().isOk());
        list(X, TOKEN_GOOGLE_NEW).andExpect(jsonPath("$.data", hasSize(0)));
    }

    private ResultActions list(String placeId, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_PLACE_SHARED_TRIPS.replace("{placeId}", placeId)), token));
    }

    /** Chuyến một ngày Hà Nội, có lịch một hoạt động ở {@code place}. */
    private UUID trip(UUID owner, String place) {
        UUID trip = UUID.randomUUID();
        jdbc.update("INSERT INTO trip (id, account_id, version, start_date, end_date, budget_vnd, traveler_count, "
                + "timezone, created_at, updated_at) VALUES (?, ?, 1, DATE '2027-04-01', DATE '2027-04-01', 3000000, "
                + "1, 'Asia/Ho_Chi_Minh', now(), now())", trip, owner);
        jdbc.update("INSERT INTO trip_destination (trip_id, position, destination_id) VALUES (?, 1, ?::uuid)", trip,
                HA_NOI);
        UUID itinerary = UUID.randomUUID();
        UUID day = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary (id, trip_id, version, source_option_kind, source_option_id, timezone, "
                + "unscheduled_suggestions, lodging_options, selected_at, updated_at) "
                + "VALUES (?, ?, 1, 'valid', ?, 'Asia/Ho_Chi_Minh', '[]'::jsonb, '[]'::jsonb, now(), now())",
                itinerary, trip, UUID.randomUUID());
        jdbc.update("INSERT INTO itinerary_day (id, itinerary_id, day_date, day_index, destination_id, "
                + "is_intercity_travel_day, dining_options) VALUES (?, ?, DATE '2027-04-01', 1, ?::uuid, false, "
                + "'[]'::jsonb)", day, itinerary, HA_NOI);
        jdbc.update("INSERT INTO itinerary_activity (id, day_id, place_id, start_time, end_time, is_pinned, "
                + "is_manually_edited, created_at, updated_at) VALUES (?, ?, ?::uuid, '09:00'::time, '09:45'::time, false, "
                + "false, now(), now())", UUID.randomUUID(), day, place);
        return trip;
    }

    private UUID share(UUID owner, UUID trip, String level, Instant contentUpdatedAt) {
        UUID id = UUID.randomUUID();
        Timestamp t = Timestamp.from(contentUpdatedAt);
        jdbc.update("INSERT INTO community_shared_trip (id, trip_id, owner_id, level, link_token, show_dates, "
                        + "show_cost, caption, published_at, content_updated_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, true, true, NULL, ?, ?, ?, ?)",
                id, trip, owner, level, "p" + id.toString().replace("-", ""), "public".equals(level) ? t : null, t, t,
                t);
        return id;
    }
}
