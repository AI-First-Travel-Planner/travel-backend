package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.community.SavedPlaceIT.loadPlace;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-064 · FR-BE-57 · {@code community-api.md} v0.1.2 §2.11 ({@code reviews/me}), §3.10, §5. Chạy mock: test tự nạp
 * dòng {@code place} cho {@code …e0101}, {@code …e0102} (TASK-064 §11).
 */
@WebLayerTest
class PlaceReviewWriteIT {

    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final String HA_NOI = "01900000-0000-7000-8000-000000000001";
    static final UUID PLACE_1 = UUID.fromString("01900000-0000-7000-8000-0000000e0101");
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
        loadPlace(jdbc, PLACE_1, HA_NOI, "manual:it-review-1");
        loadPlace(jdbc, PLACE_2, HA_NOI, "manual:it-review-2");
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_review");
        jdbc.update("DELETE FROM place WHERE source_ref LIKE 'manual:it-%'");
        TestData.reset(jdbc);
        seeder.seed();
    }

    // TC-01
    @Test
    void create201_thenReplace200_oneRow() throws Exception {
        review(PLACE_2, TOKEN_USER_B, "{\"stars\":4,\"content\":\"  Đẹp  \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.placeId").value(PLACE_2.toString()))
                .andExpect(jsonPath("$.data.stars").value(4))
                .andExpect(jsonPath("$.data.content").value("Đẹp"))
                .andExpect(jsonPath("$.data.isMine").value(true))
                .andExpect(jsonPath("$.data.author.accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data.createdAt").isNotEmpty());
        review(PLACE_2, TOKEN_USER_B, "{\"stars\":5}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stars").value(5))
                .andExpect(jsonPath("$.data.content").isEmpty());
        assertThat(count("SELECT count(*) FROM community_review WHERE account_id = ?", USER_B)).isEqualTo(1);
    }

    // TC-02
    @Test
    void invalidStarsOrContent_422() throws Exception {
        for (String stars : List.of("0", "6", "4.5", "\"4\"", "null")) {
            review(PLACE_2, TOKEN_USER_B, "{\"stars\":" + stars + "}")
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("stars"));
        }
        review(PLACE_2, TOKEN_USER_B, "{}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("stars"));
        review(PLACE_2, TOKEN_USER_B, "{\"stars\":3,\"content\":\"" + "a".repeat(1001) + "\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("content"));
        review(PLACE_2, TOKEN_USER_B, "{\"stars\":3,\"content\":\"" + "a".repeat(1000) + "\"}")
                .andExpect(status().isCreated());
    }

    // TC-03
    @Test
    void deleteThenDeleteAgain_404() throws Exception {
        review(PLACE_2, TOKEN_USER_B, "{\"stars\":4}").andExpect(status().isCreated());
        unreview(PLACE_2, TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedAt").isNotEmpty());
        unreview(PLACE_2, TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_REVIEW_NOT_FOUND"));
    }

    // TC-04
    @Test
    void unknownPlace_404() throws Exception {
        review(UUID.randomUUID(), TOKEN_USER_B, "{\"stars\":4}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
        unreview(UUID.randomUUID(), TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
        mvc.perform(authed(put(ApiPaths.COMMUNITY_PLACE_MY_REVIEW.replace("{placeId}", "not-a-uuid")), TOKEN_USER_B)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stars\":4}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
        // Có trong nguồn địa điểm nhưng chưa nạp vào bảng place (chạy mock).
        review(UUID.fromString("01900000-0000-7000-8000-0000000e0103"), TOKEN_USER_B, "{\"stars\":4}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
    }

    // §2.11: nơi đã ngừng dùng ⇒ 404 của nơi, kể cả khi xoá đánh giá cũ.
    @Test
    void retiredPlace_delete404_reviewKept() throws Exception {
        UUID gone = UUID.fromString("01900000-0000-7000-8000-0000000e01ff");
        loadPlace(jdbc, gone, HA_NOI, "manual:it-review-gone");
        jdbc.update("INSERT INTO community_review (id, account_id, place_id, stars, content, created_at, updated_at) "
                + "VALUES (?, ?, ?, 4, NULL, now(), now())", UUID.randomUUID(), USER_B, gone);
        unreview(gone, TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM community_review WHERE place_id = ?", gone)).isEqualTo(1);
    }

    // TC-05
    @Test
    void placeRatingUnchanged() throws Exception {
        String before = placeRating();
        review(PLACE_2, TOKEN_USER_B, "{\"stars\":1}").andExpect(status().isCreated());
        assertThat(placeRating()).isEqualTo(before);
    }

    // TC-06
    @Test
    void deletingAccount_removesReviews() throws Exception {
        UUID userC = register(mvc, TOKEN_GOOGLE_NEW);
        review(PLACE_2, TOKEN_GOOGLE_NEW, "{\"stars\":2}").andExpect(status().isCreated());
        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM community_review WHERE account_id = ?", userC)).isZero();
    }

    // TC-07
    @Test
    void concurrentPuts_oneRow_one201_one200() throws Exception {
        int threads = 2;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int stars = 3 + i;
                Callable<Integer> call = () -> {
                    start.await();
                    return review(PLACE_2, TOKEN_USER_B, "{\"stars\":" + stars + "}").andReturn().getResponse()
                            .getStatus();
                };
                results.add(pool.submit(call));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : results) {
                statuses.add(f.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT count(*) FROM community_review WHERE account_id = ?", USER_B)).isEqualTo(1);
    }

    // §5: seeder thêm 3 đánh giá …e0101 khi nơi có trong bảng place.
    @Test
    void mockData_threeReviewsOnE0101_whenPlaceLoaded() {
        assertThat(count("SELECT count(*) FROM community_review WHERE place_id = ?", PLACE_1)).isZero();
        seeder.seed();
        assertThat(jdbc.queryForList("SELECT stars FROM community_review WHERE place_id = ? ORDER BY stars",
                Integer.class, PLACE_1)).containsExactly(3, 4, 5);
        seeder.seed();
        assertThat(count("SELECT count(*) FROM community_review WHERE place_id = ?", PLACE_1)).isEqualTo(3);
        assertThat(count("SELECT count(*) FROM community_review WHERE place_id = ?", PLACE_2)).isZero();
    }

    private String placeRating() throws Exception {
        String body = mvc.perform(authed(get(ApiPaths.PLACE_DESTINATION_PLACES.replace("{destinationId}", HA_NOI))
                        .param("limit", "50"), TOKEN_USER_B))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Object> rating = JsonPath.read(body, "$.data[?(@.id == '" + PLACE_2 + "')].rating");
        List<Object> ratingCount = JsonPath.read(body, "$.data[?(@.id == '" + PLACE_2 + "')].ratingCount");
        assertThat(rating).hasSize(1);
        return rating + "/" + ratingCount;
    }

    private ResultActions review(UUID placeId, String token, String body) throws Exception {
        return mvc.perform(authed(put(ApiPaths.COMMUNITY_PLACE_MY_REVIEW.replace("{placeId}", placeId.toString())),
                token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions unreview(UUID placeId, String token) throws Exception {
        return mvc.perform(authed(delete(ApiPaths.COMMUNITY_PLACE_MY_REVIEW.replace("{placeId}",
                placeId.toString())), token));
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
