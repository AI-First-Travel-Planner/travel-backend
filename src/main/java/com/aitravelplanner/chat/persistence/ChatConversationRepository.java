package com.aitravelplanner.chat.persistence;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code chat_conversation}, {@code chat_member} (V48, V58). Câu lệnh tham gia giao dịch đang mở. */
@Repository
public class ChatConversationRepository {

    /** Trần đếm tin chưa đọc ({@code chat-api.md} §3.1). */
    static final int MAX_UNREAD = 99;

    /**
     * Cuộc như một người trong cuộc thấy: {@code me} là người đọc, {@code other_id} là người kia, rỗng ở nhóm. Nhóm chỉ có
     * tin từ mốc vào nên lúc xếp hạng cũng chỉ tính tin đó.
     */
    private static final String VIEW = "SELECT c.id, CASE WHEN c.low_account_id = m.account_id "
            + "THEN c.high_account_id ELSE c.low_account_id END AS other_id, c.last_seq, c.last_sync_seq, c.created_at, "
            + "COALESCE(CASE WHEN c.last_seq > m.joined_seq THEN c.last_message_at END, m.opened_at, c.created_at) AS sort_at, "
            + "c.trip_id, m.joined_seq, m.opened_at, m.last_read_seq, m.is_muted "
            + "FROM chat_member m JOIN chat_conversation c ON c.id = m.conversation_id WHERE m.account_id = :me";
    private static final String UNREAD = " FROM chat_message u WHERE u.conversation_id = v.id "
            + "AND u.seq > GREATEST(v.last_read_seq, v.joined_seq) AND u.sender_id IS DISTINCT FROM :me "
            + "AND (u.sender_id IS NULL OR u.sender_id <> ALL (CAST(:blocked AS uuid[]))) AND u.recalled_at IS NULL";
    private static final String SELECT = "SELECT v.*, (SELECT count(*) FROM (SELECT 1" + UNREAD + " LIMIT "
            + MAX_UNREAD + ") n) AS unread";
    private static final String NOT_BLOCKED = "(v.other_id IS NULL OR v.other_id <> ALL (CAST(:blocked AS uuid[])))";

    private static final RowMapper<Row> ROW = (rs, i) -> new Row(rs.getObject("id", UUID.class),
            rs.getObject("other_id", UUID.class), rs.getObject("trip_id", UUID.class), rs.getLong("joined_seq"),
            rs.getLong("last_seq"), rs.getLong("last_sync_seq"),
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

    /** Nhóm của chuyến. Hai người tạo cùng lúc: người sau đợi người trước rồi dùng nhóm đó. */
    public Opened openGroup(UUID tripId, Instant now, UUID newId) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", newId).addValue("trip", tripId)
                .addValue("now", Timestamp.from(now));
        if (named.update("INSERT INTO chat_conversation (id, trip_id, created_at) VALUES (:id, :trip, :now) "
                + "ON CONFLICT (trip_id) DO NOTHING", p) > 0) {
            return new Opened(newId, true);
        }
        return new Opened(groupOf(tripId).orElseThrow(), false);
    }

    public Optional<UUID> groupOf(UUID tripId) {
        return named.queryForList("SELECT id FROM chat_conversation WHERE trip_id = :trip",
                new MapSqlParameterSource("trip", tripId), UUID.class).stream().findFirst();
    }

    /**
     * Thêm người vào nhóm với mốc là tin cuối lúc này, tính luôn là đã đọc. Khoá cuộc trước để tin đang gửi có thứ tự với
     * mốc. @return có thêm thật
     */
    public boolean addToGroup(UUID id, UUID account, Instant now) {
        MapSqlParameterSource p = of(id, account).addValue("now", Timestamp.from(now));
        named.query("SELECT id FROM chat_conversation WHERE id = :id FOR UPDATE", p, rs -> { });
        return named.update("INSERT INTO chat_member (conversation_id, account_id, opened_at, joined_seq, last_read_seq) "
                + "SELECT id, :me, :now, last_seq, last_seq FROM chat_conversation WHERE id = :id ON CONFLICT DO NOTHING",
                p) > 0;
    }

    /** Khoá cuộc trước: tin đang gửi xong rồi người đó mới ra. @return có bỏ thật */
    public boolean removeFromGroup(UUID id, UUID account) {
        MapSqlParameterSource p = of(id, account);
        named.query("SELECT id FROM chat_conversation WHERE id = :id FOR UPDATE", p, rs -> { });
        return named.update("DELETE FROM chat_member WHERE conversation_id = :id AND account_id = :me", p) > 0;
    }

    /** Người trong từng cuộc, vào trước đứng trước. */
    public Map<UUID, List<UUID>> membersOf(Collection<UUID> ids) {
        Map<UUID, List<UUID>> out = new HashMap<>();
        if (!ids.isEmpty()) {
            named.query("SELECT conversation_id, account_id FROM chat_member WHERE conversation_id = ANY "
                            + "(CAST(:ids AS uuid[])) ORDER BY opened_at NULLS LAST, account_id",
                    new MapSqlParameterSource("ids", array(ids)), rs -> {
                        out.computeIfAbsent(rs.getObject("conversation_id", UUID.class), k -> new ArrayList<>())
                                .add(rs.getObject("account_id", UUID.class));
                    });
        }
        return out;
    }

    /** Giữ lúc mở đầu tiên. */
    public void markOpened(UUID id, UUID me, Instant now) {
        named.update("UPDATE chat_member SET opened_at = COALESCE(opened_at, :now) WHERE conversation_id = :id "
                + "AND account_id = :me", of(id, me).addValue("now", Timestamp.from(now)));
    }

    /** {@code blocked}: người chặn nhau với {@code me}, không tính vào số tin chưa đọc. */
    public Optional<Row> find(UUID id, UUID me, Collection<UUID> blocked) {
        return named.query(SELECT + " FROM (" + VIEW + " AND c.id = :id) v",
                of(id, me).addValue("blocked", array(blocked)), ROW).stream().findFirst();
    }

    /** Các cuộc trong {@code ids} mà {@code me} ở trong. */
    public List<Row> findAll(Collection<UUID> ids, UUID me, Collection<UUID> blocked) {
        return named.query(SELECT + " FROM (" + VIEW + " AND c.id = ANY (CAST(:ids AS uuid[]))) v",
                of(null, me).addValue("ids", array(ids)).addValue("blocked", array(blocked)), ROW);
    }

    /** Khoá dòng cuộc tới hết giao dịch: mọi lần ghi tin của cuộc chạy tuần tự. Cuộc vừa mất ⇒ rỗng. */
    public Optional<Locked> lock(UUID id, UUID me) {
        return named.query("SELECT low_account_id, high_account_id, trip_id, last_seq, last_sync_seq "
                        + "FROM chat_conversation WHERE id = :id AND (trip_id IS NOT NULL "
                        + "OR :me IN (low_account_id, high_account_id)) FOR UPDATE", of(id, me),
                (rs, i) -> {
                    UUID low = rs.getObject("low_account_id", UUID.class);
                    UUID other = me.equals(low) ? rs.getObject("high_account_id", UUID.class) : low;
                    return new Locked(id, rs.getObject("trip_id", UUID.class),
                            other == null ? List.of() : List.of(other), 0, rs.getLong("last_seq"),
                            rs.getLong("last_sync_seq"));
                }).stream().findFirst().flatMap(c -> c.tripId() == null ? Optional.of(c) : withMembers(c, me));
    }

    /** Đọc người trong nhóm sau khi có khoá, không trong câu khoá: câu đó còn thấy người vừa bị đưa ra. */
    private Optional<Locked> withMembers(Locked c, UUID me) {
        Map<UUID, Long> joined = new LinkedHashMap<>();
        named.query("SELECT account_id, joined_seq FROM chat_member WHERE conversation_id = :id ORDER BY account_id",
                of(c.id(), me), rs -> {
                    joined.put(rs.getObject("account_id", UUID.class), rs.getLong("joined_seq"));
                });
        Long mark = joined.remove(me);
        return mark == null ? Optional.empty() : Optional.of(new Locked(c.id(), c.tripId(),
                List.copyOf(joined.keySet()), mark, c.lastSeq(), c.lastSyncSeq()));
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
    public List<Row> withPeople(UUID me, Collection<UUID> others, Collection<UUID> blocked) {
        if (others.isEmpty()) {
            return List.of();
        }
        return named.query(SELECT + " FROM (" + VIEW + ") v WHERE (v.last_seq > 0 OR v.opened_at IS NOT NULL) "
                + "AND v.other_id = ANY (CAST(:others AS uuid[]))", of(null, me).addValue("others", array(others))
                .addValue("blocked", array(blocked)), ROW);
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

    /** Nhóm đang có của {@code me}. */
    public List<Row> groups(UUID me, Collection<UUID> blocked) {
        return named.query(SELECT + " FROM (" + VIEW + ") v WHERE v.trip_id IS NOT NULL ORDER BY v.sort_at DESC, v.id DESC",
                of(null, me).addValue("blocked", array(blocked)), ROW);
    }

    /**
     * {@code tripId} có ⇒ nhóm của chuyến, {@code otherId} rỗng. Không có: {@code otherId} {@code null} ⇒ người kia đã xoá
     * tài khoản. {@code joinedSeq}: chỉ thấy tin sau số này.
     */
    public record Row(UUID id, UUID otherId, UUID tripId, long joinedSeq, long lastSeq, long lastSyncSeq, int unread, boolean isMuted,
                      long lastReadSeq, Instant createdAt) {

        public boolean isGroup() {
            return tripId != null;
        }
    }

    /** {@code others}: người còn trong cuộc ngoài người gọi; rỗng ở cuộc hai người ⇒ người kia đã xoá tài khoản. */
    public record Locked(UUID id, UUID tripId, List<UUID> others, long joinedSeq, long lastSeq, long lastSyncSeq) {
    }

    public record Opened(UUID id, boolean created) {
    }

    public record Page(List<Row> items, long total) {
    }
}
