package com.aitravelplanner.account.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Bảng {@code revoked_token}, {@code deletion_log} (V9, TASK-017). Chỉ lưu dấu băm — không token, không {@code sub},
 * không email. Câu lệnh tham gia giao dịch đang mở của người gọi.
 */
@Repository
public class AccountSessionStore {

    /** Một dòng nhật ký xoá. {@code idpDeletedAt == null} ⇒ bước xoá danh tính IdP chưa xong. */
    public record Deletion(UUID id, Instant deletedAt, Instant idpDeletedAt) {
    }

    /** Kết quả kiểm phiên trong một truy vấn. */
    public record SessionFlags(boolean tokenRevoked, boolean identityDeleted, boolean phoneAccount,
                               Instant sessionsValidAfter, Instant passwordSessionsValidAfter) {

        public SessionFlags(boolean tokenRevoked, boolean identityDeleted) {
            this(tokenRevoked, identityDeleted, false, null, null);
        }
    }

    private final JdbcTemplate jdbc;

    public AccountSessionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Hai request đăng xuất cùng token ⇒ một dòng (khoá chính), không lỗi. Tài khoản vừa bị xoá song song ⇒ không chèn
     * gì (review TASK-017) — token của danh tính đã xoá đã bị chặn bằng nhật ký xoá.
     */
    public void revoke(String tokenHash, UUID accountId, Instant expiresAt) {
        jdbc.update("INSERT INTO revoked_token (token_hash, account_id, expires_at) "
                + "SELECT ?, id, ? FROM account WHERE id = ? ON CONFLICT (token_hash) DO NOTHING",
                tokenHash, Timestamp.from(expiresAt), accountId);
    }

    /**
     * Một truy vấn mỗi request (TASK-017, TASK-044): token đã thu hồi, danh tính đã xoá, tài khoản có phải tài khoản số,
     * mốc thu hồi phiên của tài khoản, mốc thu hồi phiên mật khẩu (TASK-066). {@code subject} so với {@code account.firebase_uid} (cột có UNIQUE index).
     */
    public SessionFlags flags(String tokenHash, String accountHash, String subject, Instant now) {
        return jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM revoked_token WHERE token_hash = ? AND expires_at > ?), "
                        + "EXISTS (SELECT 1 FROM deletion_log WHERE account_hash = ?), "
                        + "a.phone_number IS NOT NULL, a.sessions_valid_after, a.email_sign_in_valid_after "
                        + "FROM (SELECT 1) one LEFT JOIN account a ON a.firebase_uid = ?",
                (rs, i) -> new SessionFlags(rs.getBoolean(1), rs.getBoolean(2), rs.getBoolean(3),
                        instant(rs.getTimestamp(4)), instant(rs.getTimestamp(5))),
                tokenHash, Timestamp.from(now), accountHash, subject);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    /** Khoá dòng: không đọc "chưa xong" rồi ghi hàng chờ đúng lúc bộ xoá vừa chốt (TASK-184). */
    public Optional<Deletion> lockDeletion(String accountHash) {
        return jdbc.query("SELECT id, deleted_at, idp_deleted_at FROM deletion_log WHERE account_hash = ? FOR UPDATE",
                (rs, i) -> new Deletion(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(),
                        rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant()),
                accountHash).stream().findFirst();
    }

    /**
     * Ghi nhật ký xoá; danh tính đã có dòng (tài khoản bị tạo lại do đua với lần xoá trước — review TASK-017) ⇒ cập nhật
     * dòng đó và đặt lại bước IdP chưa xong. Trả id của dòng.
     */
    public UUID insertDeletion(UUID id, String accountHash, String requestedVia, Instant deletedAt,
                               Instant purgeAfter) {
        return jdbc.queryForObject("INSERT INTO deletion_log (id, account_hash, requested_via, deleted_at, purge_after) "
                + "VALUES (?, ?, ?, ?, ?) ON CONFLICT (account_hash) DO UPDATE SET deleted_at = EXCLUDED.deleted_at, "
                + "idp_deleted_at = NULL, purge_after = EXCLUDED.purge_after RETURNING id", UUID.class,
                id, accountHash, requestedVia, Timestamp.from(deletedAt), Timestamp.from(purgeAfter));
    }

    /** Chỉ ghi lần đầu — gọi lại không đổi mốc. */
    public void markIdpDeleted(UUID deletionLogId, Instant at) {
        jdbc.update("UPDATE deletion_log SET idp_deleted_at = ? WHERE id = ? AND idp_deleted_at IS NULL",
                Timestamp.from(at), deletionLogId);
    }

    public int deleteExpiredRevocations(Instant now) {
        return jdbc.update("DELETE FROM revoked_token WHERE expires_at <= ?", Timestamp.from(now));
    }

    /** Giữ dòng có bước IdP chưa xong — bỏ đi thì danh tính còn ở IdP đăng ký lại được (review TASK-017). */
    public int purgeDeletionLogs(Instant now) {
        return jdbc.update("DELETE FROM deletion_log WHERE purge_after <= ? AND idp_deleted_at IS NOT NULL",
                Timestamp.from(now));
    }
}
