package com.aitravelplanner.notification.persistence;

import com.aitravelplanner.notification.domain.NotificationSettings;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code notification_settings} ({@code V34}, {@code V55}, TASK-068, TASK-203). */
@Repository
public class NotificationSettingsRepository {

    private final NamedParameterJdbcTemplate named;

    public NotificationSettingsRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    public Optional<NotificationSettings> find(UUID account) {
        return named.query("SELECT trip_changes, community, messages FROM notification_settings WHERE account_id = :account",
                new MapSqlParameterSource("account", account),
                (rs, i) -> new NotificationSettings(rs.getBoolean("trip_changes"), rs.getBoolean("community"),
                        rs.getBoolean("messages")))
                .stream().findFirst();
    }

    public void save(UUID account, NotificationSettings s, Instant now) {
        named.update("INSERT INTO notification_settings (account_id, trip_changes, community, messages, updated_at) "
                        + "VALUES (:account, :trip, :community, :messages, :at) ON CONFLICT (account_id) DO UPDATE SET "
                        + "trip_changes = EXCLUDED.trip_changes, community = EXCLUDED.community, messages = EXCLUDED.messages, "
                        + "updated_at = EXCLUDED.updated_at",
                new MapSqlParameterSource("account", account).addValue("trip", s.tripChanges())
                        .addValue("community", s.community()).addValue("messages", s.messages())
                        .addValue("at", Timestamp.from(now)));
    }
}
