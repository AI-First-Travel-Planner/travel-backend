package com.aitravelplanner.notification.persistence;

import com.aitravelplanner.community.domain.PostKind;
import com.aitravelplanner.notification.domain.NotificationType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Bảng {@code push_outbox} ({@code V35}, TASK-069; ADR-E12 mục 2–5). */
@Repository
public class PushOutboxRepository {

    private final NamedParameterJdbcTemplate named;

    public PushOutboxRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    public void insert(UUID id, UUID notificationId, UUID deviceId, Instant now) {
        named.update("INSERT INTO push_outbox (id, notification_id, device_id, created_at, next_attempt_at) "
                        + "VALUES (:id, :notification, :device, :now, :now) ON CONFLICT DO NOTHING",
                new MapSqlParameterSource("id", id).addValue("notification", notificationId)
                        .addValue("device", deviceId).addValue("now", Timestamp.from(now)));
    }

    /** Bỏ đẩy đang chờ tới máy {@code deviceId} (máy chuyển tài khoản). */
    public int deleteForDevice(UUID deviceId) {
        return named.update("DELETE FROM push_outbox WHERE device_id = :device",
                new MapSqlParameterSource("device", deviceId));
    }

    /** Bỏ đẩy đang chờ của {@code recipient} thuộc một loại (vừa tắt công tắc). */
    public int deleteForType(UUID recipient, NotificationType type) {
        return named.update("DELETE FROM push_outbox o USING notification n WHERE n.id = o.notification_id "
                        + "AND n.recipient_id = :recipient AND n.type = :type",
                new MapSqlParameterSource("recipient", recipient).addValue("type", type.value()));
    }

    /** Bỏ đẩy đang chờ của các nhóm tin mà {@code recipient} đã đọc tới tin cuối ({@code upToSeq}). */
    public int deleteForConversation(UUID recipient, UUID conversationId, long upToSeq) {
        return named.update("DELETE FROM push_outbox o USING notification n WHERE n.id = o.notification_id "
                        + "AND n.recipient_id = :recipient AND n.conversation_id = :conversation "
                        + "AND n.last_message_seq <= :seq",
                new MapSqlParameterSource("recipient", recipient).addValue("conversation", conversationId)
                        .addValue("seq", upToSeq));
    }

    /**
     * Nhận tối đa {@code limit} dòng đến hạn, chưa ai giữ hoặc hết hạn giữ: đặt hạn giữ mới và trả dòng kèm dữ liệu kiểm
     * lại lúc gửi. Một replica (ADR-E02 Decision 4); {@code SKIP LOCKED} để an toàn khi chạy chồng.
     */
    public List<Claimed> claim(Instant now, Instant leaseUntil, int limit) {
        return named.query("WITH due AS (SELECT id FROM push_outbox WHERE next_attempt_at <= :now "
                        + "AND (lease_until IS NULL OR lease_until < :now) ORDER BY next_attempt_at LIMIT :limit "
                        + "FOR UPDATE SKIP LOCKED) "
                        + "UPDATE push_outbox o SET lease_until = :lease FROM due, notification n, "
                        + "notification_device d WHERE o.id = due.id AND n.id = o.notification_id "
                        + "AND d.device_id = o.device_id "
                        + "RETURNING o.id, o.notification_id, o.device_id, o.created_at, o.attempts, n.recipient_id, "
                        + "n.type, n.post_kind, d.account_id, d.permission, d.fcm_token",
                new MapSqlParameterSource("now", Timestamp.from(now)).addValue("lease", Timestamp.from(leaseUntil))
                        .addValue("limit", limit),
                (rs, i) -> new Claimed(rs.getObject("id", UUID.class), rs.getObject("notification_id", UUID.class),
                        rs.getObject("device_id", UUID.class), rs.getTimestamp("created_at").toInstant(),
                        rs.getInt("attempts"), rs.getObject("recipient_id", UUID.class),
                        NotificationType.fromValue(rs.getString("type")),
                        PostKind.CHECK_IN.value().equals(rs.getString("post_kind")), rs.getObject("account_id", UUID.class),
                        rs.getString("permission"), rs.getString("fcm_token")));
    }

    public void delete(UUID id) {
        named.update("DELETE FROM push_outbox WHERE id = :id", new MapSqlParameterSource("id", id));
    }

    public void reschedule(UUID id, int attempts, Instant next) {
        named.update("UPDATE push_outbox SET attempts = :attempts, next_attempt_at = :next, lease_until = NULL "
                        + "WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("attempts", attempts)
                        .addValue("next", Timestamp.from(next)));
    }

    public int deleteCreatedBefore(Instant cutoff) {
        return named.update("DELETE FROM push_outbox WHERE created_at < :cutoff",
                new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
    }

    /** Dòng đã nhận. {@code token} nhạy cảm: không ghi log. */
    public record Claimed(UUID id, UUID notificationId, UUID deviceId, Instant createdAt, int attempts,
                          UUID recipientId, NotificationType type, boolean aboutCheckIn, UUID deviceAccountId,
                          String permission, String token) {

        @Override
        public String toString() {
            return "Claimed[id=" + id + ", notificationId=" + notificationId + ", deviceId=" + deviceId + "]";
        }
    }
}
