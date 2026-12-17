package com.aitravelplanner.community;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyFaults;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityBlockIT.blockPath;
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-049 · FR-BE-50 · {@code community-api.md} v0.1.2 §2.4, §3.7. */
@WebLayerTest
class CommunityReportIT {

    private static final UUID USER_A = MockAccountSeeder.USER_A_ID;
    private static final UUID USER_B = MockAccountSeeder.USER_B_ID;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    IdempotencyFaults faults;

    @BeforeEach
    @AfterEach
    void reset() {
        faults.clear();
        jdbc.update("DELETE FROM community_report");
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        TestData.reset(jdbc);
        seeder.seed();
    }

    // TC-04
    @Test
    void reportTwice_returnsSameReport_andReplaysKey() throws Exception {
        String key = UUID.randomUUID().toString();
        MockHttpServletResponse first = mvc.perform(report(TOKEN_USER_A, key, "account", USER_B.toString(), "spam"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.reportId").isNotEmpty())
                .andExpect(jsonPath("$.data.createdAt").isNotEmpty())
                .andReturn().getResponse();
        String reportId = JsonPath.read(first.getContentAsString(), "$.data.reportId");

        mvc.perform(report(TOKEN_USER_A, UUID.randomUUID().toString(), "account", USER_B.toString(), "offensive"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reportId").value(reportId));

        mvc.perform(report(TOKEN_USER_A, key, "account", USER_B.toString(), "spam"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.reportId").value(reportId));

        assertThat(count("SELECT count(*) FROM community_report")).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT target_type, target_account_id, reason, status FROM community_report"))
                .containsEntry("target_type", "account")
                .containsEntry("target_account_id", USER_B)
                .containsEntry("reason", "spam")
                .containsEntry("status", "pending");
        assertThat(first.getContentAsString()).doesNotContain(USER_A.toString());
    }

    /** Báo cáo đã commit nhưng chết trước khi trả response: gửi lại cùng key ⇒ đúng {@code 201} cũ (BUG-003). */
    @Test
    void crashAfterCommit_retrySameKey_replays201() throws Exception {
        String key = UUID.randomUUID().toString();
        faults.crashAfterCommit();

        assertThat(mvc.perform(report(TOKEN_USER_A, key, "account", USER_B.toString(), "spam")).andReturn()
                .getResponse().getStatus()).isEqualTo(500);
        assertThat(count("SELECT count(*) FROM community_report")).isEqualTo(1);
        String stored = jdbc.queryForObject("SELECT id::text FROM community_report", String.class);

        mvc.perform(report(TOKEN_USER_A, key, "account", USER_B.toString(), "spam"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.reportId").value(stored));
    }

    // TC-05
    @Test
    void self_unsupportedType_badReason() throws Exception {
        mvc.perform(report(TOKEN_USER_A, UUID.randomUUID().toString(), "account", USER_A.toString(), "spam"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_REPORT_SELF"))
                .andExpect(jsonPath("$.error.messageVi").value("Bạn không thể báo cáo chính mình."));
        mvc.perform(report(TOKEN_USER_A, UUID.randomUUID().toString(), "post", UUID.randomUUID().toString(), "spam"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_REPORT_TARGET_NOT_FOUND"))
                .andExpect(jsonPath("$.error.messageVi").value("Không tìm thấy nội dung cần báo cáo."));
        mvc.perform(report(TOKEN_USER_A, UUID.randomUUID().toString(), "account", USER_B.toString(), "x"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("reason"));
        assertThat(count("SELECT count(*) FROM community_report")).isZero();
    }

    @Test
    void badFields_andMissingKey() throws Exception {
        mvc.perform(report(TOKEN_USER_A, UUID.randomUUID().toString(), "user", "not-a-uuid", null))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors.length()").value(3));
        mvc.perform(authed(post(ApiPaths.COMMUNITY_REPORTS), TOKEN_USER_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("account", USER_B.toString(), "spam")))
                .andExpect(jsonPath("$.error.code").value("COMMON_IDEMPOTENCY_KEY_REQUIRED"));
    }

    @Test
    void reportingBlockedEitherWay_orUnknown_returns404() throws Exception {
        mvc.perform(authed(put(blockPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());
        mvc.perform(report(TOKEN_USER_A, UUID.randomUUID().toString(), "account", USER_B.toString(), "spam"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_REPORT_TARGET_NOT_FOUND"));
        mvc.perform(report(TOKEN_USER_B, UUID.randomUUID().toString(), "account", USER_A.toString(), "spam"))
                .andExpect(status().isNotFound());
        mvc.perform(report(TOKEN_USER_A, UUID.randomUUID().toString(), "comment", UUID.randomUUID().toString(),
                        "spam"))
                .andExpect(status().isNotFound());
        assertThat(count("SELECT count(*) FROM community_report")).isZero();
    }

    // TC-06
    @Test
    void deletingReporter_removesTheirReports_deletingTarget_keepsReport() throws Exception {
        UUID newId = register(mvc, TOKEN_GOOGLE_NEW);
        mvc.perform(report(TOKEN_GOOGLE_NEW, UUID.randomUUID().toString(), "account", USER_B.toString(), "spam"))
                .andExpect(status().isCreated());
        mvc.perform(report(TOKEN_USER_A, UUID.randomUUID().toString(), "account", newId.toString(), "spam"))
                .andExpect(status().isCreated());

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM community_report WHERE reporter_id = ?", newId)).isZero();
        assertThat(count("SELECT count(*) FROM community_report WHERE reporter_id = ? AND target_account_id IS NULL",
                USER_A)).isEqualTo(1);
    }

    @Test
    void concurrentDuplicateReports_keepOneRow() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return mvc.perform(report(TOKEN_USER_A, UUID.randomUUID().toString(), "account",
                            USER_B.toString(), "spam")).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> f : results) {
                codes.add(f.get(30, TimeUnit.SECONDS));
            }
            assertThat(codes).containsOnly(200, 201);
            assertThat(codes).containsOnlyOnce(201);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT count(*) FROM community_report")).isEqualTo(1);
    }

    private static MockHttpServletRequestBuilder report(String token, String key, String type, String id,
                                                        String reason) {
        return authed(post(ApiPaths.COMMUNITY_REPORTS), token)
                .header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(type, id, reason));
    }

    private static String body(String type, String id, String reason) {
        return "{\"targetType\":\"" + type + "\",\"targetId\":\"" + id + "\",\"reason\":"
                + (reason == null ? "null" : "\"" + reason + "\"") + "}";
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
