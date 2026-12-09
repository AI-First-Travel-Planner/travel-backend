package com.aitravelplanner.support;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/** Dọn và đặt lại dữ liệu giữa các test dùng chung một container. */
public final class TestData {

    public static final String GOOGLE_NEW_SUB = "mock-google-new";
    public static final String USER_A_SUB = "mock-user-a";
    public static final String EMAIL_NEW_SUB = "mock-email-new";

    private TestData() {
    }

    /** Xoá tài khoản tạo trong test, mọi khoá idempotency, và trả user-a về trạng thái seed. */
    public static void reset(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM idempotency_key");
        jdbc.update("DELETE FROM revoked_token");
        jdbc.update("DELETE FROM deletion_log");
        jdbc.update("DELETE FROM trip_destination");
        jdbc.update("DELETE FROM trip");
        jdbc.update("DELETE FROM travel_profile");
        jdbc.update("DELETE FROM account WHERE firebase_uid = ?", GOOGLE_NEW_SUB);
        jdbc.update("DELETE FROM account WHERE firebase_uid = ?", EMAIL_NEW_SUB);
        jdbc.update("UPDATE account SET email_verification = 'verified', sign_in_methods = ARRAY['email_password']::varchar(32)[] "
                + "WHERE id = ?", MockAccountSeeder.USER_A_ID);
    }

    public static int countAccounts(JdbcTemplate jdbc, String firebaseUid) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM account WHERE firebase_uid = ?", Integer.class,
                firebaseUid);
        return n == null ? 0 : n;
    }

    public static UUID newKey() {
        return UUID.randomUUID();
    }
}
