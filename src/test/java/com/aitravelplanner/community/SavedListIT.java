package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.SavedPlaceIT.loadPlace;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-063 · FR-BE-56 · {@code community-api.md} v0.1.2 §2.10 ({@code GET /me/saved}), §3.9. {@code …c0001}:
 * {@code public} của A (§5).
 */
@WebLayerTest
class SavedListIT {

    static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final UUID SHARED_1 = CommunityMockSeeder.SHARED_TRIP_1;
    static final String HA_NOI = "01900000-0000-7000-8000-000000000001";
    static final UUID PLACE_1 = UUID.fromString("01900000-0000-7000-8000-0000000e0101");
    static final UUID PLACE_2 = UUID.fromString("01900000-0000-7000-8000-0000000e0102");
    /** Có trong bảng {@code place} nhưng không còn trong nguồn địa điểm đang dùng ⇒ coi như ngừng dùng. */
    static final UUID PLACE_GONE = UUID.fromString("01900000-0000-7000-8000-0000000e01ff");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    void setUp() {
        reset();
        loadPlace(jdbc, PLACE_1, HA_NOI, "manual:it-saved-list-1");
        loadPlace(jdbc, PLACE_2, HA_NOI, "manual:it-saved-list-2");
        loadPlace(jdbc, PLACE_GONE, HA_NOI, "manual:it-saved-list-gone");
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_saved_trip");
        jdbc.update("DELETE FROM community_saved_place");
        jdbc.update("DELETE FROM place WHERE source_ref LIKE 'manual:it-%'");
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
    void savedTrip_hiddenWhilePrivateOrBlocked_backWhenPublic() throws Exception {
        mvc.perform(authed(put(ApiPaths.COMMUNITY_SAVED_SHARED_TRIP.replace("{sharedTripId}", SHARED_1.toString())),
                TOKEN_USER_B)).andExpect(status().isOk());
        list("shared_trip", TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].kind").value("shared_trip"))
                .andExpect(jsonPath("$.data[0].note").isEmpty())
                .andExpect(jsonPath("$.data[0].place").isEmpty())
                .andExpect(jsonPath("$.data[0].sharedTrip.id").value(SHARED_1.toString()))
                .andExpect(jsonPath("$.data[0].sharedTrip.isSaved").value(true))
                .andExpect(jsonPath("$.pagination.total").value(1));

        jdbc.update("UPDATE community_shared_trip SET level = 'private', link_token = NULL WHERE id = ?", SHARED_1);
        list("shared_trip", TOKEN_USER_B)
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(0));

        jdbc.update("UPDATE community_shared_trip SET level = 'public', link_token = 'mock-link-0001' WHERE id = ?",
                SHARED_1);
        list("shared_trip", TOKEN_USER_B).andExpect(jsonPath("$.data[0].sharedTrip.id").value(SHARED_1.toString()));

        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_B.toString())), TOKEN_USER_A))
                .andExpect(status().isOk());
        list("shared_trip", TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(0)));
        // Dòng lưu vẫn còn.
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM community_saved_trip WHERE account_id = ?", Integer.class, USER_B)).isEqualTo(1);
    }

    // TC-02
    @Test
    void savedPlaces_skipGone_newestFirst_withNote() throws Exception {
        savePlace(PLACE_1, "{\"note\":\"Sáng\"}");
        jdbc.update("INSERT INTO community_saved_place (account_id, place_id, note, saved_at) "
                + "VALUES (?, ?, 'Cũ', now())", USER_B, PLACE_GONE);
        savePlace(PLACE_2, "{}");
        // Thứ tự lưu rõ ràng: 1 cũ nhất, rồi nơi đã ngừng dùng, rồi 2.
        jdbc.update("UPDATE community_saved_place SET saved_at = TIMESTAMPTZ '2026-12-01T01:00:00Z' WHERE place_id = ?",
                PLACE_1);
        jdbc.update("UPDATE community_saved_place SET saved_at = TIMESTAMPTZ '2026-12-01T02:00:00Z' WHERE place_id = ?",
                PLACE_GONE);
        jdbc.update("UPDATE community_saved_place SET saved_at = TIMESTAMPTZ '2026-12-01T03:00:00Z' WHERE place_id = ?",
                PLACE_2);

        list("place", TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].kind").value("place"))
                .andExpect(jsonPath("$.data[0].place.id").value(PLACE_2.toString()))
                .andExpect(jsonPath("$.data[0].note").isEmpty())
                .andExpect(jsonPath("$.data[0].sharedTrip").isEmpty())
                .andExpect(jsonPath("$.data[1].place.id").value(PLACE_1.toString()))
                .andExpect(jsonPath("$.data[1].note").value("Sáng"))
                .andExpect(jsonPath("$.pagination.total").value(2));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_SAVED).param("kind", "place").param("limit", "1")
                        .param("offset", "1"), TOKEN_USER_B))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].place.id").value(PLACE_1.toString()))
                .andExpect(jsonPath("$.pagination.total").value(2));
        // Người khác không thấy.
        list("place", TOKEN_USER_A).andExpect(jsonPath("$.data", hasSize(0)));
    }

    // TC-03
    @Test
    void kindMissingOrInvalid_422() throws Exception {
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_SAVED), TOKEN_USER_B))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("kind"));
        list("x", TOKEN_USER_B)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_SAVED).param("kind", "place").param("limit", "51"),
                        TOKEN_USER_B))
                .andExpect(status().isUnprocessableEntity());
    }

    private void savePlace(UUID placeId, String body) throws Exception {
        mvc.perform(authed(put(ApiPaths.COMMUNITY_SAVED_PLACE.replace("{placeId}", placeId.toString())), TOKEN_USER_B)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }

    private ResultActions list(String kind, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_SAVED).param("kind", kind), token));
    }
}
