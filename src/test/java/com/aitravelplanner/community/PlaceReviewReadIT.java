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
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.community.SavedPlaceIT.loadPlace;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-065 · FR-BE-57 · {@code community-api.md} v0.1.2 §2.11 ({@code reviews}, {@code review-summary}), §3.10, §3.11.
 * §5: {@code …e0101} có 3 đánh giá (A 4 sao, B 5 sao, tài khoản số điện thoại 3 sao) sau khi nạp nơi; {@code …e0102}
 * chưa có. C = google-new.
 */
@WebLayerTest
class PlaceReviewReadIT {

    static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    static final String HA_NOI = "01900000-0000-7000-8000-000000000001";
    static final UUID PLACE_1 = CommunityMockSeeder.REVIEW_PLACE;
    static final UUID PLACE_2 = UUID.fromString("01900000-0000-7000-8000-0000000e0102");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    void setUp() {
        reset();
        loadPlace(jdbc, PLACE_1, HA_NOI, "manual:it-review-read-1");
        loadPlace(jdbc, PLACE_2, HA_NOI, "manual:it-review-read-2");
        seeder.seed();
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_review");
        jdbc.update("DELETE FROM place WHERE source_ref LIKE 'manual:it-%'");
        jdbc.update("DELETE FROM community_block");
        TestData.reset(jdbc);
        seeder.seed();
    }

    // TC-01
    @Test
    void summary_threeSeeded_andEmpty() throws Exception {
        summary(PLACE_1, TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.placeId").value(PLACE_1.toString()))
                .andExpect(jsonPath("$.data.count").value(3))
                .andExpect(jsonPath("$.data.averageStars").value(4.0))
                .andExpect(jsonPath("$.data.myReview.stars").value(5))
                .andExpect(jsonPath("$.data.myReview.isMine").value(true));
        summary(PLACE_2, TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(0))
                .andExpect(jsonPath("$.data.averageStars").isEmpty())
                .andExpect(jsonPath("$.data.myReview").isEmpty());

        // Mới trước: số điện thoại (3), B (5), A (4).
        reviews(PLACE_1, TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(3)))
                .andExpect(jsonPath("$.data[0].stars").value(3))
                .andExpect(jsonPath("$.data[1].stars").value(5))
                .andExpect(jsonPath("$.data[1].isMine").value(true))
                .andExpect(jsonPath("$.data[2].stars").value(4))
                .andExpect(jsonPath("$.data[2].author.accountId").value(USER_A.toString()))
                .andExpect(jsonPath("$.data[2].isMine").value(false))
                .andExpect(jsonPath("$.pagination.total").value(3));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_PLACE_REVIEWS.replace("{placeId}", PLACE_1.toString()))
                        .param("limit", "1").param("offset", "2"), TOKEN_USER_B))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].stars").value(4))
                .andExpect(jsonPath("$.pagination.total").value(3));
        reviews(PLACE_2, TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(0)));
    }

    // TC-02
    @Test
    void writeThenDelete_recomputed() throws Exception {
        register(mvc, TOKEN_GOOGLE_NEW);
        mvc.perform(authed(put(ApiPaths.COMMUNITY_PLACE_MY_REVIEW.replace("{placeId}", PLACE_1.toString())),
                        TOKEN_GOOGLE_NEW).contentType(MediaType.APPLICATION_JSON).content("{\"stars\":2}"))
                .andExpect(status().isCreated());
        summary(PLACE_1, TOKEN_GOOGLE_NEW)
                .andExpect(jsonPath("$.data.count").value(4))
                .andExpect(jsonPath("$.data.averageStars").value(3.5))
                .andExpect(jsonPath("$.data.myReview.stars").value(2));

        mvc.perform(authed(delete(ApiPaths.COMMUNITY_PLACE_MY_REVIEW.replace("{placeId}", PLACE_1.toString())),
                TOKEN_GOOGLE_NEW)).andExpect(status().isOk());
        summary(PLACE_1, TOKEN_GOOGLE_NEW)
                .andExpect(jsonPath("$.data.count").value(3))
                .andExpect(jsonPath("$.data.averageStars").value(4.0))
                .andExpect(jsonPath("$.data.myReview").isEmpty());
    }

    // TC-03
    @Test
    void blockedAuthor_excludedFromListAndSummary() throws Exception {
        UUID userC = register(mvc, TOKEN_GOOGLE_NEW);
        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", userC.toString())), TOKEN_USER_A))
                .andExpect(status().isOk());

        reviews(PLACE_1, TOKEN_GOOGLE_NEW)
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[*].author.accountId",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(USER_A.toString()))))
                .andExpect(jsonPath("$.pagination.total").value(2));
        summary(PLACE_1, TOKEN_GOOGLE_NEW)
                .andExpect(jsonPath("$.data.count").value(2))
                .andExpect(jsonPath("$.data.averageStars").value(4.0));
        // Người không dính chặn vẫn thấy đủ.
        summary(PLACE_1, TOKEN_USER_B).andExpect(jsonPath("$.data.count").value(3));
    }

    // TC-04
    @Test
    void unknownPlace_404_allThree() throws Exception {
        UUID unknown = UUID.randomUUID();
        reviews(unknown, TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
        summary(unknown, TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_PLACE_SHARED_TRIPS.replace("{placeId}", unknown.toString())),
                        TOKEN_USER_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_PLACE_REVIEW_SUMMARY.replace("{placeId}", "not-a-uuid")),
                        TOKEN_USER_B))
                .andExpect(status().isNotFound());
        mvc.perform(authed(get(ApiPaths.COMMUNITY_PLACE_REVIEWS.replace("{placeId}", PLACE_1.toString()))
                        .param("limit", "0"), TOKEN_USER_B))
                .andExpect(status().isUnprocessableEntity());
    }

    private ResultActions summary(UUID placeId, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_PLACE_REVIEW_SUMMARY.replace("{placeId}",
                placeId.toString())), token));
    }

    private ResultActions reviews(UUID placeId, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_PLACE_REVIEWS.replace("{placeId}", placeId.toString())),
                token));
    }
}
