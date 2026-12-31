package com.aitravelplanner.chat.persistence;

import com.aitravelplanner.chat.domain.MessageKind;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Bảng {@code chat_message}, {@code chat_heart} (V48, V58). Câu lệnh tham gia giao dịch đang mở. */
@Repository
public class ChatMessageRepository {

    private static final RowMapper<Row> ROW = (rs, i) -> {
        Timestamp recalled = rs.getTimestamp("recalled_at");
        return new Row(rs.getObject("id", UUID.class), rs.getObject("conversation_id", UUID.class),
                rs.getObject("sender_id", UUID.class), rs.getObject("client_message_id", UUID.class),
                rs.getLong("seq"), rs.getLong("sync_seq"), MessageKind.fromValue(rs.getString("kind")),
                rs.getString("text"), rs.getObject("media_id", UUID.class), rs.getObject("place_id", UUID.class),
                rs.getObject("custom_place_id", UUID.class),
                rs.getObject("destination_id", UUID.class), rs.getObject("post_id", UUID.class),
                rs.getObject("reply_to_id", UUID.class), recalled != null, rs.getTimestamp("created_at").toInstant());
    };

    private final NamedParameterJdbcTemplate named;

    public ChatMessageRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Mọi lần gửi của một người chạy tuần tự: giới hạn mỗi phút và {@code clientMessageId} không bị vượt. */
    public void lockSender(UUID sender) {
        named.query("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))",
                new MapSqlParameterSource("key", "chat-sender:" + sender), rs -> { });
    }

    /** Lúc gửi các tin của {@code sender} sau {@code since}, cũ trước. */
    public List<Instant> sentSince(UUID sender, Instant since) {
        return named.query("SELECT created_at FROM chat_message WHERE sender_id = :sender AND created_at > :since "
                        + "ORDER BY created_at", new MapSqlParameterSource("sender", sender)
                        .addValue("since", Timestamp.from(since)),
                (rs, i) -> rs.getTimestamp(1).toInstant());
    }

    public void insert(Row r, String textSearch) {
        named.update("INSERT INTO chat_message (id, conversation_id, sender_id, client_message_id, seq, sync_seq, kind, "
                        + "text, text_search, media_id, place_id, custom_place_id, destination_id, post_id, reply_to_id, created_at) "
                        + "VALUES (:id, :conversation, :sender, :client, :seq, :sync, :kind, :text, :search, :media, "
                        + ":place, :customPlace, :destination, :post, :reply, :at)",
                new MapSqlParameterSource("id", r.id()).addValue("conversation", r.conversationId())
                        .addValue("sender", r.senderId()).addValue("client", r.clientMessageId())
                        .addValue("seq", r.seq()).addValue("sync", r.syncSeq()).addValue("kind", r.kind().value())
                        .addValue("text", r.text()).addValue("search", textSearch).addValue("media", r.mediaId())
                        .addValue("place", r.placeId()).addValue("customPlace", r.customPlaceId()).addValue("destination", r.destinationId())
                        .addValue("post", r.postId()).addValue("reply", r.replyToId())
                        .addValue("at", Timestamp.from(r.createdAt())));
    }

    /** {@code after}: mốc vào của người đọc, tin tới mốc coi như không có. */
    public Optional<Row> find(UUID conversation, UUID id, long after) {
        return named.query("SELECT * FROM chat_message WHERE conversation_id = :c AND id = :id AND seq > :after",
                new MapSqlParameterSource("c", conversation).addValue("id", id).addValue("after", after), ROW).stream().findFirst();
    }

    public Optional<Row> findByClientId(UUID conversation, UUID sender, UUID clientMessageId) {
        return named.query("SELECT * FROM chat_message WHERE conversation_id = :c AND sender_id = :s "
                        + "AND client_message_id = :v", new MapSqlParameterSource("c", conversation)
                        .addValue("s", sender).addValue("v", clientMessageId), ROW).stream().findFirst();
    }

    /** {@code limit} tin mới nhất có {@code after < seq < before}, mới trước. */
    public List<Row> before(UUID conversation, long after, long before, int limit) {
        return named.query("SELECT * FROM chat_message WHERE conversation_id = :c AND seq > :after AND seq < :before "
                        + "ORDER BY seq DESC LIMIT :limit", new MapSqlParameterSource("c", conversation)
                        .addValue("after", after).addValue("before", before).addValue("limit", limit), ROW);
    }

    /** Tối đa {@code limit} tin có {@code seq > after}, mới hoặc đổi sau {@code syncSeq}. */
    public List<Row> changedSince(UUID conversation, long after, long syncSeq, int limit) {
        return named.query("SELECT * FROM chat_message WHERE conversation_id = :c AND seq > :after AND sync_seq > :since "
                        + "ORDER BY sync_seq LIMIT :limit", new MapSqlParameterSource("c", conversation)
                        .addValue("after", after).addValue("since", syncSeq).addValue("limit", limit), ROW);
    }

    public Map<UUID, Row> findAll(Collection<UUID> ids) {
        return byKey("SELECT * FROM chat_message WHERE id = ANY (CAST(:ids AS uuid[]))",
                new MapSqlParameterSource(), ids, false);
    }

    /** Tin cuối mà {@code me} thấy ở từng cuộc: sau mốc vào, không của người trong {@code blocked}. Theo id cuộc. */
    public Map<UUID, Row> lastOf(Collection<UUID> conversations, UUID me, Collection<UUID> blocked) {
        return byKey("SELECT x.* FROM chat_member me CROSS JOIN LATERAL (SELECT m.* FROM chat_message m "
                        + "WHERE m.conversation_id = me.conversation_id AND m.seq > me.joined_seq "
                        + "AND (m.sender_id IS NULL OR m.sender_id <> ALL (CAST(:blocked AS uuid[]))) "
                        + "ORDER BY m.seq DESC LIMIT 1) x WHERE me.account_id = :me "
                        + "AND me.conversation_id = ANY (CAST(:ids AS uuid[]))",
                new MapSqlParameterSource("me", me).addValue("blocked", ChatConversationRepository.array(blocked)),
                conversations, true);
    }

    private Map<UUID, Row> byKey(String sql, MapSqlParameterSource params, Collection<UUID> ids,
                                 boolean byConversation) {
        Map<UUID, Row> out = new HashMap<>();
        if (!ids.isEmpty()) {
            named.query(sql, params.addValue("ids", ChatConversationRepository.array(ids)), ROW)
                    .forEach(r -> out.put(byConversation ? r.conversationId() : r.id(), r));
        }
        return out;
    }

    /** Tin có chữ khớp trong các cuộc của {@code me}, mới trước; {@code pattern} là mẫu {@code LIKE} đã thoát ký tự. */
    public List<Hit> search(UUID me, Collection<UUID> blocked, String pattern, int limit) {
        return named.query("SELECT m.*, CASE WHEN c.low_account_id = :me THEN c.high_account_id "
                        + "ELSE c.low_account_id END AS other_id, c.trip_id FROM chat_member me "
                        + "JOIN chat_conversation c ON c.id = me.conversation_id "
                        + "JOIN chat_message m ON m.conversation_id = c.id WHERE me.account_id = :me "
                        + "AND (c.low_account_id IS NULL OR c.low_account_id <> ALL (CAST(:blocked AS uuid[]))) "
                        + "AND (c.high_account_id IS NULL OR c.high_account_id <> ALL (CAST(:blocked AS uuid[]))) "
                        + "AND m.seq > me.joined_seq AND (m.sender_id IS NULL OR m.sender_id <> ALL (CAST(:blocked AS uuid[]))) "
                        + "AND m.text_search LIKE :pattern ESCAPE '\\' ORDER BY m.created_at DESC, m.id DESC LIMIT :limit",
                new MapSqlParameterSource("me", me).addValue("blocked", ChatConversationRepository.array(blocked))
                        .addValue("pattern", pattern).addValue("limit", limit),
                (rs, i) -> new Hit(ROW.mapRow(rs, i), rs.getObject("other_id", UUID.class),
                        rs.getObject("trip_id", UUID.class)));
    }

    /** Xoá nội dung và tim (FR-T193-6). */
    public void recall(UUID id, long syncSeq, Instant now) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", id).addValue("sync", syncSeq)
                .addValue("now", Timestamp.from(now));
        named.update("UPDATE chat_message SET text = NULL, text_search = NULL, media_id = NULL, place_id = NULL, "
                + "custom_place_id = NULL, destination_id = NULL, post_id = NULL, recalled_at = :now, sync_seq = :sync WHERE id = :id", p);
        named.update("DELETE FROM chat_heart WHERE message_id = :id", p);
    }

    public void saveSyncSeq(UUID id, long syncSeq) {
        named.update("UPDATE chat_message SET sync_seq = :sync WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("sync", syncSeq));
    }

    /** @return có đổi */
    public boolean setHeart(UUID id, UUID account, boolean on) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", id).addValue("account", account);
        return named.update(on ? "INSERT INTO chat_heart (message_id, account_id) VALUES (:id, :account) "
                + "ON CONFLICT DO NOTHING" : "DELETE FROM chat_heart WHERE message_id = :id AND account_id = :account",
                p) > 0;
    }

    public Map<UUID, Hearts> heartsOf(Collection<UUID> ids, UUID viewer) {
        Map<UUID, Hearts> out = new HashMap<>();
        if (!ids.isEmpty()) {
            named.query("SELECT message_id, count(*) AS n, bool_or(account_id = :viewer) AS mine FROM chat_heart "
                            + "WHERE message_id = ANY (CAST(:ids AS uuid[])) GROUP BY message_id",
                    new MapSqlParameterSource("viewer", viewer)
                            .addValue("ids", ChatConversationRepository.array(ids)),
                    rs -> {
                        out.put(rs.getObject("message_id", UUID.class),
                                new Hearts(rs.getInt("n"), rs.getBoolean("mine")));
                    });
        }
        return out;
    }

    /** Ảnh trong {@code mediaIds} đang ở trong tin. */
    public Set<UUID> photosAmong(Collection<UUID> mediaIds) {
        return among("media_id", mediaIds);
    }

    /** Nơi trong {@code placeIds} đang ở trong tin. */
    public Set<UUID> placesAmong(Collection<UUID> placeIds) {
        return among("place_id", placeIds);
    }

    private Set<UUID> among(String column, Collection<UUID> ids) {
        return ids.isEmpty() ? Set.of() : new HashSet<>(named.queryForList("SELECT " + column + " FROM chat_message "
                + "WHERE " + column + " = ANY (CAST(:ids AS uuid[]))",
                new MapSqlParameterSource("ids", ChatConversationRepository.array(ids)), UUID.class));
    }

    public record Row(UUID id, UUID conversationId, UUID senderId, UUID clientMessageId, long seq, long syncSeq,
                      MessageKind kind, String text, UUID mediaId, UUID placeId, UUID customPlaceId, UUID destinationId, UUID postId,
                      UUID replyToId, boolean recalled, Instant createdAt) {

        /** Chỉ id: chữ của tin không vào nhật ký. */
        @Override
        public String toString() {
            return "Row[id=" + id + "]";
        }
    }

    /** {@code tripId} có ⇒ tin ở nhóm của chuyến. */
    public record Hit(Row message, UUID otherId, UUID tripId) {
    }

    public record Hearts(int count, boolean isMine) {

        public static final Hearts NONE = new Hearts(0, false);
    }
}
