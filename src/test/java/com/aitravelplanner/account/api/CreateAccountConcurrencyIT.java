package com.aitravelplanner.account.api;

import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.account.api.AccountApiTestSupport.CONSENT_OK;
import static com.aitravelplanner.account.api.AccountApiTestSupport.postMe;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-003 · AC-F01.6: hai lần bấm gần như cùng lúc (khác key) chỉ tạo một tài khoản. */
@WebLayerTest
class CreateAccountConcurrencyIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    @Test
    void twoParallelCreates_yieldOneCreatedOneOk() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> call = () -> {
                start.await();
                return mvc.perform(postMe(TOKEN_GOOGLE_NEW, CONSENT_OK)).andReturn().getResponse().getStatus();
            };
            List<Future<Integer>> futures = new ArrayList<>(List.of(pool.submit(call), pool.submit(call)));
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) {
                statuses.add(f.get(30, TimeUnit.SECONDS));
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(TestData.countAccounts(jdbc, TestData.GOOGLE_NEW_SUB)).isEqualTo(1);
    }
}
