package com.aitravelplanner.chat.persistence;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code chat_conversation}, {@code chat_member} (V48). Câu lệnh tham gia giao dịch đang mở. */
@Repository
public class ChatConversationRepository {

    /** Trần đếm tin chưa đọc ({@code chat-api.md} §3.1). */
    static final int MAX_UNREAD = 99;

    /** Cuộc như một người trong cuộc thấy: {@code me} là người đọc, {@code other_id} là người kia. */
    private static final String VIEW = "SELECT c.id, CASE WHEN c.low_account_id = m.account_id "
            + "THEN c.high_account_id ELSE c.low_account_id END AS other_id, c.last_seq, c.last_sync_seq, c.created_at, "
            + "COALESCE(c.last_message_at, m.opened_at, c.created_at) AS sort_at, m.opened_at, m.last_read_seq, m.is_muted "
            + "FROM chat_member m JOIN chat_conversation c ON c.id = m.conversation_id WHERE m.account_id = :me";
    private static final String UNREAD = " FROM chat_message u WHERE u.conversation_id = v.id "
            + "AND u.seq > v.last_read_seq AND u.sender_id IS DISTINCT FROM :me AND u.recalled_at IS NULL";
    private static final String SELECT = "SELECT v.*, (SELECT count(*) FROM (SELECT 1" + UNREAD + " LIMIT "
            + MAX_UNREAD + ") n) AS unread";
    private static final String NOT_BLOCKED = "(v.other_id IS NULL OR v.other_id <> ALL (CAST(:blocked AS uuid[])))";

    private static final RowMapper<Row> ROW = (rs, i) -> new Row(rs.getObject("id", UUID.class),
            rs.getObject("other_id", UUID.class), rs.getLong("last_seq"), rs.getLong("last_sync_seq"),
            rs.getInt("unread"), rs.getBoolean("is_muted"), rs.getLong("last_read_seq"),
            rs.getTimestamp("created_at").toInstant());

    private final NamedParameterJdbcTemplate named;

    public ChatConversationRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Cuộc của cặp; chưa có ⇒ tạo. Hai bên tạo cùng lúc: bên sau đợi bên trước rồi dùng cuộc đó. */
    public Opened openPair(UUID me, UUID other, Instant now, UUID newId) {
        MapSqlParameterSource p = new MapSqlParameterSource("a", me).addValue("b", other).addValue("id", newId)
                .addValue("now", Timestamp.from(now));
        boolean created = named.update("INSERT INTO chat_conversation (id, low_account_id, high_account_id, created_at) "
                + "VALUES (:id, LEAST(CAST(:a AS uuid), CAST(:b AS uuid)), GREATEST(CAST(:a AS uuid), CAST(:b AS uuid)), "
                + ":now) ON CONFLICT (low_account_id, high_account_id) DO NOTHING", p) > 0;
        if (created) {
            named.update("INSERT INTO chat_member (conversation_id, account_id) VALUES (:id, :a), (:id, :b)", p);
            return new Opened(newId, true);
        }
        return new Opened(named.queryForObject("SELECT id FROM chat_conversation "
                + "WHERE low_account_id = LEAST(CAST(:a AS uuid), CAST(:b AS uuid)) "
                + "AND high_account_id = GREATEST(CAST(:a AS uuid), CAST(:b AS uuid))", p, UUID.class), false);
    }

    /** Giữ lúc mở đầu tiên. */
    public void markOpened(UUID id, UUID me, Instant now) {
        named.update("UPDATE chat_member SET opened_at = COALESCE(opened_at, :now) WHERE conversation_id = :id "
                + "AND account_id = :me", of(id, me).addValue("now", Timestamp.from(now)));
    }

    public Optional<Row> find(UUID id, UUID me) {
        return named.query(SELECT + " FROM (" + VIEW + " AND c.id = :id) v", of(id, me), ROW).stream().findFirst();
    }

    /** Các cuộc trong {@code ids} mà {@code me} ở trong. */
    public List<Row> findAll(Collection<UUID> ids, UUID me) {
        return named.query(SELECT + " FROM (" + VIEW + " AND c.id = ANY (CAST(:ids AS uuid[]))) v",
                of(null, me).addValue("ids", array(ids)), ROW);
    }

    /** Khoá dòng cuộc tới hết giao dịch: mọi lần ghi tin của cuộc chạy tuần tự. Cuộc vừa mất ⇒ rỗng. */
    public Optional<Locked> lock(UUID id, UUID me) {
        return named.query("SELECT low_account_id, high_account_id, last_seq, last_sync_seq FROM chat_conversation "
                        + "WHERE id = :id AND :me IN (low_account_id, high_account_id) FOR UPDATE", of(id, me),
                (rs, i) -> {
                    UUID low = rs.getObject("low_account_id", UUID.class);
                    return new Locked(id, me.equals(low) ? rs.getObject("high_account_id", UUID.class) : low,
                            rs.getLong("last_seq"), rs.getLong("last_sync_seq"));
                }).stream().findFirst();
    }

    /** Gọi sau {@link #lock}: ghi số của tin mới. */
    public void saveNewMessage(UUID id, long seq, long syncSeq, Instant at) {
        named.update("UPDATE chat_conversation SET last_seq = :seq, last_sync_seq = :sync, last_message_at = :at "
                + "WHERE id = :id", new MapSqlParameterSource("id", id).addValue("seq", seq).addValue("sync", syncSeq)
                .addValue("at", Timestamp.from(at)));
    }

    /** Gọi sau {@link #lock}: ghi số của lần đổi. */
    public void saveSyncSeq(UUID id, long syncSeq) {
        named.update("UPDATE chat_conversation SET last_sync_seq = :sync WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("sync", syncSeq));
    }

    /**
     * Cuộc có tin, hoặc chưa có tin mà {@code me} đã tự mở; bỏ cuộc với người trong {@code blocked}. Mới nhất trước.
     */
    public Page page(UUID me, Collection<UUID> blocked, boolean unreadOnly, int limit, int offset) {
        MapSqlParameterSource p = of(null, me).addValue("blocked", array(blocked)).addValue("limit", limit)
                .addValue("offset", offset);
        String from = " FROM (" + VIEW + ") v WHERE (v.last_seq > 0 OR v.opened_at IS NOT NULL) AND " + NOT_BLOCKED
                + (unreadOnly ? " AND EXISTS (SELECT 1" + UNREAD + ")" : "");
        long[] total = {-1};
        List<Row> rows = named.query(SELECT + ", count(*) OVER () AS total" + from
                + " ORDER BY v.sort_at DESC, v.id DESC LIMIT :limit OFFSET :offset", p, (rs, i) -> {
                    total[0] = rs.getLong("total");
                    return ROW.mapRow(rs, i);
                });
        if (rows.isEmpty() && offset > 0) {
            Long n = named.queryForObject("SELECT count(*)" + from, p, Long.class);
            total[0] = n == null ? 0 : n;
        }
        return new Page(rows, Math.max(0, total[0]));
    }

    /** Người đã có tin với {@code me}. */
    public List<UUID> peopleWithMessages(UUID me) {
        return named.queryForList("SELECT v.other_id FROM (" + VIEW + ") v WHERE v.last_seq > 0 "
                + "AND v.other_id IS NOT NULL", of(null, me), UUID.class);
    }

    /** Cuộc của {@code me} với người trong {@code others}, cùng điều kiện hiện như {@link #page}. */
    public List<Row> withPeople(UUID me, Collection<UUID> others) {
        if (others.isEmpty()) {
            return List.of();
        }
        return named.query(SELECT + " FROM (" + VIEW + ") v WHERE (v.last_seq > 0 OR v.opened_at IS NOT NULL) "
                + "AND v.other_id = ANY (CAST(:others AS uuid[]))", of(null, me).addValue("others", array(others)), ROW);
    }

    /** Người ở mọi cuộc {@code me} thấy trong danh sách. */
    public List<UUID> peopleListed(UUID me) {
        return named.queryForList("SELECT v.other_id FROM (" + VIEW + ") v WHERE (v.last_seq > 0 OR v.opened_at IS NOT NULL) "
                + "AND v.other_id IS NOT NULL", of(null, me), UUID.class);
    }

    /** Chỉ tăng, không quá tin cuối. @return mốc mới; không tiến ⇒ rỗng */
    public Optional<Long> markRead(UUID id, UUID me, long upToSeq) {
        return named.query("UPDATE chat_member m SET last_read_seq = LEAST(:up, c.last_seq) "
                        + "FROM chat_conversation c WHERE c.id = m.conversation_id AND m.conversation_id = :id "
                        + "AND m.account_id = :me AND m.last_read_seq < LEAST(:up, c.last_seq) "
                        + "RETURNING m.last_read_seq", of(id, me).addValue("up", upToSeq),
                (rs, i) -> rs.getLong("last_read_seq")).stream().findFirst();
    }

    /** @return có đổi thật */
    public boolean setMuted(UUID id, UUID me, boolean muted) {
        return named.update("UPDATE chat_member SET is_muted = :muted WHERE conversation_id = :id "
                + "AND account_id = :me AND is_muted <> :muted", of(id, me).addValue("muted", muted)) > 0;
    }

    /**
     * Xoá cuộc mà người kia đã xoá tài khoản trước. Khoá mọi cuộc của {@code account} trước khi xét, nên hai người
     * xoá cùng lúc thì người sau thấy người trước đã đi.
     */
    public void deleteWhereOnly(UUID account) {
        MapSqlParameterSource p = new MapSqlParameterSource("me", account);
        named.query("SELECT id FROM chat_conversation WHERE low_account_id = :me OR high_account_id = :me ORDER BY id "
                + "FOR UPDATE", p, rs -> { });
        named.update("DELETE FROM chat_conversation WHERE (low_account_id = :me AND high_account_id IS NULL) "
                + "OR (high_account_id = :me AND low_account_id IS NULL)", p);
    }

    private static MapSqlParameterSource of(UUID id, UUID me) {
        return new MapSqlParameterSource("id", id).addValue("me", me);
    }

    static String[] array(Collection<UUID> ids) {
        return ids.stream().map(UUID::toString).toArray(String[]::new);
    }

    /** {@code otherId} {@code null} ⇒ người kia đã xoá tài khoản. */
    public record Row(UUID id, UUID otherId, long lastSeq, long lastSyncSeq, int unread, boolean isMuted,
                      long lastReadSeq, Instant createdAt) {
    }

    public record Locked(UUID id, UUID otherId, long lastSeq, long lastSyncSeq) {
    }

    public record Opened(UUID id, boolean created) {
    }

    public record Page(List<Row> items, long total) {
    }
}
