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
    public record SessionFlags(boolean tokenRevoked, boolean identityDeleted) {
    }

    private final JdbcTemplate jdbc;

    public AccountSessionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Hai request đăng xuất cùng token ⇒ một dòng (khoá chính), không lỗi. */
    public void revoke(String tokenHash, UUID accountId, Instant expiresAt) {
        jdbc.update("INSERT INTO revoked_token (token_hash, account_id, expires_at) VALUES (?, ?, ?) "
                + "ON CONFLICT (token_hash) DO NOTHING", tokenHash, accountId, Timestamp.from(expiresAt));
    }

    public SessionFlags flags(String tokenHash, String accountHash, Instant now) {
        return jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM revoked_token WHERE token_hash = ? AND expires_at > ?), "
                        + "EXISTS (SELECT 1 FROM deletion_log WHERE account_hash = ?)",
                (rs, i) -> new SessionFlags(rs.getBoolean(1), rs.getBoolean(2)),
                tokenHash, Timestamp.from(now), accountHash);
    }

    public Optional<Deletion> findDeletion(String accountHash) {
        return jdbc.query("SELECT id, deleted_at, idp_deleted_at FROM deletion_log WHERE account_hash = ?",
                (rs, i) -> new Deletion(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(),
                        rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant()),
                accountHash).stream().findFirst();
    }

    public void insertDeletion(UUID id, String accountHash, String requestedVia, Instant deletedAt,
                               Instant purgeAfter) {
        jdbc.update("INSERT INTO deletion_log (id, account_hash, requested_via, deleted_at, purge_after) "
                + "VALUES (?, ?, ?, ?, ?)", id, accountHash, requestedVia, Timestamp.from(deletedAt),
                Timestamp.from(purgeAfter));
    }

    /** Chỉ ghi lần đầu — gọi lại không đổi mốc. */
    public void markIdpDeleted(String accountHash, Instant at) {
        jdbc.update("UPDATE deletion_log SET idp_deleted_at = ? WHERE account_hash = ? AND idp_deleted_at IS NULL",
                Timestamp.from(at), accountHash);
    }

    public int deleteExpiredRevocations(Instant now) {
        return jdbc.update("DELETE FROM revoked_token WHERE expires_at <= ?", Timestamp.from(now));
    }

    public int purgeDeletionLogs(Instant now) {
        return jdbc.update("DELETE FROM deletion_log WHERE purge_after <= ?", Timestamp.from(now));
    }
}
