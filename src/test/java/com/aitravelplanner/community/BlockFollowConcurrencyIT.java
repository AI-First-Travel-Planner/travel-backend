package com.aitravelplanner.community;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityBlockIT.blockPath;
import static com.aitravelplanner.community.CommunityBlockIT.followPath;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** TASK-048 · TC-05 · NFR-BE-18: chặn và theo dõi cùng cặp chạy đồng thời không để lại dòng theo dõi. */
@WebLayerTest
class BlockFollowConcurrencyIT {

    private static final UUID USER_A = MockAccountSeeder.USER_A_ID;
    private static final UUID USER_B = MockAccountSeeder.USER_B_ID;
    private static final int ROUNDS = 50;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        TestData.reset(jdbc);
        seeder.seed();
    }

    @Test
    void blockAndFollowAtOnce_neverLeaveAFollow() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                jdbc.update("DELETE FROM community_block");
                jdbc.update("DELETE FROM community_follow");
                CountDownLatch start = new CountDownLatch(1);
                Future<Integer> follow = pool.submit(() -> {
                    start.await();
                    return mvc.perform(authed(put(followPath(USER_A)), TOKEN_USER_B)).andReturn().getResponse()
                            .getStatus();
                });
                Future<Integer> block = pool.submit(() -> {
                    start.await();
                    return mvc.perform(authed(put(blockPath(USER_B)), TOKEN_USER_A)).andReturn().getResponse()
                            .getStatus();
                });
                start.countDown();

                assertThat(block.get(30, TimeUnit.SECONDS)).as("block, round %d", round).isEqualTo(200);
                assertThat(follow.get(30, TimeUnit.SECONDS)).as("follow, round %d", round).isIn(200, 404);
                Integer left = jdbc.queryForObject("SELECT count(*) FROM community_follow WHERE "
                        + "(follower_id = ? AND followee_id = ?) OR (follower_id = ? AND followee_id = ?)",
                        Integer.class, USER_A, USER_B, USER_B, USER_A);
                assertThat(left).as("follow rows, round %d", round).isZero();
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
