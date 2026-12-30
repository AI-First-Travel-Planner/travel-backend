package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.application.CheckInAccess;
import com.aitravelplanner.community.application.SharedTripAccess;
import com.aitravelplanner.community.persistence.SharedTripRepository.Page;
import com.aitravelplanner.community.domain.PostKind;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code community_comment} (V25, TASK-057; bài check-in: V47, TASK-188). Câu lệnh tham gia giao dịch đang mở. */
@Repository
public class PostCommentRepository {

    /** Mỗi bình luận gốc trả tối đa ngần này câu trả lời ({@code community-api.md} §2.8). */
    public static final int MAX_REPLIES = 50;

    private static final RowMapper<Row> ROW = (rs, i) -> new Row(
            rs.getObject("id", UUID.class),
            rs.getObject("post_id", UUID.class),
            rs.getObject("author_id", UUID.class),
            rs.getObject("parent_comment_id", UUID.class),
            rs.getString("content"),
            rs.getTimestamp("created_at").toInstant());

    private final NamedParameterJdbcTemplate named;

    public PostCommentRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /**
     * Bình luận {@code :viewer} được thấy: tác giả không chặn hai chiều với người xem, người xem chưa báo cáo bình
     * luận đó (RD-09h).
     */
    private static String visibleToViewer(String alias) {
        String a = alias + ".";
        return "NOT EXISTS (SELECT 1 FROM community_block b WHERE (b.blocker_id = :viewer AND b.blocked_id = "
                + a + "author_id) OR (b.blocker_id = " + a + "author_id AND b.blocked_id = :viewer)) "
                + "AND NOT EXISTS (SELECT 1 FROM community_report r WHERE r.reporter_id = :viewer "
                + "AND r.target_type = 'comment' AND r.target_id = " + a + "id)";
    }

    public void insert(Row r, PostKind kind) {
        named.update("INSERT INTO community_comment (id, " + PostColumns.of(kind) + ", author_id, parent_comment_id, content, "
                        + "created_at) VALUES (:id, :post, :author, :parent, :content, :at)",
                params(r));
    }

    /** Dữ liệu mẫu §5: thêm nếu chưa có. */
    public void seed(Row r) {
        named.update("INSERT INTO community_comment (id, shared_trip_id, author_id, parent_comment_id, content, "
                        + "created_at) VALUES (:id, :post, :author, :parent, :content, :at) ON CONFLICT DO NOTHING",
                params(r));
    }

    /** Bình luận {@code id} thuộc bài {@code postId}. */
    public Optional<Row> find(UUID id, UUID postId) {
        return named.query("SELECT * FROM community_comment WHERE id = :id AND post_id = :post",
                new MapSqlParameterSource("id", id).addValue("post", postId), ROW).stream().findFirst();
    }

    /** Như {@link #find} nhưng chỉ khi {@code viewer} thấy bình luận (không chặn hai chiều, chưa báo cáo). */
    public Optional<Row> findVisible(UUID id, UUID postId, UUID viewer) {
        return named.query("SELECT * FROM community_comment c WHERE c.id = :id AND c.post_id = :post AND "
                        + visibleToViewer("c"),
                new MapSqlParameterSource("id", id).addValue("post", postId).addValue("viewer", viewer), ROW)
                .stream().findFirst();
    }

    /** Bình luận {@code id} thuộc bài, tác giả không chặn hai chiều với {@code viewer} (thích, TASK-058). */
    public Optional<Row> findNotBlocked(UUID id, UUID postId, UUID viewer) {
        return named.query("SELECT * FROM community_comment c WHERE c.id = :id AND c.post_id = :post AND "
                        + "NOT EXISTS (SELECT 1 FROM community_block b WHERE (b.blocker_id = :viewer AND b.blocked_id = "
                        + "c.author_id) OR (b.blocker_id = c.author_id AND b.blocked_id = :viewer))",
                new MapSqlParameterSource("id", id).addValue("post", postId).addValue("viewer", viewer), ROW)
                .stream().findFirst();
    }

    /** Lượt thích bình luận; lặp lại không thêm dòng (TASK-058). */
    public void like(UUID commentId, UUID account, Instant now) {
        named.update("INSERT INTO community_comment_like (comment_id, account_id, created_at) "
                        + "VALUES (:comment, :account, :at) ON CONFLICT DO NOTHING",
                new MapSqlParameterSource("comment", commentId).addValue("account", account)
                        .addValue("at", Timestamp.from(now)));
    }

    public void unlike(UUID commentId, UUID account) {
        named.update("DELETE FROM community_comment_like WHERE comment_id = :comment AND account_id = :account",
                new MapSqlParameterSource("comment", commentId).addValue("account", account));
    }

    public int likeCount(UUID commentId) {
        Integer n = named.queryForObject("SELECT count(*) FROM community_comment_like WHERE comment_id = :comment",
                new MapSqlParameterSource("comment", commentId), Integer.class);
        return n == null ? 0 : n;
    }

    /** Số thích và {@code viewer} đã thích chưa, theo lô; bình luận chưa ai thích ⇒ không có khoá. */
    public Map<UUID, Likes> likesOf(Collection<UUID> commentIds, UUID viewer) {
        Map<UUID, Likes> out = new HashMap<>();
        if (commentIds.isEmpty()) {
            return out;
        }
        named.query("SELECT comment_id, count(*) AS n, bool_or(account_id = :viewer) AS mine "
                        + "FROM community_comment_like WHERE comment_id = ANY (CAST(:ids AS uuid[])) GROUP BY comment_id",
                new MapSqlParameterSource("viewer", viewer)
                        .addValue("ids", commentIds.stream().map(UUID::toString).toArray(String[]::new)),
                rs -> {
                    out.put(rs.getObject("comment_id", UUID.class), new Likes(rs.getInt("n"), rs.getBoolean("mine")));
                });
        return out;
    }

    /** Xoá cứng; câu trả lời xoá theo khoá ngoại. */
    public void delete(UUID id) {
        named.update("DELETE FROM community_comment WHERE id = :id", new MapSqlParameterSource("id", id));
    }

    /** Bình luận gốc của bài, cũ trước ({@code created_at, id}); tổng tính cùng câu lệnh. */
    public Page<Row> pageRoots(UUID postId, UUID viewer, int limit, int offset) {
        MapSqlParameterSource p = new MapSqlParameterSource("post", postId).addValue("viewer", viewer)
                .addValue("limit", limit).addValue("offset", offset);
        String where = "WHERE c.post_id = :post AND c.parent_comment_id IS NULL AND " + visibleToViewer("c");
        List<Object[]> rows = named.query("SELECT c.*, count(*) OVER () AS total FROM community_comment c " + where
                        + " ORDER BY c.created_at, c.id LIMIT :limit OFFSET :offset", p,
                (rs, i) -> new Object[]{ROW.mapRow(rs, i), rs.getLong("total")});
        long total;
        if (rows.isEmpty()) {
            Long n = named.queryForObject("SELECT count(*) FROM community_comment c " + where, p, Long.class);
            total = n == null ? 0 : n;
        } else {
            total = (long) rows.get(0)[1];
        }
        return new Page<>(rows.stream().map(r -> (Row) r[0]).toList(), total);
    }

    /** Câu trả lời của các gốc, một truy vấn; mỗi gốc tối đa {@link #MAX_REPLIES}, cũ trước. */
    public List<Row> repliesOf(Collection<UUID> rootIds, UUID viewer) {
        if (rootIds.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource p = new MapSqlParameterSource("viewer", viewer)
                .addValue("roots", rootIds.stream().map(UUID::toString).toArray(String[]::new))
                .addValue("max", MAX_REPLIES);
        return named.query("SELECT * FROM (SELECT c.*, row_number() OVER (PARTITION BY c.parent_comment_id "
                + "ORDER BY c.created_at, c.id) AS rn FROM community_comment c "
                + "WHERE c.parent_comment_id = ANY (CAST(:roots AS uuid[])) AND " + visibleToViewer("c")
                + ") x WHERE x.rn <= :max ORDER BY x.created_at, x.id", p, ROW);
    }

    /** Số bình luận (gốc + trả lời) theo bài, một truy vấn; bài không có ⇒ không có khoá. */
    public Map<UUID, Integer> countByPosts(Collection<UUID> postIds) {
        Map<UUID, Integer> out = new HashMap<>();
        if (postIds.isEmpty()) {
            return out;
        }
        named.query("SELECT post_id, count(*) AS n FROM community_comment "
                        + "WHERE post_id = ANY (CAST(:posts AS uuid[])) GROUP BY post_id",
                new MapSqlParameterSource("posts", postIds.stream().map(UUID::toString).toArray(String[]::new)),
                rs -> {
                    out.put(rs.getObject("post_id", UUID.class), rs.getInt("n"));
                });
        return out;
    }

    /**
     * Tác giả của bình luận {@code id} khi bài xem được ({@link SharedTripAccess}, {@link CheckInAccess}) và tác giả không chặn hai
     * chiều với {@code :viewer} — cho báo cáo bình luận (FR-T057-5).
     */
    public Optional<UUID> authorIfReportable(UUID id, UUID viewer) {
        return named.query("SELECT c.author_id FROM community_comment c WHERE c.id = :id AND ("
                        + "EXISTS (SELECT 1 FROM community_shared_trip st WHERE st.id = c.shared_trip_id AND "
                        + SharedTripAccess.visibleSql("st") + ") OR EXISTS (SELECT 1 FROM community_check_in ci "
                        + "WHERE ci.id = c.check_in_id AND " + CheckInAccess.visibleSql("ci") + "))"
                        + " AND NOT EXISTS (SELECT 1 FROM community_block b WHERE (b.blocker_id = :viewer AND "
                        + "b.blocked_id = c.author_id) OR (b.blocker_id = c.author_id AND b.blocked_id = :viewer))",
                new MapSqlParameterSource("id", id).addValue("viewer", viewer),
                (rs, i) -> rs.getObject(1, UUID.class)).stream().findFirst();
    }

    private static MapSqlParameterSource params(Row r) {
        return new MapSqlParameterSource("id", r.id()).addValue("post", r.postId())
                .addValue("author", r.authorId()).addValue("parent", r.parentCommentId(), java.sql.Types.OTHER)
                .addValue("content", r.content()).addValue("at", Timestamp.from(r.createdAt()));
    }

    public record Likes(int count, boolean likedByViewer) {
        public static final Likes NONE = new Likes(0, false);
    }

    public record Row(UUID id, UUID postId, UUID authorId, UUID parentCommentId, String content,
                      Instant createdAt) {
    }
}
