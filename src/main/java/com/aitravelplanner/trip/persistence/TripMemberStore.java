package com.aitravelplanner.trip.persistence;

import com.aitravelplanner.trip.domain.MemberRole;
import com.aitravelplanner.trip.domain.TripMember;
import org.springframework.dao.DuplicateKeyException;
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

/**
 * Bảng {@code trip_member} (V57, TASK-212): mọi người trừ Trưởng nhóm. Câu lệnh tham gia giao dịch đang mở; lần ghi nào
 * cũng chạy khi người gọi đang giữ khoá dòng chuyến.
 */
@Repository
public class TripMemberStore {

    private static final RowMapper<TripMember> ROW = (rs, i) -> new TripMember(rs.getObject("id", UUID.class),
            rs.getObject("trip_id", UUID.class), rs.getObject("account_id", UUID.class), rs.getString("name"),
            MemberRole.fromValue(rs.getString("role")), rs.getTimestamp("joined_at").toInstant());

    private final NamedParameterJdbcTemplate named;

    public TripMemberStore(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Vai trò của {@code account} trong chuyến, gồm Trưởng nhóm; không phải thành viên ⇒ rỗng. */
    public Optional<MemberRole> roleOf(UUID tripId, UUID account) {
        return named.query("SELECT CASE WHEN t.account_id = :account THEN 'owner' ELSE m.role END AS role FROM trip t "
                        + "LEFT JOIN trip_member m ON m.trip_id = t.id AND m.account_id = :account WHERE t.id = :trip "
                        + "AND (t.account_id = :account OR m.id IS NOT NULL)",
                params(tripId).addValue("account", account),
                (rs, i) -> MemberRole.fromValue(rs.getString("role"))).stream().findFirst();
    }

    /** Vai trò của {@code account} và số thành viên theo lô; chuyến người đó không tham gia ⇒ không có khoá. */
    public Map<UUID, Membership> memberships(Collection<UUID> tripIds, UUID account) {
        Map<UUID, Membership> out = new HashMap<>();
        if (tripIds.isEmpty()) {
            return out;
        }
        named.query("SELECT t.id, CASE WHEN t.account_id = :account THEN 'owner' ELSE me.role END AS role, "
                        + "1 + (SELECT count(*) FROM trip_member m WHERE m.trip_id = t.id) AS members FROM trip t "
                        + "LEFT JOIN trip_member me ON me.trip_id = t.id AND me.account_id = :account "
                        + "WHERE t.id IN (:trips) AND (t.account_id = :account OR me.id IS NOT NULL)",
                new MapSqlParameterSource("trips", tripIds).addValue("account", account),
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> out.put(rs.getObject("id", UUID.class),
                        new Membership(MemberRole.fromValue(rs.getString("role")), rs.getInt("members"))));
        return out;
    }

    /** Không gồm Trưởng nhóm; vào trước đứng trước. */
    public List<TripMember> ofTrip(UUID tripId) {
        return named.query("SELECT * FROM trip_member WHERE trip_id = :trip ORDER BY joined_at, id", params(tripId),
                ROW);
    }

    /** Tài khoản của mọi thành viên, Trưởng nhóm đứng đầu; không gồm người chỉ có tên. */
    public List<UUID> accountsOf(UUID tripId) {
        return named.queryForList("SELECT account_id FROM (SELECT account_id, 0 AS rank, created_at AS at FROM trip "
                + "WHERE id = :trip UNION ALL SELECT account_id, 1, joined_at FROM trip_member WHERE trip_id = :trip "
                + "AND account_id IS NOT NULL) x ORDER BY rank, at, account_id", params(tripId), UUID.class);
    }

    public int count(UUID tripId) {
        Integer n = named.queryForObject("SELECT count(*) FROM trip_member WHERE trip_id = :trip", params(tripId),
                Integer.class);
        return n == null ? 0 : n;
    }

    public Optional<TripMember> find(UUID tripId, UUID memberId) {
        return named.query("SELECT * FROM trip_member WHERE trip_id = :trip AND id = :id",
                params(tripId).addValue("id", memberId), ROW).stream().findFirst();
    }

    /** @throws DuplicateKeyException trùng tên một người chỉ có tên khác */
    public void insert(TripMember m) {
        named.update("INSERT INTO trip_member (id, trip_id, account_id, name, role, joined_at) "
                        + "VALUES (:id, :trip, :account, :name, :role, :at)",
                params(m.tripId()).addValue("id", m.id()).addValue("account", m.accountId())
                        .addValue("name", m.name()).addValue("role", m.role().value())
                        .addValue("at", Timestamp.from(m.joinedAt())));
    }

    public boolean hasName(UUID tripId, String name) {
        return Boolean.TRUE.equals(named.queryForObject("SELECT EXISTS (SELECT 1 FROM trip_member "
                + "WHERE trip_id = :trip AND lower(name) = lower(:name))", params(tripId).addValue("name", name),
                Boolean.class));
    }

    public void updateRole(UUID memberId, MemberRole role) {
        named.update("UPDATE trip_member SET role = :role WHERE id = :id",
                new MapSqlParameterSource("id", memberId).addValue("role", role.value()));
    }

    public void delete(UUID memberId) {
        named.update("DELETE FROM trip_member WHERE id = :id", new MapSqlParameterSource("id", memberId));
    }

    /** Khoá mọi chuyến của {@code owner}, theo thứ tự id. */
    public List<UUID> lockOwnedBy(UUID owner) {
        return named.queryForList("SELECT id FROM trip WHERE account_id = :owner ORDER BY id FOR UPDATE",
                new MapSqlParameterSource("owner", owner), UUID.class);
    }

    private static MapSqlParameterSource params(UUID tripId) {
        return new MapSqlParameterSource("trip", tripId);
    }

    public record Membership(MemberRole role, int memberCount) {
    }
}
