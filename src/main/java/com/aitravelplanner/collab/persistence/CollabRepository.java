package com.aitravelplanner.collab.persistence;

import com.aitravelplanner.collab.domain.TripInvitation;
import com.aitravelplanner.trip.domain.MemberRole;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Bảng {@code trip_invitation}, {@code trip_join_*} (V57, TASK-212). Câu lệnh tham gia giao dịch đang mở. */
@Repository
public class CollabRepository {

    private static final RowMapper<TripInvitation> INVITATION = (rs, i) -> new TripInvitation(
            rs.getObject("id", UUID.class), rs.getObject("trip_id", UUID.class),
            rs.getObject("invitee_id", UUID.class), rs.getObject("inviter_id", UUID.class),
            MemberRole.fromValue(rs.getString("role")), TripInvitation.Status.fromValue(rs.getString("status")),
            rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("expires_at").toInstant());

    private static final RowMapper<JoinRequest> REQUEST = (rs, i) -> new JoinRequest(rs.getObject("id", UUID.class),
            rs.getObject("trip_id", UUID.class), rs.getObject("applicant_id", UUID.class),
            rs.getTimestamp("created_at").toInstant());

    private static final String OPEN_FOR = "FROM trip_invitation WHERE invitee_id = :account AND status = 'pending' "
            + "AND expires_at > :now AND inviter_id <> ALL (CAST(:hidden AS uuid[])) ";

    private final NamedParameterJdbcTemplate named;

    public CollabRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    // --- Lời mời ---

    /** Lời mời chưa nhận lời: đang chờ, hoặc tạo từ {@code since}. Mới nhất trước. */
    public List<TripInvitation> invitationsOf(UUID tripId, Instant since, Instant now) {
        return named.query("SELECT * FROM trip_invitation WHERE trip_id = :trip AND status <> 'accepted' "
                        + "AND (created_at >= :since OR (status = 'pending' AND expires_at > :now)) "
                        + "ORDER BY created_at DESC, id DESC",
                trip(tripId).addValue("since", ts(since)).addValue("now", ts(now)), INVITATION);
    }

    public Optional<TripInvitation> lockInvitation(UUID tripId, UUID invitee) {
        return named.query("SELECT * FROM trip_invitation WHERE trip_id = :trip AND invitee_id = :account FOR UPDATE",
                trip(tripId).addValue("account", invitee), INVITATION).stream().findFirst();
    }

    /** Chỉ lời mời gửi cho {@code invitee}; chưa khoá. */
    public Optional<TripInvitation> findInvitation(UUID id, UUID invitee) {
        return named.query("SELECT * FROM trip_invitation WHERE id = :id AND invitee_id = :account",
                new MapSqlParameterSource("id", id).addValue("account", invitee), INVITATION).stream().findFirst();
    }

    public void insertInvitation(TripInvitation i) {
        named.update("INSERT INTO trip_invitation (id, trip_id, invitee_id, inviter_id, role, status, created_at, "
                        + "expires_at) VALUES (:id, :trip, :account, :inviter, :role, :status, :at, :expires)",
                trip(i.tripId()).addValue("id", i.id()).addValue("account", i.inviteeId())
                        .addValue("inviter", i.inviterId()).addValue("role", i.role().value())
                        .addValue("status", i.status().value()).addValue("at", ts(i.createdAt()))
                        .addValue("expires", ts(i.expiresAt())));
    }

    public void renewInvitation(UUID id, UUID inviter, MemberRole role, Instant expiresAt) {
        named.update("UPDATE trip_invitation SET inviter_id = :inviter, role = :role, expires_at = :expires "
                        + "WHERE id = :id", new MapSqlParameterSource("id", id).addValue("inviter", inviter)
                        .addValue("role", role.value()).addValue("expires", ts(expiresAt)));
    }

    public void setInvitationStatus(UUID id, TripInvitation.Status status) {
        named.update("UPDATE trip_invitation SET status = :status WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("status", status.value()));
    }

    public void deleteInvitation(UUID id) {
        named.update("DELETE FROM trip_invitation WHERE id = :id", new MapSqlParameterSource("id", id));
    }

    /** Bỏ lời mời chưa nhận lời của chuyến. @return số dòng đã xoá */
    public int withdrawInvitation(UUID tripId, UUID id) {
        return named.update("DELETE FROM trip_invitation WHERE id = :id AND trip_id = :trip AND status <> 'accepted'",
                trip(tripId).addValue("id", id));
    }

    public void deleteInvitationOf(UUID tripId, UUID invitee) {
        named.update("DELETE FROM trip_invitation WHERE trip_id = :trip AND invitee_id = :account",
                trip(tripId).addValue("account", invitee));
    }

    public List<TripInvitation> openInvitationsFor(UUID invitee, Collection<UUID> hidden, Instant now, int limit,
                                                   int offset) {
        return named.query("SELECT * " + OPEN_FOR + "ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset",
                open(invitee, hidden, now).addValue("limit", limit).addValue("offset", offset), INVITATION);
    }

    public long countOpenInvitationsFor(UUID invitee, Collection<UUID> hidden, Instant now) {
        Long n = named.queryForObject("SELECT count(*) " + OPEN_FOR, open(invitee, hidden, now), Long.class);
        return n == null ? 0 : n;
    }

    /** Chuyến trong {@code tripIds} đang mời {@code invitee}. */
    public Set<UUID> tripsInviting(UUID invitee, Collection<UUID> tripIds, Instant now) {
        return tripIds.isEmpty() ? Set.of() : new HashSet<>(named.queryForList("SELECT trip_id " + OPEN_FOR
                        + "AND trip_id IN (:trips)", open(invitee, List.of(), now).addValue("trips", tripIds),
                UUID.class));
    }

    /** Dọn lời mời đã trả lời hoặc hết hạn trước {@code before}. */
    public int deleteInvitationsExpiredBefore(Instant before) {
        return named.update("DELETE FROM trip_invitation WHERE expires_at < :before",
                new MapSqlParameterSource("before", ts(before)));
    }

    /** Người gửi yêu cầu, chưa khoá. */
    public Optional<UUID> applicantOf(UUID tripId, UUID requestId) {
        return named.queryForList("SELECT applicant_id FROM trip_join_request WHERE id = :id AND trip_id = :trip",
                trip(tripId).addValue("id", requestId), UUID.class).stream().findFirst();
    }

    // --- Mã tham gia ---

    public Optional<Code> findCode(UUID tripId, Instant now) {
        return named.query("SELECT * FROM trip_join_code WHERE trip_id = :trip AND expires_at > :now",
                trip(tripId).addValue("now", ts(now)), CollabRepository::code).stream().findFirst();
    }

    public Optional<Code> findCode(String code, Instant now) {
        return named.query("SELECT * FROM trip_join_code WHERE code = :code AND expires_at > :now",
                new MapSqlParameterSource("code", code).addValue("now", ts(now)), CollabRepository::code).stream()
                .findFirst();
    }

    /** Thay mã của chuyến. {@code false} khi trùng mã của chuyến khác: gọi lại với mã mới. */
    public boolean replaceCode(Code c) {
        named.update("DELETE FROM trip_join_code WHERE trip_id = :trip", trip(c.tripId()));
        return named.update("INSERT INTO trip_join_code (trip_id, code, expires_at) VALUES (:trip, :code, :expires) "
                + "ON CONFLICT (code) DO NOTHING", trip(c.tripId()).addValue("code", c.code())
                .addValue("expires", ts(c.expiresAt()))) == 1;
    }

    private static Code code(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Code(rs.getObject("trip_id", UUID.class), rs.getString("code"),
                rs.getTimestamp("expires_at").toInstant());
    }

    // --- Yêu cầu vào ---

    public List<JoinRequest> requestsOf(UUID tripId) {
        return named.query("SELECT * FROM trip_join_request WHERE trip_id = :trip ORDER BY created_at, id",
                trip(tripId), REQUEST);
    }

    public List<JoinRequest> requestsBy(UUID applicant, int limit, int offset) {
        return named.query("SELECT * FROM trip_join_request WHERE applicant_id = :account "
                        + "ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset",
                new MapSqlParameterSource("account", applicant).addValue("limit", limit).addValue("offset", offset),
                REQUEST);
    }

    public long countRequestsBy(UUID applicant) {
        Long n = named.queryForObject("SELECT count(*) FROM trip_join_request WHERE applicant_id = :account",
                new MapSqlParameterSource("account", applicant), Long.class);
        return n == null ? 0 : n;
    }

    public Optional<JoinRequest> findRequest(UUID tripId, UUID applicant) {
        return named.query("SELECT * FROM trip_join_request WHERE trip_id = :trip AND applicant_id = :account",
                trip(tripId).addValue("account", applicant), REQUEST).stream().findFirst();
    }

    /** Khoá yêu cầu để duyệt và thu hồi không chạy chồng nhau. */
    public Optional<JoinRequest> lockRequest(UUID tripId, UUID id) {
        return named.query("SELECT * FROM trip_join_request WHERE trip_id = :trip AND id = :id FOR UPDATE",
                trip(tripId).addValue("id", id), REQUEST).stream().findFirst();
    }

    public void insertRequest(JoinRequest r) {
        named.update("INSERT INTO trip_join_request (id, trip_id, applicant_id, created_at) "
                + "VALUES (:id, :trip, :account, :at)", trip(r.tripId()).addValue("id", r.id())
                .addValue("account", r.applicantId()).addValue("at", ts(r.createdAt())));
    }

    public int withdrawRequest(UUID id, UUID applicant) {
        return named.update("DELETE FROM trip_join_request WHERE id = :id AND applicant_id = :account",
                new MapSqlParameterSource("id", id).addValue("account", applicant));
    }

    public void deleteRequestOf(UUID tripId, UUID applicant) {
        named.update("DELETE FROM trip_join_request WHERE trip_id = :trip AND applicant_id = :account",
                trip(tripId).addValue("account", applicant));
    }

    // --- Lần nhập mã ---

    /** Khoá theo người nhập, bỏ lần cũ hơn {@code since}. @return các lần còn lại, cũ nhất trước */
    public List<Instant> lockAttempts(UUID account, Instant since) {
        MapSqlParameterSource p = new MapSqlParameterSource("key", "trip-join:" + account).addValue("account", account)
                .addValue("since", ts(since));
        named.query("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))", p, rs -> { });
        named.update("DELETE FROM trip_join_attempt WHERE account_id = :account AND at <= :since", p);
        return named.query("SELECT at FROM trip_join_attempt WHERE account_id = :account ORDER BY at", p,
                (rs, i) -> rs.getTimestamp("at").toInstant());
    }

    public void insertAttempt(UUID account, Instant at) {
        named.update("INSERT INTO trip_join_attempt (account_id, at) VALUES (:account, :at)",
                new MapSqlParameterSource("account", account).addValue("at", ts(at)));
    }

    public int deleteAttemptsBefore(Instant before) {
        return named.update("DELETE FROM trip_join_attempt WHERE at < :before",
                new MapSqlParameterSource("before", ts(before)));
    }

    private static MapSqlParameterSource trip(UUID tripId) {
        return new MapSqlParameterSource("trip", tripId);
    }

    private static MapSqlParameterSource open(UUID invitee, Collection<UUID> hidden, Instant now) {
        return new MapSqlParameterSource("account", invitee).addValue("now", ts(now))
                .addValue("hidden", hidden.stream().map(UUID::toString).toArray(String[]::new));
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i);
    }

    /** Mã là bí mật chia sẻ: không đưa vào log. */
    public record Code(UUID tripId, String code, Instant expiresAt) {

        @Override
        public String toString() {
            return "Code[tripId=" + tripId + "]";
        }
    }

    public record JoinRequest(UUID id, UUID tripId, UUID applicantId, Instant createdAt) {
    }
}
