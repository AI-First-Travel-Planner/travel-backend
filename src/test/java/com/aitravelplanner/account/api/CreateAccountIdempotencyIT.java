package com.aitravelplanner.account.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static com.aitravelplanner.account.api.AccountApiTestSupport.CONSENT_OK;
import static com.aitravelplanner.account.api.AccountApiTestSupport.postMe;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-003 · AC-BE-03.3 · R-BE-02 trên {@code POST /account/me}. */
@WebLayerTest
class CreateAccountIdempotencyIT {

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
    void sameKeySameBody_replaysFirstResponse() throws Exception {
        String key = UUID.randomUUID().toString();
        MvcResult first = mvc.perform(postMe(TOKEN_GOOGLE_NEW, key, CONSENT_OK))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist(IdempotencyInterceptor.REPLAYED_HEADER))
                .andReturn();
        // Khác khoảng trắng nhưng cùng nội dung JSON ⇒ cùng băm.
        MvcResult second = mvc.perform(postMe(TOKEN_GOOGLE_NEW, key,
                        "{ \"consent\" : { \"accepted\" : true, \"termsVersion\" : \"mock-1\" } }"))
                .andExpect(status().isCreated())
                .andExpect(header().string(IdempotencyInterceptor.REPLAYED_HEADER, "true"))
                .andReturn();

        assertThat(second.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(TestData.countAccounts(jdbc, TestData.GOOGLE_NEW_SUB)).isEqualTo(1);
    }

    @Test
    void sameKeyDifferentBody_returns422Mismatch() throws Exception {
        String key = UUID.randomUUID().toString();
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, key, CONSENT_OK)).andExpect(status().isCreated());
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, key, "{\"consent\":{\"accepted\":true,\"termsVersion\":\"old\"}}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_IDEMPOTENCY_KEY_MISMATCH"));
    }

    @Test
    void missingKey_returns400() throws Exception {
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, null, CONSENT_OK))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_IDEMPOTENCY_KEY_REQUIRED"));
        assertThat(TestData.countAccounts(jdbc, TestData.GOOGLE_NEW_SUB)).isZero();
    }

    @Test
    void tooLongKey_returns400BadRequest() throws Exception {
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, "k".repeat(65), CONSENT_OK))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
    }

    @Test
    void newKeyForExistingSub_returns200SameAccount() throws Exception {
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, CONSENT_OK)).andExpect(status().isCreated());
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, CONSENT_OK))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(IdempotencyInterceptor.REPLAYED_HEADER));
        assertThat(TestData.countAccounts(jdbc, TestData.GOOGLE_NEW_SUB)).isEqualTo(1);
    }

    @Test
    void keyStillInProgress_returns409() throws Exception {
        String key = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO idempotency_key (id, scope, method, path, idem_key, request_hash, state, "
                        + "created_at, expires_at) VALUES (?, ?, 'POST', ?, ?, 'x', 'in_progress', now(), "
                        + "now() + interval '1 hour')",
                UUID.randomUUID(), "sub:" + TestData.GOOGLE_NEW_SUB, ApiPaths.ACCOUNT_ME, key);
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, key, CONSENT_OK))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("COMMON_IDEMPOTENCY_IN_PROGRESS"));
    }

    @Test
    void expiredKey_isTreatedAsNew() throws Exception {
        String key = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO idempotency_key (id, scope, method, path, idem_key, request_hash, state, "
                        + "response_status, response_body, created_at, expires_at) VALUES (?, ?, 'POST', ?, ?, "
                        + "'other-hash', 'completed', 201, '{}', now() - interval '2 day', now() - interval '1 day')",
                UUID.randomUUID(), "sub:" + TestData.GOOGLE_NEW_SUB, ApiPaths.ACCOUNT_ME, key);
        mvc.perform(postMe(TOKEN_GOOGLE_NEW, key, CONSENT_OK))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist(IdempotencyInterceptor.REPLAYED_HEADER));
    }
}
