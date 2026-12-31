package com.aitravelplanner.assistant.persistence;

import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code assistant_*} ({@code V37}, TASK-073). Mọi đọc của người dùng lọc theo tài khoản và bỏ cuộc đã hết phiên. */
@Repository
public class AssistantRepository {

    private static final RowMapper<Conversation> CONVERSATION = (rs, i) -> new Conversation(
            rs.getObject("id", UUID.class), rs.getObject("account_id", UUID.class),
            rs.getObject("trip_id", UUID.class));

    private static final RowMapper<Message> MESSAGE = (rs, i) -> new Message(
            rs.getObject("id", UUID.class), rs.getObject("conversation_id", UUID.class), rs.getLong("seq"),
            rs.getString("role"), rs.getString("status"), rs.getString("unsupported_reason"),
            rs.getString("content"), rs.getString("suggestions"), rs.getString("proposal"),
            rs.getString("trip_draft"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("completed_at") == null ? null : rs.getTimestamp("completed_at").toInstant());

    private final NamedParameterJdbcTemplate named;

    public AssistantRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    public record Conversation(UUID id, UUID accountId, UUID tripId) {
    }

    public record Message(UUID id, UUID conversationId, long seq, String role, String status,
                          String unsupportedReason, String content, String suggestions, String proposal, String tripDraft,
                          Instant createdAt, Instant completedAt) {

        public boolean isPending() {
            return "pending".equals(status);
        }

        public boolean isFromUser() {
            return "user".equals(role);
        }

        /** Có chữ người dùng gõ: không đưa vào log. */
        @Override
        public String toString() {
            return "Message[id=" + id + "]";
        }
    }

    // --- Cuộc trò chuyện ---

    public void insertConversation(UUID id, UUID accountId, UUID tripId, Instant at) {
        named.update("INSERT INTO assistant_conversation (id, account_id, trip_id, created_at, last_message_at) "
                        + "VALUES (:id, :account, :trip, :at, :at)",
                new MapSqlParameterSource("id", id).addValue("account", accountId).addValue("trip", tripId)
                        .addValue("at", Timestamp.from(at)));
    }

    /** Cuộc duy nhất của mỗi người về chuyến, giữ tới khi xoá chuyến (TASK-206): tạo khi chưa có, rồi khoá. */
    public UUID lockKept(UUID newId, UUID accountId, UUID tripId, Instant at) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", newId).addValue("account", accountId)
                .addValue("trip", tripId).addValue("at", Timestamp.from(at));
        named.update("INSERT INTO assistant_conversation (id, account_id, trip_id, created_at, last_message_at, "
                + "is_kept) VALUES (:id, :account, :trip, :at, :at, true) "
                + "ON CONFLICT (trip_id, account_id) WHERE is_kept DO NOTHING", p);
        return named.queryForObject("SELECT id FROM assistant_conversation WHERE trip_id = :trip AND is_kept "
                + "AND account_id = :account FOR UPDATE", p, UUID.class);
    }

    public Optional<UUID> findKept(UUID accountId, UUID tripId) {
        return named.queryForList("SELECT id FROM assistant_conversation WHERE trip_id = :trip AND is_kept "
                        + "AND account_id = :account", new MapSqlParameterSource("trip", tripId)
                        .addValue("account", accountId), UUID.class).stream().findFirst();
    }

    /** Tin cuối của mỗi cuộc theo chuyến, khoá là chuyến. */
    public Map<UUID, Message> lastKeptMessages(UUID accountId) {
        Map<UUID, Message> out = new HashMap<>();
        named.query("SELECT DISTINCT ON (c.trip_id) c.trip_id, m.* FROM assistant_conversation c "
                        + "JOIN assistant_message m ON m.conversation_id = c.id "
                        + "WHERE c.account_id = :account AND c.is_kept ORDER BY c.trip_id, m.seq DESC",
                new MapSqlParameterSource("account", accountId),
                (RowCallbackHandler) rs -> out.put(rs.getObject("trip_id", UUID.class), MESSAGE.mapRow(rs, 0)));
        return out;
    }

    public Optional<Long> seqOf(UUID conversationId, UUID messageId) {
        return named.queryForList("SELECT seq FROM assistant_message WHERE id = :id AND conversation_id = :c",
                new MapSqlParameterSource("id", messageId).addValue("c", conversationId), Long.class).stream()
                .findFirst();
    }

    /** Khoá cuộc để các câu gửi vào cùng một cuộc chạy lần lượt. */
    public Optional<Conversation> lockConversation(UUID accountId, UUID id, Instant liveSince) {
        return named.query("SELECT * FROM assistant_conversation WHERE id = :id AND account_id = :account "
                        + "AND (is_kept OR last_message_at > :since) FOR UPDATE",
                new MapSqlParameterSource("id", id).addValue("account", accountId)
                        .addValue("since", Timestamp.from(liveSince)), CONVERSATION).stream().findFirst();
    }

    /** Cho bộ trả lời chạy nền, không kiểm chủ. */
    public Optional<Conversation> findConversationOfReply(UUID replyId) {
        return named.query("SELECT c.* FROM assistant_conversation c JOIN assistant_message m "
                        + "ON m.conversation_id = c.id WHERE m.id = :id",
                new MapSqlParameterSource("id", replyId), CONVERSATION).stream().findFirst();
    }

    public void touch(UUID conversationId, Instant at) {
        named.update("UPDATE assistant_conversation SET last_message_at = :at WHERE id = :id",
                new MapSqlParameterSource("id", conversationId).addValue("at", Timestamp.from(at)));
    }

    public int purgeIdleBefore(Instant cutoff) {
        return named.update("DELETE FROM assistant_conversation WHERE last_message_at < :cutoff AND NOT is_kept",
                new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
    }

    // --- Tin nhắn ---

    public void insertUserMessage(UUID id, UUID conversationId, String text, Instant at) {
        named.update("INSERT INTO assistant_message (id, conversation_id, role, status, content, created_at, "
                        + "completed_at) VALUES (:id, :conversation, 'user', 'completed', :text, :at, :at)",
                new MapSqlParameterSource("id", id).addValue("conversation", conversationId).addValue("text", text)
                        .addValue("at", Timestamp.from(at)));
    }

    public void insertPendingReply(UUID id, UUID conversationId, LocalDate quotaDay, Instant at) {
        named.update("INSERT INTO assistant_message (id, conversation_id, role, status, quota_day, created_at) "
                        + "VALUES (:id, :conversation, 'assistant', 'pending', :day, :at)",
                new MapSqlParameterSource("id", id).addValue("conversation", conversationId).addValue("day", quotaDay)
                        .addValue("at", Timestamp.from(at)));
    }

    public boolean hasPending(UUID conversationId) {
        return Boolean.TRUE.equals(named.queryForObject("SELECT EXISTS (SELECT 1 FROM assistant_message "
                        + "WHERE conversation_id = :id AND status = 'pending')",
                new MapSqlParameterSource("id", conversationId), Boolean.class));
    }

    /** Cho bộ trả lời chạy nền, không kiểm chủ. */
    public Optional<Message> findReply(UUID id) {
        return named.query("SELECT * FROM assistant_message WHERE id = :id", new MapSqlParameterSource("id", id),
                MESSAGE).stream().findFirst();
    }

    public Optional<Message> findMessage(UUID accountId, UUID id, Instant liveSince) {
        return named.query("SELECT m.* FROM assistant_message m JOIN assistant_conversation c "
                        + "ON c.id = m.conversation_id WHERE m.id = :id AND c.account_id = :account "
                        + "AND (c.is_kept OR c.last_message_at > :since)",
                new MapSqlParameterSource("id", id).addValue("account", accountId)
                        .addValue("since", Timestamp.from(liveSince)), MESSAGE).stream().findFirst();
    }

    /** {@code limit} tin mới nhất cũ hơn {@code beforeSeq}, trả theo thứ tự cũ → mới. */
    public List<Message> messagesBefore(UUID conversationId, long beforeSeq, int limit) {
        List<Message> newestFirst = new ArrayList<>(named.query("SELECT * FROM assistant_message "
                        + "WHERE conversation_id = :id AND seq < :before ORDER BY seq DESC LIMIT :limit",
                new MapSqlParameterSource("id", conversationId).addValue("before", beforeSeq)
                        .addValue("limit", limit), MESSAGE));
        Collections.reverse(newestFirst);
        return newestFirst;
    }

    /** Bản nháp chuyến mới nhất của cuộc (TASK-205). */
    public Optional<String> latestTripDraft(UUID conversationId, long beforeSeq) {
        return named.queryForList("SELECT trip_draft::text FROM assistant_message WHERE conversation_id = :id "
                        + "AND seq < :before AND trip_draft IS NOT NULL ORDER BY seq DESC LIMIT 1",
                new MapSqlParameterSource("id", conversationId).addValue("before", beforeSeq), String.class).stream()
                .findFirst();
    }

    /**
     * Kết thúc trả lời nếu còn {@code pending}; đã kết thúc hoặc đã xoá ⇒ rỗng, kết quả về sau bị bỏ.
     *
     * @return ngày đã trừ lượt
     */
    public Optional<LocalDate> finish(UUID id, String status, String reason, String text, String suggestions,
                                      String proposal, String tripDraft, Instant at) {
        return named.query("UPDATE assistant_message SET status = :status, unsupported_reason = :reason, "
                        + "content = :text, suggestions = CAST(:suggestions AS jsonb), "
                        + "proposal = CAST(:proposal AS jsonb), trip_draft = CAST(:draft AS jsonb), "
                        + "completed_at = :at "
                        + "WHERE id = :id AND status = 'pending' RETURNING quota_day",
                new MapSqlParameterSource("id", id).addValue("status", status).addValue("reason", reason)
                        .addValue("text", text).addValue("suggestions", suggestions).addValue("proposal", proposal)
                        .addValue("draft", tripDraft)
                        .addValue("at", Timestamp.from(at)),
                (rs, i) -> rs.getObject("quota_day", LocalDate.class)).stream().findFirst();
    }

    public List<UUID> pendingCreatedBefore(Instant cutoff) {
        return named.queryForList("SELECT id FROM assistant_message WHERE status = 'pending' "
                        + "AND created_at < :cutoff ORDER BY created_at",
                new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)), UUID.class);
    }

    // --- Lượt mỗi ngày ---

    /** Trừ một lượt nếu còn, trong một câu lệnh. @return số đã dùng sau khi trừ; rỗng ⇒ hết lượt */
    public Optional<Integer> charge(UUID accountId, LocalDate day, int limit) {
        if (limit < 1) {
            return Optional.empty();
        }
        return named.queryForList("INSERT INTO assistant_quota (account_id, day, used) VALUES (:account, :day, 1) "
                        + "ON CONFLICT (account_id, day) DO UPDATE SET used = assistant_quota.used + 1 "
                        + "WHERE assistant_quota.used < :limit RETURNING used",
                new MapSqlParameterSource("account", accountId).addValue("day", day).addValue("limit", limit),
                Integer.class).stream().findFirst();
    }

    public void refund(UUID accountId, LocalDate day) {
        named.update("UPDATE assistant_quota SET used = used - 1 WHERE account_id = :account AND day = :day "
                + "AND used > 0", new MapSqlParameterSource("account", accountId).addValue("day", day));
    }

    /** Đếm một lần gọi AI nếu chưa chạm trần, trong một câu lệnh. */
    public boolean takeCall(UUID accountId, LocalDate day, int limit) {
        return limit > 0 && named.update("INSERT INTO assistant_quota (account_id, day, used, calls) "
                        + "VALUES (:account, :day, 0, 1) ON CONFLICT (account_id, day) "
                        + "DO UPDATE SET calls = assistant_quota.calls + 1 WHERE assistant_quota.calls < :limit",
                new MapSqlParameterSource("account", accountId).addValue("day", day).addValue("limit", limit)) > 0;
    }

    public int calls(UUID accountId, LocalDate day) {
        return named.queryForList("SELECT calls FROM assistant_quota WHERE account_id = :account AND day = :day",
                new MapSqlParameterSource("account", accountId).addValue("day", day), Integer.class).stream()
                .findFirst().orElse(0);
    }

    public int used(UUID accountId, LocalDate day) {
        return named.queryForList("SELECT used FROM assistant_quota WHERE account_id = :account AND day = :day",
                new MapSqlParameterSource("account", accountId).addValue("day", day), Integer.class).stream()
                .findFirst().orElse(0);
    }

    public int deleteQuotaBefore(LocalDate day) {
        return named.update("DELETE FROM assistant_quota WHERE day < :day", new MapSqlParameterSource("day", day));
    }
}
