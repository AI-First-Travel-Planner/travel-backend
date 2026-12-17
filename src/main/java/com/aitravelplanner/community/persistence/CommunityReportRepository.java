package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.domain.ReportReason;
import com.aitravelplanner.community.domain.ReportTargetType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code community_report} (V22, TASK-049). Câu lệnh tham gia giao dịch đang mở. */
@Repository
public class CommunityReportRepository {

    private final JdbcTemplate jdbc;

    public CommunityReportRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Chèn nếu người này chưa báo đối tượng này; đã có (kể cả do request song song) ⇒ {@code false}. */
    public boolean insertIfAbsent(UUID id, UUID reporter, ReportTargetType type, UUID targetId, UUID targetAccount,
                                  ReportReason reason, Instant now) {
        return jdbc.update("INSERT INTO community_report (id, reporter_id, target_type, target_id, target_account_id, "
                        + "reason, status, created_at) VALUES (?, ?, ?, ?, ?, ?, 'pending', ?) "
                        + "ON CONFLICT (reporter_id, target_type, target_id) DO NOTHING",
                id, reporter, type.value(), targetId, targetAccount, reason.value(), Timestamp.from(now)) == 1;
    }

    public Optional<Saved> find(UUID reporter, ReportTargetType type, UUID targetId) {
        List<Saved> rows = jdbc.query("SELECT id, created_at FROM community_report "
                        + "WHERE reporter_id = ? AND target_type = ? AND target_id = ?",
                (rs, i) -> new Saved(rs.getObject("id", UUID.class), rs.getTimestamp("created_at").toInstant()),
                reporter, type.value(), targetId);
        return rows.stream().findFirst();
    }

    public record Saved(UUID id, Instant createdAt) {
    }
}
