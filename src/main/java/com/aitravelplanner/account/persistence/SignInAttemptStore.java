package com.aitravelplanner.account.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

/** Bảng {@code sign_in_attempt} (V17, TASK-044). Chỉ lưu HMAC của số. Câu lệnh tham gia giao dịch đang mở. */
@Repository
public class SignInAttemptStore {

    private final JdbcTemplate jdbc;

    public SignInAttemptStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Instant> lockedUntil(String keyHash) {
        return jdbc.query("SELECT locked_until FROM sign_in_attempt WHERE key_hash = ?",
                (rs, i) -> rs.getTimestamp(1) == null ? null : rs.getTimestamp(1).toInstant(), keyHash)
                .stream().filter(java.util.Objects::nonNull).findFirst();
    }

    /**
     * Ghi một lần sai. Câu đầu khoá dòng tới hết giao dịch nên hai request song song không mất lần sai. Khoá đã hết hạn ⇒
     * đếm lại từ 1. Đạt {@code maxFailures} ⇒ đặt {@code locked_until = lockUntil}, đếm về 0. Gọi trong giao dịch.
     */
    public void recordFailure(String keyHash, Instant now, int maxFailures, Instant lockUntil) {
        jdbc.update("INSERT INTO sign_in_attempt AS s (key_hash, failed_count, locked_until, updated_at) "
                        + "VALUES (?, 1, NULL, ?) ON CONFLICT (key_hash) DO UPDATE SET "
                        + "failed_count = CASE WHEN s.locked_until IS NOT NULL AND s.locked_until <= EXCLUDED.updated_at "
                        + "THEN 1 ELSE s.failed_count + 1 END, "
                        + "locked_until = CASE WHEN s.locked_until IS NOT NULL AND s.locked_until <= EXCLUDED.updated_at "
                        + "THEN NULL ELSE s.locked_until END, "
                        + "updated_at = EXCLUDED.updated_at",
                keyHash, Timestamp.from(now));
        jdbc.update("UPDATE sign_in_attempt SET failed_count = 0, locked_until = ? WHERE key_hash = ? AND failed_count >= ?",
                Timestamp.from(lockUntil), keyHash, maxFailures);
    }

    public void delete(String keyHash) {
        jdbc.update("DELETE FROM sign_in_attempt WHERE key_hash = ?", keyHash);
    }

    /** Dòng không đổi trước {@code before} và không còn khoá ({@code locked_until} đã qua hoặc trống). */
    public int deleteStale(Instant before, Instant now) {
        return jdbc.update("DELETE FROM sign_in_attempt WHERE updated_at < ? AND (locked_until IS NULL OR locked_until <= ?)",
                Timestamp.from(before), Timestamp.from(now));
    }

    /** Seed khoá cho số mock (account-api §5); chạy lại không đổi. */
    public void seedLock(String keyHash, Instant lockedUntil, Instant now) {
        jdbc.update("INSERT INTO sign_in_attempt (key_hash, failed_count, locked_until, updated_at) VALUES (?, 0, ?, ?) "
                + "ON CONFLICT (key_hash) DO NOTHING", keyHash, Timestamp.from(lockedUntil), Timestamp.from(now));
    }
}
