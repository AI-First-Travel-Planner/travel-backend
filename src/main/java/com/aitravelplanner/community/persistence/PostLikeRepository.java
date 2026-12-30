package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.domain.PostKind;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Bảng {@code community_post_like} (TASK-059, {@code V27}; bài check-in: TASK-188, {@code V47}). */
@Repository
public class PostLikeRepository {

    private final NamedParameterJdbcTemplate named;

    public PostLikeRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Lặp lại không thêm dòng. @return 1 khi thêm dòng mới, 0 khi đã thích. */
    public int like(UUID postId, PostKind kind, UUID account, Instant now) {
        return named.update("INSERT INTO community_post_like (" + PostColumns.of(kind) + ", account_id, created_at) "
                        + "VALUES (:post, :account, :at) ON CONFLICT DO NOTHING",
                new MapSqlParameterSource("post", postId).addValue("account", account)
                        .addValue("at", Timestamp.from(now)));
    }

    public void unlike(UUID postId, UUID account) {
        named.update("DELETE FROM community_post_like WHERE post_id = :post AND account_id = :account",
                new MapSqlParameterSource("post", postId).addValue("account", account));
    }

    public int count(UUID postId) {
        Integer n = named.queryForObject("SELECT count(*) FROM community_post_like WHERE post_id = :post",
                new MapSqlParameterSource("post", postId), Integer.class);
        return n == null ? 0 : n;
    }

    /** Số thích và {@code viewer} đã thích chưa, theo lô; bài chưa ai thích ⇒ không có khoá. */
    public Map<UUID, Likes> likesOf(Collection<UUID> postIds, UUID viewer) {
        Map<UUID, Likes> out = new HashMap<>();
        if (postIds.isEmpty()) {
            return out;
        }
        named.query("SELECT post_id, count(*) AS n, bool_or(account_id = :viewer) AS mine "
                        + "FROM community_post_like WHERE post_id = ANY (CAST(:ids AS uuid[])) "
                        + "GROUP BY post_id",
                new MapSqlParameterSource("viewer", viewer)
                        .addValue("ids", postIds.stream().map(UUID::toString).toArray(String[]::new)),
                rs -> {
                    out.put(rs.getObject("post_id", UUID.class),
                            new Likes(rs.getInt("n"), rs.getBoolean("mine")));
                });
        return out;
    }

    /** Tổng lượt thích trên chuyến và bài check-in {@code public} của {@code owner} (RD-08, FR-T059-3, FR-T188-6). */
    public int publicTotal(UUID owner) {
        Integer n = named.queryForObject("SELECT (SELECT count(*) FROM community_post_like l "
                        + "JOIN community_shared_trip st ON st.id = l.shared_trip_id "
                        + "WHERE st.owner_id = :owner AND st.level = 'public') "
                        + "+ (SELECT count(*) FROM community_post_like l "
                        + "JOIN community_check_in ci ON ci.id = l.check_in_id "
                        + "WHERE ci.owner_id = :owner AND ci.visibility = 'public')",
                new MapSqlParameterSource("owner", owner), Integer.class);
        return n == null ? 0 : n;
    }

    public record Likes(int count, boolean likedByViewer) {
        public static final Likes NONE = new Likes(0, false);
    }
}
