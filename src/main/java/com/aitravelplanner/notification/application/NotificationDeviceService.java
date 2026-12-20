package com.aitravelplanner.notification.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.notification.domain.PushPermission;
import com.aitravelplanner.notification.persistence.NotificationDeviceRepository;
import com.aitravelplanner.notification.persistence.PushOutboxRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Máy nhận đẩy ({@code notification-api.md} §2.5, TASK-069). Một máy thuộc một tài khoản: {@code deviceId} hoặc token
 * đang gắn tài khoản khác ⇒ chuyển sang người gọi, bỏ đẩy đang chờ của tài khoản cũ tới máy này. Log chỉ id.
 */
@Service
public class NotificationDeviceService {

    private final NotificationDeviceRepository devices;
    private final PushOutboxRepository outbox;
    private final TransactionTemplate tx;
    private final Clock clock;

    public NotificationDeviceService(NotificationDeviceRepository devices, PushOutboxRepository outbox,
                                     TransactionTemplate tx, Clock clock) {
        this.devices = devices;
        this.outbox = outbox;
        this.tx = tx;
        this.clock = clock;
    }

    public Instant register(AccountRef caller, UUID deviceId, String token, PushPermission permission,
                            String platform, String appVersion) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        tx.executeWithoutResult(s -> {
            UUID owner = devices.ownerOf(deviceId).orElse(null);
            if (owner != null && !owner.equals(caller.id())) {
                outbox.deleteForDevice(deviceId);
            }
            devices.deleteOtherWithToken(token, deviceId);
            devices.upsert(deviceId, caller.id(), token, permission, platform, appVersion, now);
        });
        return now;
    }

    /** Không có hoặc của người khác ⇒ {@code 404 NOTIFICATION_DEVICE_NOT_FOUND}. */
    public void unregister(AccountRef caller, UUID deviceId) {
        Integer n = tx.execute(s -> devices.delete(deviceId, caller.id()));
        if (n == null || n == 0) {
            throw new ApiException(ErrorCode.NOTIFICATION_DEVICE_NOT_FOUND);
        }
    }
}
