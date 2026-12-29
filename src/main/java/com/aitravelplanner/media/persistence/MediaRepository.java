package com.aitravelplanner.media.persistence;

import com.aitravelplanner.media.domain.FailureReason;
import com.aitravelplanner.media.domain.Media;
import com.aitravelplanner.media.domain.MediaKind;
import com.aitravelplanner.media.domain.MediaStatus;
import com.aitravelplanner.media.domain.ModerationStatus;
import com.aitravelplanner.media.domain.RejectionReason;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code media} ({@code V36}, TASK-070). Đổi trạng thái luôn có điều kiện trạng thái cũ. */
@Repository
public class MediaRepository {

    private static final String COLUMNS = "id, account_id, kind, status, moderation, rejection_reason, failure_reason, "
            + "content_type, size_bytes, width, height, store_public_id, upload_expires_at, created_at, processing_at, "
            + "ready_at";

    private static final RowMapper<Media> MAPPER = MediaRepository::map;
    private static final RowMapper<StoreRef> STORE_REF = (rs, i) -> new StoreRef(rs.getString("store_public_id"),
            rs.getTimestamp("created_at").toInstant());

    private final NamedParameterJdbcTemplate named;

    public MediaRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    public void insert(Media m) {
        named.update("INSERT INTO media (id, account_id, kind, status, moderation, content_type, size_bytes, "
                        + "store_public_id, upload_expires_at, created_at, updated_at) VALUES (:id, :account, :kind, "
                        + ":status, :moderation, :contentType, :size, :publicId, :expires, :created, :created)",
                new MapSqlParameterSource("id", m.id()).addValue("account", m.accountId())
                        .addValue("kind", m.kind().value()).addValue("status", m.status().value())
                        .addValue("moderation", m.moderation().value()).addValue("contentType", m.contentType())
                        .addValue("size", m.sizeBytes()).addValue("publicId", m.storePublicId())
                        .addValue("expires", ts(m.uploadExpiresAt())).addValue("created", ts(m.createdAt())));
    }

    public Optional<Media> findOwned(UUID id, UUID account) {
        return named.query("SELECT " + COLUMNS + " FROM media WHERE id = :id AND account_id = :account",
                new MapSqlParameterSource("id", id).addValue("account", account), MAPPER).stream().findFirst();
    }

    /** Như {@link #findOwned}, khoá dòng tới hết giao dịch. */
    public Optional<Media> lockOwned(UUID id, UUID account) {
        return named.query("SELECT " + COLUMNS + " FROM media WHERE id = :id AND account_id = :account FOR UPDATE",
                new MapSqlParameterSource("id", id).addValue("account", account), MAPPER).stream().findFirst();
    }

    /** Ảnh {@code ready} trong {@code ids}, một truy vấn. */
    public List<Media> findReady(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return named.query("SELECT " + COLUMNS + " FROM media WHERE id IN (:ids) AND status = 'ready'",
                new MapSqlParameterSource("ids", ids), MAPPER);
    }

    /** Mốc thôi được giữ; {@code null} ⇒ đang được giữ lại. */
    public void setReleasedAt(UUID id, Instant at) {
        named.update("UPDATE media SET released_at = :at WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("at", ts(at), java.sql.Types.TIMESTAMP));
    }

    public int countCreatedSince(UUID account, Instant since) {
        Integer n = named.queryForObject("SELECT count(*) FROM media WHERE account_id = :account AND created_at > :since",
                new MapSqlParameterSource("account", account).addValue("since", ts(since)), Integer.class);
        return n == null ? 0 : n;
    }

    public Optional<Instant> oldestCreatedSince(UUID account, Instant since) {
        Timestamp t = named.queryForObject("SELECT min(created_at) FROM media WHERE account_id = :account "
                        + "AND created_at > :since",
                new MapSqlParameterSource("account", account).addValue("since", ts(since)), Timestamp.class);
        return Optional.ofNullable(t).map(Timestamp::toInstant);
    }

    /** Đạt kiểm ở kho: {@code ready} (loại không kiểm) hoặc {@code processing}. */
    public int markInspected(UUID id, MediaStatus status, int width, int height, long bytes, Instant now) {
        return named.update("UPDATE media SET status = :status, width = :w, height = :h, size_bytes = :bytes, "
                        + "content_type = 'image/jpeg', processing_at = :processingAt, ready_at = :readyAt, "
                        + "updated_at = :now "
                        + "WHERE id = :id AND status = 'awaiting_upload'",
                new MapSqlParameterSource("id", id).addValue("status", status.value()).addValue("w", width)
                        .addValue("h", height).addValue("bytes", bytes).addValue("now", ts(now))
                        .addValue("processingAt", status == MediaStatus.PROCESSING ? ts(now) : null,
                                java.sql.Types.TIMESTAMP)
                        .addValue("readyAt", status == MediaStatus.READY ? ts(now) : null,
                                java.sql.Types.TIMESTAMP));
    }

    public int markRejected(UUID id, MediaStatus from, RejectionReason reason, ModerationStatus moderation,
                            Instant now) {
        return named.update("UPDATE media SET status = 'rejected', rejection_reason = :reason, "
                        + "moderation = COALESCE(CAST(:moderation AS varchar), moderation), updated_at = :now "
                        + "WHERE id = :id AND status = :from",
                new MapSqlParameterSource("id", id).addValue("from", from.value()).addValue("reason", reason.value())
                        .addValue("moderation", moderation == null ? null : moderation.value())
                        .addValue("now", ts(now)));
    }

    public int markFailed(UUID id, MediaStatus from, FailureReason reason, Instant now) {
        return named.update("UPDATE media SET status = 'failed', failure_reason = :reason, updated_at = :now "
                        + "WHERE id = :id AND status = :from",
                new MapSqlParameterSource("id", id).addValue("from", from.value()).addValue("reason", reason.value())
                        .addValue("now", ts(now)));
    }

    public int markModerationPassed(UUID id, Instant now) {
        return named.update("UPDATE media SET status = 'ready', moderation = 'passed', ready_at = :now, "
                        + "moderation_checked_at = :now, updated_at = :now WHERE id = :id AND status = 'processing'",
                new MapSqlParameterSource("id", id).addValue("now", ts(now)));
    }

    public void markModerationChecked(UUID id, Instant now) {
        named.update("UPDATE media SET moderation_checked_at = :now WHERE id = :id AND status = 'processing'",
                new MapSqlParameterSource("id", id).addValue("now", ts(now)));
    }

    /** Ảnh {@code processing} chưa hỏi trong {@code checkedBefore}. */
    public List<Media> processingDue(Instant checkedBefore, int limit) {
        return named.query("SELECT " + COLUMNS + " FROM media WHERE status = 'processing' AND "
                        + "(moderation_checked_at IS NULL OR moderation_checked_at <= :before) "
                        + "ORDER BY processing_at LIMIT :limit",
                new MapSqlParameterSource("before", ts(checkedBefore)).addValue("limit", limit), MAPPER);
    }

    /** Mã ở kho và lúc tạo của một ảnh đã xoá khỏi CSDL, để xếp xoá ở kho. */
    public record StoreRef(String storePublicId, Instant createdAt) {
    }

    public Optional<StoreRef> deleteReturningStoreRef(UUID id) {
        return named.query("DELETE FROM media WHERE id = :id RETURNING store_public_id, created_at",
                new MapSqlParameterSource("id", id), STORE_REF).stream().findFirst();
    }

    /** Vị trí trong lượt duyệt của bộ dọn. */
    public record CleanupCandidate(UUID id, Instant createdAt) {
    }

    /**
     * Trong giao dịch: ảnh tạo, và nếu từng được giữ thì thôi giữ, trước {@code cutoff}; đứng sau {@code after}
     * ({@code null} ⇒ từ đầu). Khoá các dòng trả về; dòng đang bị giao dịch khác khoá thì bỏ qua, để lượt sau.
     */
    public List<CleanupCandidate> lockExpired(Instant cutoff, CleanupCandidate after, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource("cutoff", ts(cutoff)).addValue("limit", limit);
        String position = "";
        if (after != null) {
            position = "AND (created_at, id) > (:afterCreated, :afterId) ";
            params.addValue("afterCreated", ts(after.createdAt())).addValue("afterId", after.id());
        }
        return named.query("SELECT id, created_at FROM media WHERE created_at < :cutoff "
                        + "AND (released_at IS NULL OR released_at < :cutoff) " + position
                        + "ORDER BY created_at, id LIMIT :limit FOR UPDATE SKIP LOCKED", params,
                (rs, i) -> new CleanupCandidate(rs.getObject("id", UUID.class), instant(rs, "created_at")));
    }

    public List<StoreRef> storeRefsOf(UUID account) {
        return named.query("SELECT store_public_id, created_at FROM media WHERE account_id = :account",
                new MapSqlParameterSource("account", account), STORE_REF);
    }

    /** Trong giao dịch: tuần tự hoá §2.1 của cùng tài khoản để đếm 60 lượt/giờ đúng khi gọi song song. */
    public void lockAccountUploads(UUID account) {
        named.query("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))",
                new MapSqlParameterSource("key", "media-upload:" + account), rs -> null);
    }

    private static Media map(ResultSet rs, int row) throws SQLException {
        String rejection = rs.getString("rejection_reason");
        String failure = rs.getString("failure_reason");
        return new Media(rs.getObject("id", UUID.class), rs.getObject("account_id", UUID.class),
                MediaKind.fromValue(rs.getString("kind")).orElseThrow(),
                MediaStatus.fromValue(rs.getString("status")), ModerationStatus.fromValue(rs.getString("moderation")),
                rejection == null ? null : RejectionReason.fromValue(rejection),
                failure == null ? null : FailureReason.fromValue(failure),
                rs.getString("content_type"), rs.getLong("size_bytes"), (Integer) rs.getObject("width"),
                (Integer) rs.getObject("height"), rs.getString("store_public_id"),
                instant(rs, "upload_expires_at"), instant(rs, "created_at"), instant(rs, "processing_at"),
                instant(rs, "ready_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
