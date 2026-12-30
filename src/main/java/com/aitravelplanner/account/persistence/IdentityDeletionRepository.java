package com.aitravelplanner.account.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Hàng chờ xoá danh tính ở IdP ({@code identity_deletion}, V46, TASK-184). Câu lệnh tham gia giao dịch đang mở của người
 * gọi. Giao dịch đụng cả {@code deletion_log} thì ghi {@code deletion_log} trước, để không khoá chéo.
 */
@Repository
public class IdentityDeletionRepository {

    public record Due(UUID deletionLogId, String firebaseUid, int attempts, Instant createdAt) {

        /** Không in {@code firebaseUid} (rule 04). */
        @Override
        public String toString() {
            return "Due[deletionLogId=" + deletionLogId + ", attempts=" + attempts + "]";
        }
    }

    private final JdbcTemplate jdbc;

    public IdentityDeletionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Lần xoá mới. Dòng cũ của cùng nhật ký (tài khoản bị tạo lại do đua) ⇒ đặt lại từ đầu. */
    public void enqueue(UUID deletionLogId, String firebaseUid, Instant now, Instant firstAttemptAt) {
        jdbc.update("INSERT INTO identity_deletion (deletion_log_id, firebase_uid, created_at, next_attempt_at) "
                        + "VALUES (?, ?, ?, ?) ON CONFLICT (deletion_log_id) DO UPDATE SET attempts = 0, "
                        + "created_at = EXCLUDED.created_at, next_attempt_at = EXCLUDED.next_attempt_at",
                deletionLogId, firebaseUid, Timestamp.from(now), Timestamp.from(firstAttemptAt));
    }

    /** App gọi lại khi bước IdP chưa xong: đã có dòng ⇒ giữ nguyên lịch thử lại. */
    public void enqueueIfAbsent(UUID deletionLogId, String firebaseUid, Instant now, Instant firstAttemptAt) {
        jdbc.update("INSERT INTO identity_deletion (deletion_log_id, firebase_uid, created_at, next_attempt_at) "
                        + "VALUES (?, ?, ?, ?) ON CONFLICT (deletion_log_id) DO NOTHING",
                deletionLogId, firebaseUid, Timestamp.from(now), Timestamp.from(firstAttemptAt));
    }

    /** Nhận dòng đến hạn sớm nhất và giữ tới {@code leaseUntil}. */
    public Optional<Due> claimNext(Instant now, Instant leaseUntil) {
        return jdbc.query("UPDATE identity_deletion SET next_attempt_at = ? WHERE deletion_log_id = ("
                        + "SELECT deletion_log_id FROM identity_deletion WHERE next_attempt_at <= ? "
                        + "ORDER BY next_attempt_at LIMIT 1 FOR UPDATE SKIP LOCKED) "
                        + "RETURNING deletion_log_id, firebase_uid, attempts, created_at",
                (rs, i) -> new Due(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3),
                        rs.getTimestamp(4).toInstant()),
                Timestamp.from(leaseUntil), Timestamp.from(now)).stream().findFirst();
    }

    /** Dòng đã được request của app chốt xong trong lúc đó ⇒ không khớp gì. */
    public void retryAt(UUID deletionLogId, int attempts, Instant next) {
        jdbc.update("UPDATE identity_deletion SET attempts = ?, next_attempt_at = ? WHERE deletion_log_id = ?",
                attempts, Timestamp.from(next), deletionLogId);
    }

    public void delete(UUID deletionLogId) {
        jdbc.update("DELETE FROM identity_deletion WHERE deletion_log_id = ?", deletionLogId);
    }
}
