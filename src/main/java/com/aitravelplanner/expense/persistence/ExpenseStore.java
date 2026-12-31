package com.aitravelplanner.expense.persistence;

import com.aitravelplanner.expense.domain.Expense;
import com.aitravelplanner.expense.domain.ExpenseCategory;
import com.aitravelplanner.expense.domain.ExpenseSummary;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Bảng {@code expense} (V60, TASK-219). Câu lệnh tham gia giao dịch đang mở; lần ghi nào cũng chạy khi người gọi đang giữ
 * khoá dòng chuyến.
 */
@Repository
public class ExpenseStore {

    private static final RowMapper<Expense> ROW = (rs, i) -> new Expense(rs.getObject("id", UUID.class),
            rs.getObject("trip_id", UUID.class), rs.getLong("amount_vnd"),
            ExpenseCategory.parse(rs.getString("category")).orElseThrow(), rs.getString("description"),
            rs.getObject("spent_on", LocalDate.class), rs.getObject("activity_id", UUID.class),
            rs.getObject("created_by", UUID.class), rs.getInt("version"), rs.getTimestamp("created_at").toInstant());

    private static final String FILTER = " FROM expense WHERE trip_id = :trip "
            + "AND (:date::date IS NULL OR spent_on = :date) AND (:category::varchar IS NULL OR category = :category) "
            + "AND (:activity::uuid IS NULL OR activity_id = :activity)";

    private final NamedParameterJdbcTemplate named;

    public ExpenseStore(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Điều kiện {@code null} ⇒ không lọc. */
    public record Filter(LocalDate date, ExpenseCategory category, UUID activityId) {
    }

    public List<Expense> page(UUID tripId, Filter filter, int limit, int offset) {
        return named.query("SELECT *" + FILTER + " ORDER BY spent_on DESC, created_at DESC, id DESC "
                + "LIMIT :limit OFFSET :offset", params(tripId, filter).addValue("limit", limit)
                .addValue("offset", offset), ROW);
    }

    public long count(UUID tripId, Filter filter) {
        Long n = named.queryForObject("SELECT count(*)" + FILTER, params(tripId, filter), Long.class);
        return n == null ? 0 : n;
    }

    public Optional<Expense> find(UUID tripId, UUID id) {
        return named.query("SELECT * FROM expense WHERE trip_id = :trip AND id = :id",
                new MapSqlParameterSource("trip", tripId).addValue("id", id), ROW).stream().findFirst();
    }

    public List<ExpenseSummary.Part> totals(UUID tripId) {
        return named.query("SELECT spent_on, category, sum(amount_vnd)::bigint AS spent, count(*) AS n FROM expense "
                        + "WHERE trip_id = :trip GROUP BY spent_on, category", new MapSqlParameterSource("trip", tripId),
                (rs, i) -> new ExpenseSummary.Part(rs.getObject("spent_on", LocalDate.class),
                        ExpenseCategory.parse(rs.getString("category")).orElseThrow(), rs.getLong("spent"),
                        rs.getLong("n")));
    }

    public void insert(Expense e) {
        named.update("INSERT INTO expense (id, trip_id, amount_vnd, category, description, spent_on, activity_id, "
                + "created_by, version, created_at, updated_at) VALUES (:id, :trip, :amount, :category, :description, "
                + ":date, :activity, :createdBy, :version, :now, :now)",
                content(e).addValue("createdBy", e.createdBy()).addValue("now", Timestamp.from(e.createdAt())));
    }

    /** Khoản do bài check-in tạo (TASK-220). */
    public void insertForCheckIn(Expense e, UUID checkInId) {
        insert(e);
        named.update("UPDATE expense SET check_in_id = :checkIn WHERE id = :id",
                new MapSqlParameterSource("id", e.id()).addValue("checkIn", checkInId));
    }

    public Optional<FromCheckIn> ofCheckIn(UUID checkInId) {
        return named.query("SELECT id, edited_by_hand FROM expense WHERE check_in_id = :checkIn",
                new MapSqlParameterSource("checkIn", checkInId), (rs, i) -> new FromCheckIn(
                        rs.getObject("id", UUID.class), rs.getBoolean("edited_by_hand"))).stream().findFirst();
    }

    /** Số tiền đổi theo bài check-in; tăng {@code version} để người đang sửa tay khoản này nhận xung đột. */
    public void updateAmount(UUID id, long amountVnd, Instant now) {
        named.update("UPDATE expense SET amount_vnd = :amount, version = version + 1, updated_at = :now WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("amount", amountVnd)
                        .addValue("now", Timestamp.from(now)));
    }

    public void deleteOfCheckIn(UUID checkInId) {
        named.update("DELETE FROM expense WHERE check_in_id = :checkIn",
                new MapSqlParameterSource("checkIn", checkInId));
    }

    /** @param editedByHand người dùng đã sửa ở Chi tiêu */
    public record FromCheckIn(UUID id, boolean editedByHand) {
    }

    /** Người dùng sửa ở Chi tiêu: ghi nội dung mới và {@code e.version()}. */
    public void update(Expense e, Instant now) {
        named.update("UPDATE expense SET amount_vnd = :amount, category = :category, description = :description, "
                + "spent_on = :date, activity_id = :activity, version = :version, updated_at = :now, edited_by_hand = true "
                + "WHERE trip_id = :trip AND id = :id", content(e).addValue("now", Timestamp.from(now)));
    }

    public boolean delete(UUID tripId, UUID id) {
        return named.update("DELETE FROM expense WHERE trip_id = :trip AND id = :id",
                new MapSqlParameterSource("trip", tripId).addValue("id", id)) > 0;
    }

    private static MapSqlParameterSource content(Expense e) {
        return new MapSqlParameterSource("id", e.id()).addValue("trip", e.tripId()).addValue("amount", e.amountVnd())
                .addValue("category", e.category().value()).addValue("description", e.description())
                .addValue("date", e.date()).addValue("activity", e.activityId(), Types.OTHER)
                .addValue("version", e.version());
    }

    private static MapSqlParameterSource params(UUID tripId, Filter f) {
        return new MapSqlParameterSource("trip", tripId).addValue("date", f.date(), Types.DATE)
                .addValue("category", f.category() == null ? null : f.category().value(), Types.VARCHAR)
                .addValue("activity", f.activityId(), Types.OTHER);
    }
}
