package com.aitravelplanner.notification.persistence;

import com.aitravelplanner.community.domain.PostKind;
import com.aitravelplanner.notification.domain.NotificationType;
import com.aitravelplanner.notification.domain.TargetKind;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Bảng {@code notification}, {@code notification_actor} ({@code V34}, {@code V56}, TASK-068, TASK-204). Đọc luôn bỏ người làm trong
 * {@code hidden} (chặn hai chiều): thông báo cộng đồng không còn người làm nào thấy được thì không hiện, không tính
 * chưa đọc; bỏ chặn ⇒ hiện lại.
 */
@Repository
public class NotificationRepository {

    /** Người làm thấy được, người gần nhất trước; thông báo hệ thống luôn thấy. */
    private static final String VISIBLE_FROM = "FROM notification n "
            + "LEFT JOIN LATERAL (SELECT count(*) AS cnt, "
            + "(array_agg(a.actor_id ORDER BY a.acted_at DESC, a.actor_id))[1] AS latest_actor "
            + "FROM notification_actor a WHERE a.notification_id = n.id "
            + "AND a.actor_id <> ALL (CAST(:hidden AS uuid[]))) va ON true "
            + "WHERE n.recipient_id = :recipient AND n.created_at >= :since "
            + "AND (n.type = 'plan.job.completed' OR va.cnt > 0) ";

    private static final String CHAT = "conversation_id IS NOT NULL";
    private static final String NOT_CHAT = "conversation_id IS NULL";

    private static final RowMapper<Row> ROW = (rs, i) -> new Row(
            rs.getObject("id", UUID.class),
            rs.getObject("recipient_id", UUID.class),
            NotificationType.fromValue(rs.getString("type")),
            TargetKind.fromValue(rs.getString("target_kind")),
            rs.getObject("trip_id", UUID.class),
            rs.getObject("job_id", UUID.class),
            rs.getObject("post_id", UUID.class),
            rs.getString("post_kind") == null ? null : PostKind.fromValue(rs.getString("post_kind")),
            rs.getObject("comment_id", UUID.class),
            rs.getObject("target_account_id", UUID.class),
            (Integer) rs.getObject("option_count", Integer.class),
            rs.getString("destination_label"),
            rs.getObject("latest_actor", UUID.class),
            rs.getInt("cnt"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("read_at") == null ? null : rs.getTimestamp("read_at").toInstant(),
            rs.getObject("conversation_id", UUID.class),
            rs.getInt("message_count"),
            rs.getLong("last_message_seq"));

    private final NamedParameterJdbcTemplate named;

    public NotificationRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Khoá theo người nhận trong giao dịch: ghi thông báo của một người chạy lần lượt (gộp, chống lặp, cắt 200). */
    public void lockRecipient(UUID recipient) {
        named.query("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))",
                new MapSqlParameterSource("key", "notification:" + recipient), rs -> { });
    }

    /** {@code actor} đã có trong thông báo cùng loại, cùng đối tượng của {@code recipient} từ {@code since}. */
    public boolean actedSince(UUID recipient, NotificationType type, UUID postId, UUID targetAccountId, UUID actor,
                              Instant since) {
        Boolean found = named.queryForObject("SELECT EXISTS (SELECT 1 FROM notification n "
                        + "JOIN notification_actor a ON a.notification_id = n.id "
                        + "WHERE n.recipient_id = :recipient AND n.type = :type "
                        + "AND n.post_id IS NOT DISTINCT FROM :post "
                        + "AND n.target_account_id IS NOT DISTINCT FROM :account "
                        + "AND a.actor_id = :actor AND a.acted_at >= :since)",
                new MapSqlParameterSource("recipient", recipient).addValue("type", type.value())
                        .addValue("post", postId).addValue("account", targetAccountId).addValue("actor", actor)
                        .addValue("since", Timestamp.from(since)), Boolean.class);
        return Boolean.TRUE.equals(found);
    }

    /** Như {@link #actedSince} theo chuyến ({@code trip.*}, TASK-212). */
    public boolean actedOnTripSince(UUID recipient, NotificationType type, UUID tripId, UUID actor, Instant since) {
        return Boolean.TRUE.equals(named.queryForObject("SELECT EXISTS (SELECT 1 FROM notification n "
                        + "JOIN notification_actor a ON a.notification_id = n.id WHERE n.recipient_id = :recipient "
                        + "AND n.type = :type AND n.trip_id = :trip AND a.actor_id = :actor AND a.acted_at >= :since)",
                new MapSqlParameterSource("recipient", recipient).addValue("type", type.value())
                        .addValue("trip", tripId).addValue("actor", actor).addValue("since", Timestamp.from(since)),
                Boolean.class));
    }

    /**
     * Thông báo thích bài {@code postId} chưa đọc, tạo từ {@code since}, mới nhất; để gộp lượt thích. Không lọc chặn:
     * nhóm đang ẩn vì mọi người làm bị chặn mà có người mới thích thì hiện lại với {@code created_at} cũ (hiếm, chấp
     * nhận).
     */
    public Optional<UUID> findLikeGroup(UUID recipient, UUID postId, Instant since) {
        return named.queryForList("SELECT id FROM notification WHERE recipient_id = :recipient "
                        + "AND type = 'feed.like.received' AND post_id = :post AND read_at IS NULL "
                        + "AND created_at >= :since ORDER BY created_at DESC LIMIT 1",
                new MapSqlParameterSource("recipient", recipient).addValue("post", postId)
                        .addValue("since", Timestamp.from(since)), UUID.class).stream().findFirst();
    }

    public void insert(New n) {
        named.update("INSERT INTO notification (id, recipient_id, type, target_kind, trip_id, job_id, post_id, "
                        + "comment_id, target_account_id, option_count, destination_label, created_at, post_kind) VALUES "
                        + "(:id, :recipient, :type, :kind, :trip, :job, :post, :comment, :account, :options, "
                        + ":destination, :at, :postKind)",
                new MapSqlParameterSource("id", n.id()).addValue("recipient", n.recipientId())
                        .addValue("type", n.type().value()).addValue("kind", n.type().targetKind().value())
                        .addValue("trip", n.tripId()).addValue("job", n.jobId()).addValue("post", n.postId())
                        .addValue("comment", n.commentId()).addValue("account", n.targetAccountId())
                        .addValue("options", n.optionCount()).addValue("destination", n.destinationLabel())
                        .addValue("at", Timestamp.from(n.createdAt()))
                        .addValue("postKind", n.postKind() == null ? null : n.postKind().value(), Types.VARCHAR));
    }

    /** Thêm người làm; đã có ⇒ cập nhật lúc làm. */
    public void addActor(UUID notificationId, UUID actor, Instant at) {
        named.update("INSERT INTO notification_actor (notification_id, actor_id, acted_at) VALUES (:id, :actor, :at) "
                        + "ON CONFLICT (notification_id, actor_id) DO UPDATE SET acted_at = EXCLUDED.acted_at",
                new MapSqlParameterSource("id", notificationId).addValue("actor", actor)
                        .addValue("at", Timestamp.from(at)));
    }

    /**
     * Nhóm tin của cuộc còn gộp được: tạo từ {@code since}, dòng hộp chưa đọc, người nhận chưa đọc tới tin cuối của nhóm.
     */
    public Optional<ChatGroup> findChatGroup(UUID recipient, UUID conversationId, long lastReadSeq, Instant since) {
        return named.query("SELECT id, pushed_at IS NOT NULL AS pushed FROM notification "
                        + "WHERE recipient_id = :recipient AND conversation_id = :conversation AND read_at IS NULL "
                        + "AND last_message_seq > :read AND created_at >= :since ORDER BY created_at DESC, id DESC LIMIT 1",
                new MapSqlParameterSource("recipient", recipient).addValue("conversation", conversationId)
                        .addValue("read", lastReadSeq).addValue("since", Timestamp.from(since)),
                (rs, i) -> new ChatGroup(rs.getObject("id", UUID.class), rs.getBoolean("pushed"))).stream().findFirst();
    }

    /** Dòng của tin đầu trong nhóm gộp; người gửi thêm bằng {@link #addActor}. {@code sender} rỗng ở nhóm chat của chuyến. */
    public void insertChat(UUID id, UUID recipient, UUID conversationId, UUID sender, long seq, Instant at) {
        named.update("INSERT INTO notification (id, recipient_id, type, target_kind, target_account_id, "
                        + "conversation_id, message_count, last_message_seq, created_at) VALUES (:id, :recipient, :type, "
                        + ":kind, :sender, :conversation, 1, :seq, :at)",
                new MapSqlParameterSource("id", id).addValue("recipient", recipient)
                        .addValue("type", NotificationType.CHAT_MESSAGE_RECEIVED.value())
                        .addValue("kind", TargetKind.CHAT_CONVERSATION.value()).addValue("sender", sender)
                        .addValue("conversation", conversationId).addValue("seq", seq)
                        .addValue("at", Timestamp.from(at)));
    }

    public void addMessage(UUID id, long seq) {
        named.update("UPDATE notification SET message_count = message_count + 1, last_message_seq = :seq WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("seq", seq));
    }

    /** Giữ {@code keep} thông báo mới nhất của {@code recipient}, không tính tin nhắn. */
    public int trim(UUID recipient, int keep) {
        return trim(recipient, keep, false);
    }

    /** Như {@link #trim}, chỉ với tin nhắn: hai tập cắt riêng (§3.7). */
    public int trimChat(UUID recipient, int keep) {
        return trim(recipient, keep, true);
    }

    private int trim(UUID recipient, int keep, boolean chat) {
        return named.update("DELETE FROM notification WHERE id IN (SELECT id FROM notification "
                        + "WHERE recipient_id = :recipient AND " + (chat ? CHAT : NOT_CHAT)
                        + " ORDER BY created_at DESC, id DESC OFFSET :keep)",
                new MapSqlParameterSource("recipient", recipient).addValue("keep", keep));
    }

    /**
     * Số thông báo của {@code recipient} đã xếp đẩy từ {@code since} (giới hạn 60 lần mỗi giờ), cùng tập với
     * {@code type}: tin nhắn hoặc mọi loại khác.
     */
    public int countPushedSince(UUID recipient, NotificationType type, Instant since) {
        Integer n = named.queryForObject("SELECT count(*) FROM notification WHERE recipient_id = :recipient "
                        + "AND pushed_at >= :since AND "
                        + (type == NotificationType.CHAT_MESSAGE_RECEIVED ? CHAT : NOT_CHAT),
                new MapSqlParameterSource("recipient", recipient).addValue("since", Timestamp.from(since)),
                Integer.class);
        return n == null ? 0 : n;
    }

    public void markPushed(UUID id, Instant at) {
        named.update("UPDATE notification SET pushed_at = :at WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("at", Timestamp.from(at)));
    }

    public int deleteCreatedBefore(Instant cutoff) {
        return named.update("DELETE FROM notification WHERE created_at < :cutoff",
                new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
    }

    public List<Row> page(UUID recipient, Collection<UUID> hidden, Instant since, boolean unreadOnly, int limit,
                          int offset) {
        return named.query("SELECT n.*, va.cnt, va.latest_actor " + VISIBLE_FROM
                        + (unreadOnly ? "AND n.read_at IS NULL " : "")
                        + "ORDER BY n.created_at DESC, n.id DESC LIMIT :limit OFFSET :offset",
                params(recipient, hidden, since).addValue("limit", limit).addValue("offset", offset), ROW);
    }

    public long count(UUID recipient, Collection<UUID> hidden, Instant since, boolean unreadOnly) {
        Long n = named.queryForObject("SELECT count(*) " + VISIBLE_FROM + (unreadOnly ? "AND n.read_at IS NULL" : ""),
                params(recipient, hidden, since), Long.class);
        return n == null ? 0 : n;
    }

    public Optional<Row> findVisible(UUID recipient, UUID id, Collection<UUID> hidden, Instant since) {
        return named.query("SELECT n.*, va.cnt, va.latest_actor " + VISIBLE_FROM + "AND n.id = :id",
                params(recipient, hidden, since).addValue("id", id), ROW).stream().findFirst();
    }

    /** Đánh dấu đã đọc nếu chưa; giữ {@code read_at} cũ. */
    public void markRead(UUID id, Instant at) {
        named.update("UPDATE notification SET read_at = :at WHERE id = :id AND read_at IS NULL",
                new MapSqlParameterSource("id", id).addValue("at", Timestamp.from(at)));
    }

    /** Đánh dấu mọi thông báo thấy được, chưa đọc, tạo tới {@code at}. @return số đã đánh dấu. */
    public int markAllRead(UUID recipient, Collection<UUID> hidden, Instant since, Instant at) {
        return named.update("UPDATE notification SET read_at = :at WHERE id IN (SELECT n.id " + VISIBLE_FROM
                        + "AND n.read_at IS NULL AND n.created_at <= :at)",
                params(recipient, hidden, since).addValue("at", Timestamp.from(at)));
    }

    private static MapSqlParameterSource params(UUID recipient, Collection<UUID> hidden, Instant since) {
        return new MapSqlParameterSource("recipient", recipient)
                .addValue("hidden", hidden.stream().map(UUID::toString).toArray(String[]::new))
                .addValue("since", Timestamp.from(since));
    }

    /** Thông báo mới; người làm thêm bằng {@link #addActor}. */
    public record New(UUID id, UUID recipientId, NotificationType type, UUID tripId, UUID jobId, UUID postId,
                      PostKind postKind, UUID commentId, UUID targetAccountId, Integer optionCount,
                      String destinationLabel, Instant createdAt) {
    }

    /**
     * Một thông báo thấy được: {@code latestActorId} và {@code actorCount} chỉ tính người không bị chặn. Ba field
     * cuối chỉ có ở tin nhắn (0 ở loại khác).
     */
    public record Row(UUID id, UUID recipientId, NotificationType type, TargetKind targetKind, UUID tripId,
                      UUID jobId, UUID postId, PostKind postKind, UUID commentId, UUID targetAccountId,
                      Integer optionCount, String destinationLabel, UUID latestActorId, int actorCount, Instant createdAt,
                      Instant readAt, UUID conversationId, int messageCount, long lastMessageSeq) {
    }

    /** {@code isPushed}: nhóm đã xếp đẩy một lần. */
    public record ChatGroup(UUID id, boolean isPushed) {
    }
}
