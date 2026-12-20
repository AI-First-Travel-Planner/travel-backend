package com.aitravelplanner.notification.persistence;

import com.aitravelplanner.notification.domain.PushPermission;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code notification_device} ({@code V35}, TASK-069). Token nhạy cảm: không ghi log. */
@Repository
public class NotificationDeviceRepository {

    private final NamedParameterJdbcTemplate named;

    public NotificationDeviceRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    public Optional<UUID> ownerOf(UUID deviceId) {
        return named.queryForList("SELECT account_id FROM notification_device WHERE device_id = :id",
                new MapSqlParameterSource("id", deviceId), UUID.class).stream().findFirst();
    }

    /** Xoá máy khác đang giữ {@code token} (token chuyển sang máy này). */
    public int deleteOtherWithToken(String token, UUID deviceId) {
        return named.update("DELETE FROM notification_device WHERE md5(fcm_token) = md5(:token) "
                        + "AND fcm_token = :token AND device_id <> :id",
                new MapSqlParameterSource("token", token).addValue("id", deviceId));
    }

    public void upsert(UUID deviceId, UUID account, String token, PushPermission permission, String platform,
                       String appVersion, Instant now) {
        named.update("INSERT INTO notification_device (device_id, account_id, fcm_token, permission, platform, "
                        + "app_version, created_at, updated_at) VALUES (:id, :account, :token, :permission, :platform, "
                        + ":version, :now, :now) ON CONFLICT (device_id) DO UPDATE SET account_id = EXCLUDED.account_id, "
                        + "fcm_token = EXCLUDED.fcm_token, permission = EXCLUDED.permission, "
                        + "platform = EXCLUDED.platform, app_version = EXCLUDED.app_version, "
                        + "updated_at = EXCLUDED.updated_at",
                new MapSqlParameterSource("id", deviceId).addValue("account", account).addValue("token", token)
                        .addValue("permission", permission.value()).addValue("platform", platform)
                        .addValue("version", appVersion).addValue("now", Timestamp.from(now)));
    }

    public int delete(UUID deviceId, UUID account) {
        return named.update("DELETE FROM notification_device WHERE device_id = :id AND account_id = :account",
                new MapSqlParameterSource("id", deviceId).addValue("account", account));
    }

    public int deleteById(UUID deviceId) {
        return named.update("DELETE FROM notification_device WHERE device_id = :id",
                new MapSqlParameterSource("id", deviceId));
    }

    /** Máy {@code granted} của {@code account}. */
    public List<UUID> grantedDevices(UUID account) {
        return named.queryForList("SELECT device_id FROM notification_device WHERE account_id = :account "
                        + "AND permission = 'granted' ORDER BY device_id",
                new MapSqlParameterSource("account", account), UUID.class);
    }

    public int deleteIdleBefore(Instant cutoff) {
        return named.update("DELETE FROM notification_device WHERE updated_at < :cutoff",
                new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
    }
}
