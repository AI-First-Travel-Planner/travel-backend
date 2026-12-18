package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.trip.persistence.TripMockSeeder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-062 · FR-BE-56 · {@code community-api.md} v0.1.2 §2.10 (saved shared-trips), §3.9. {@code …c0001}:
 * {@code public} của A; {@code …c0002}: {@code link} của B (§5). C = google-new.
 */
@WebLayerTest
class SavedTripIT {

    static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final UUID SHARED_1 = CommunityMockSeeder.SHARED_TRIP_1;
    static final UUID SHARED_2 = CommunityMockSeeder.SHARED_TRIP_2;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    void setUp() {
        reset();
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_saved_trip");
        jdbc.update("DELETE FROM community_trip_copy");
        jdbc.update("DELETE FROM community_post_like");
        jdbc.update("DELETE FROM community_comment_like");
        jdbc.update("DELETE FROM community_comment");
        jdbc.update("DELETE FROM community_hidden_post");
        jdbc.update("DELETE FROM community_report");
        jdbc.update("DELETE FROM community_link_access");
        jdbc.update("DELETE FROM community_shared_trip");
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        TestData.reset(jdbc);
        seeder.seed();
    }

    // TC-01
    @Test
    void saveTwice_oneRow_thenUnsave() throws Exception {
        for (int i = 0; i < 2; i++) {
            save(SHARED_1, TOKEN_USER_B)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.kind").value("shared_trip"))
                    .andExpect(jsonPath("$.data.savedAt").isNotEmpty())
                    .andExpect(jsonPath("$.data.note").isEmpty())
                    .andExpect(jsonPath("$.data.place").isEmpty())
                    .andExpect(jsonPath("$.data.sharedTrip.id").value(SHARED_1.toString()))
                    .andExpect(jsonPath("$.data.sharedTrip.isSaved").value(true))
                    .andExpect(jsonPath("$.data.sharedTrip.saveCount").value(1));
        }
        assertThat(count("SELECT count(*) FROM community_saved_trip WHERE account_id = ?", USER_B)).isEqualTo(1);
        for (int i = 0; i < 2; i++) {
            unsave(SHARED_1, TOKEN_USER_B)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.isSaved").value(false));
        }
        assertThat(count("SELECT count(*) FROM community_saved_trip")).isZero();
    }

    // TC-02
    @Test
    void ownTrip_422_linkNotOpened_404() throws Exception {
        save(SHARED_1, TOKEN_USER_A)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_SAVE_OWN_TRIP"));
        save(SHARED_2, TOKEN_USER_A)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_SHARED_TRIP_NOT_FOUND"));
        unsave(SHARED_2, TOKEN_USER_A)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_SHARED_TRIP_NOT_FOUND"));
        mvc.perform(authed(put(ApiPaths.COMMUNITY_SAVED_SHARED_TRIP.replace("{sharedTripId}", "not-a-uuid")),
                        TOKEN_USER_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_SHARED_TRIP_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM community_saved_trip")).isZero();
    }

    // TC-03
    @Test
    void blockedAfterSaving_unsave404_rowKept() throws Exception {
        save(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_B.toString())), TOKEN_USER_A))
                .andExpect(status().isOk());

        unsave(SHARED_1, TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_SHARED_TRIP_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM community_saved_trip WHERE account_id = ?", USER_B)).isEqualTo(1);
    }

    // TC-04
    @Test
    void sharedTrip_saveCountAndIsSaved() throws Exception {
        register(mvc, TOKEN_GOOGLE_NEW);
        save(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        save(SHARED_1, TOKEN_GOOGLE_NEW).andExpect(jsonPath("$.data.sharedTrip.saveCount").value(2));

        sharedTrip(SHARED_1, TOKEN_USER_B)
                .andExpect(jsonPath("$.data.saveCount").value(2))
                .andExpect(jsonPath("$.data.isSaved").value(true));
        sharedTrip(SHARED_1, TOKEN_USER_A)
                .andExpect(jsonPath("$.data.saveCount").value(2))
                .andExpect(jsonPath("$.data.isSaved").value(false));
    }

    // TC-05
    @Test
    void deletingAccount_decreasesSaveCount() throws Exception {
        UUID userC = register(mvc, TOKEN_GOOGLE_NEW);
        save(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        save(SHARED_1, TOKEN_GOOGLE_NEW).andExpect(status().isOk());
        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        sharedTrip(SHARED_1, TOKEN_USER_B).andExpect(jsonPath("$.data.saveCount").value(1));
        assertThat(count("SELECT count(*) FROM community_saved_trip WHERE account_id = ?", userC)).isZero();
    }

    // TC-06
    @Test
    void ownerDeletesTrip_savedRowsGone() throws Exception {
        save(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID.replace("{tripId}", TripMockSeeder.TRIP_1.toString())),
                        TOKEN_USER_A))
                .andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM community_saved_trip")).isZero();
    }

    private ResultActions save(UUID id, String token) throws Exception {
        return mvc.perform(authed(put(ApiPaths.COMMUNITY_SAVED_SHARED_TRIP.replace("{sharedTripId}", id.toString())),
                token));
    }

    private ResultActions unsave(UUID id, String token) throws Exception {
        return mvc.perform(authed(delete(ApiPaths.COMMUNITY_SAVED_SHARED_TRIP.replace("{sharedTripId}",
                id.toString())), token));
    }

    private ResultActions sharedTrip(UUID id, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_SHARED_TRIP.replace("{sharedTripId}", id.toString())), token));
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
