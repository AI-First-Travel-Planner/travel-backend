package com.aitravelplanner.account.application;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-017 · FR-T017-7 — dọn token đã thu hồi quá hạn và nhật ký xoá quá {@code purge_after}. */
@WebLayerTest
class AccountCleanupJobIT {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    AccountCleanupJob job;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    @Test
    void expiredRowsDeleted_liveRowsKept() {
        jdbc.update("INSERT INTO revoked_token (token_hash, account_id, expires_at) VALUES "
                + "('old', ?, now() - interval '1 minute'), ('live', ?, now() + interval '1 hour')",
                MockAccountSeeder.USER_A_ID, MockAccountSeeder.USER_A_ID);
        jdbc.update("INSERT INTO deletion_log (id, account_hash, requested_via, deleted_at, idp_deleted_at, purge_after) "
                + "VALUES (?, 'h-old', 'app', now() - interval '31 days', now(), now() - interval '1 day'), "
                + "(?, 'h-live', 'app', now(), now(), now() + interval '30 days'), "
                + "(?, 'h-idp-pending', 'app', now() - interval '31 days', null, now() - interval '1 day')",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        job.run();

        assertThat(jdbc.queryForList("SELECT token_hash FROM revoked_token", String.class)).containsExactly("live");
        assertThat(jdbc.queryForList("SELECT account_hash FROM deletion_log", String.class))
                .containsExactlyInAnyOrder("h-live", "h-idp-pending");
    }
}
