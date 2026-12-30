package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.application.CheckInAccess;
import com.aitravelplanner.community.application.SharedTripAccess;
import com.aitravelplanner.community.domain.PostKind;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Bài của cả hai loại theo id (TASK-188): chuyến được chia sẻ, bài check-in. */
@Repository
public class PostRepository {

    private final NamedParameterJdbcTemplate named;

    public PostRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Bài trong {@code ids} mà {@code viewer} xem được, một truy vấn; không xem được ⇒ không có khoá. */
    public Map<UUID, Ref> visible(Collection<UUID> ids, UUID viewer) {
        Map<UUID, Ref> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        named.query("SELECT st.id, st.owner_id, 'shared_trip' AS kind FROM community_shared_trip st "
                        + "WHERE st.id = ANY (CAST(:ids AS uuid[])) AND " + SharedTripAccess.visibleSql("st")
                        + " UNION ALL SELECT ci.id, ci.owner_id, 'check_in' FROM community_check_in ci "
                        + "WHERE ci.id = ANY (CAST(:ids AS uuid[])) AND " + CheckInAccess.visibleSql("ci"),
                new MapSqlParameterSource("viewer", viewer)
                        .addValue("ids", ids.stream().map(UUID::toString).toArray(String[]::new)),
                rs -> {
                    UUID id = rs.getObject("id", UUID.class);
                    out.put(id, new Ref(id, rs.getObject("owner_id", UUID.class),
                            PostKind.fromValue(rs.getString("kind"))));
                });
        return out;
    }

    public record Ref(UUID id, UUID ownerId, PostKind kind) {
    }
}
