package com.aitravelplanner.common.idempotency;

import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.support.IdempotencyTestController;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-003 · R-BE-02: không chạy handler lần hai, 5xx không giữ khoá, dọn khoá quá hạn. */
@WebLayerTest
class IdempotencyIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    IdempotencyService service;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    @Test
    void replay_doesNotRunHandlerAgain() throws Exception {
        String key = UUID.randomUUID().toString();
        int before = IdempotencyTestController.CALLS.get();

        mvc.perform(request(IdempotencyTestController.COUNT, key)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.call").value(before + 1));
        mvc.perform(request(IdempotencyTestController.COUNT, key)).andExpect(status().isOk())
                .andExpect(header().string(IdempotencyInterceptor.REPLAYED_HEADER, "true"))
                .andExpect(jsonPath("$.data.call").value(before + 1));

        assertThat(IdempotencyTestController.CALLS.get()).isEqualTo(before + 1);
    }

    @Test
    void serverError_releasesKeySoClientCanRetry() throws Exception {
        String key = UUID.randomUUID().toString();
        mvc.perform(request(IdempotencyTestController.BOOM, key)).andExpect(status().isInternalServerError());
        assertThat(countKeys(key)).isZero();

        mvc.perform(request(IdempotencyTestController.BOOM, key))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("COMMON_INTERNAL_ERROR"));
    }

    @Test
    void deleteExpired_removesOnlyExpiredKeys() {
        jdbc.update("INSERT INTO idempotency_key (id, scope, method, path, idem_key, request_hash, state, "
                + "created_at, expires_at) VALUES (?, 'ip:test', 'POST', '/x', 'old', 'h', 'completed', "
                + "now() - interval '2 day', now() - interval '1 day')", UUID.randomUUID());
        jdbc.update("INSERT INTO idempotency_key (id, scope, method, path, idem_key, request_hash, state, "
                + "created_at, expires_at) VALUES (?, 'ip:test', 'POST', '/x', 'fresh', 'h', 'completed', "
                + "now(), now() + interval '1 day')", UUID.randomUUID());

        assertThat(service.deleteExpired()).isEqualTo(1);
        assertThat(countKeys("old")).isZero();
        assertThat(countKeys("fresh")).isEqualTo(1);
    }

    private int countKeys(String key) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM idempotency_key WHERE idem_key = ?", Integer.class, key);
        return n == null ? 0 : n;
    }

    private static MockHttpServletRequestBuilder request(String path, String key) {
        return post(path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + MockIdentityProvider.TOKEN_USER_A)
                .header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"a\":1}");
    }
}
