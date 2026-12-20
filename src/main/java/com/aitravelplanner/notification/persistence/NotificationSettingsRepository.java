package com.aitravelplanner.notification.persistence;

import com.aitravelplanner.notification.domain.NotificationSettings;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code notification_settings} ({@code V34}, TASK-068). */
@Repository
public class NotificationSettingsRepository {

    private final NamedParameterJdbcTemplate named;

    public NotificationSettingsRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    public Optional<NotificationSettings> find(UUID account) {
        return named.query("SELECT trip_changes, community FROM notification_settings WHERE account_id = :account",
                new MapSqlParameterSource("account", account),
                (rs, i) -> new NotificationSettings(rs.getBoolean("trip_changes"), rs.getBoolean("community")))
                .stream().findFirst();
    }

    public void save(UUID account, NotificationSettings s, Instant now) {
        named.update("INSERT INTO notification_settings (account_id, trip_changes, community, updated_at) "
                        + "VALUES (:account, :trip, :community, :at) ON CONFLICT (account_id) DO UPDATE SET "
                        + "trip_changes = EXCLUDED.trip_changes, community = EXCLUDED.community, "
                        + "updated_at = EXCLUDED.updated_at",
                new MapSqlParameterSource("account", account).addValue("trip", s.tripChanges())
                        .addValue("community", s.community()).addValue("at", Timestamp.from(now)));
    }
}
