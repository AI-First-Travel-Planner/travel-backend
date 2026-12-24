package com.aitravelplanner.support;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/** Dọn và đặt lại dữ liệu giữa các test dùng chung một container. */
public final class TestData {

    public static final String GOOGLE_NEW_SUB = "mock-google-new";
    public static final String USER_A_SUB = "mock-user-a";
    public static final String EMAIL_NEW_SUB = "mock-email-new";
    public static final String PHONE_NEW_SUB = "mock-phone-new";
    public static final String GOOGLE_NO_NAME_SUB = "mock-google-no-name";

    private TestData() {
    }

    /** Xoá tài khoản tạo trong test, mọi khoá idempotency, và trả user-a về trạng thái seed. */
    public static void reset(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM idempotency_key");
        jdbc.update("DELETE FROM assistant_conversation");
        jdbc.update("DELETE FROM assistant_quota");
        jdbc.update("DELETE FROM revoked_token");
        jdbc.update("DELETE FROM deletion_log");
        jdbc.update("DELETE FROM trip_destination");
        jdbc.update("DELETE FROM trip");
        jdbc.update("DELETE FROM travel_profile");
        jdbc.update("DELETE FROM account WHERE firebase_uid = ?", GOOGLE_NEW_SUB);
        jdbc.update("DELETE FROM account WHERE firebase_uid = ?", EMAIL_NEW_SUB);
        jdbc.update("DELETE FROM account WHERE firebase_uid = ?", PHONE_NEW_SUB);
        jdbc.update("DELETE FROM account WHERE firebase_uid = ?", GOOGLE_NO_NAME_SUB);
        // TASK-067: tên mẫu của tài khoản seed (account-api §5)
        jdbc.update("UPDATE account SET display_name = CASE WHEN id = ? THEN 'Mock User 2' END WHERE id IN (?, ?, ?, ?, ?)",
                MockAccountSeeder.USER_B_ID, MockAccountSeeder.USER_A_ID, MockAccountSeeder.USER_B_ID,
                MockAccountSeeder.USER_UNVERIFIED_ID, MockAccountSeeder.MAIL_DOWN_ID, MockAccountSeeder.PHONE_USER_ID);
        // Giữ khoá seed của +84900000009 (khoá tới năm 2100, account-api §5)
        jdbc.update("DELETE FROM sign_in_attempt WHERE locked_until IS NULL OR locked_until < TIMESTAMPTZ '2099-01-01Z'");
        jdbc.update("UPDATE account SET sessions_valid_after = NULL, contact_email = NULL, contact_email_verification = NULL "
                + "WHERE id = ?", MockAccountSeeder.PHONE_USER_ID);
        jdbc.update("UPDATE account SET email_verification = 'verified', sign_in_methods = ARRAY['email_password']::varchar(32)[], "
                + "email_sign_in_valid_after = NULL WHERE id = ?", MockAccountSeeder.USER_A_ID);
        // TASK-066: gộp Google đổi tài khoản user-unverified
        jdbc.update("UPDATE account SET email_verification = 'unverified', sign_in_methods = ARRAY['email_password']::varchar(32)[], "
                + "email_sign_in_valid_after = NULL WHERE id = ?", MockAccountSeeder.USER_UNVERIFIED_ID);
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
