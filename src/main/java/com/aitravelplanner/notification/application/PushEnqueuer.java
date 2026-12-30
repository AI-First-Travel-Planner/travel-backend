package com.aitravelplanner.notification.application;

import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.notification.domain.NotificationRules;
import com.aitravelplanner.notification.domain.NotificationSettings;
import com.aitravelplanner.notification.domain.NotificationType;
import com.aitravelplanner.notification.persistence.NotificationDeviceRepository;
import com.aitravelplanner.notification.persistence.NotificationRepository;
import com.aitravelplanner.notification.persistence.NotificationSettingsRepository;
import com.aitravelplanner.notification.persistence.PushOutboxRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Xếp đẩy cho thông báo vừa tạo (TASK-069, ADR-E12 mục 2): cùng giao dịch ghi hộp, mỗi máy {@code granted} một dòng
 * {@code push_outbox}. Công tắc nhóm tắt, không có máy, hoặc đã 60 lần trong giờ ⇒ chỉ ghi hộp. Gọi khi đang giữ khoá
 * người nhận.
 */
@Component
public class PushEnqueuer {

    private final NotificationRepository notifications;
    private final NotificationSettingsRepository settings;
    private final NotificationDeviceRepository devices;
    private final PushOutboxRepository outbox;

    public PushEnqueuer(NotificationRepository notifications, NotificationSettingsRepository settings,
                        NotificationDeviceRepository devices, PushOutboxRepository outbox) {
        this.notifications = notifications;
        this.settings = settings;
        this.devices = devices;
        this.outbox = outbox;
    }

    public void enqueue(UUID notificationId, UUID recipient, NotificationType type, Instant at) {
        if (!allows(settings.find(recipient).orElse(NotificationSettings.DEFAULTS), type)) {
            return;
        }
        List<UUID> targets = devices.grantedDevices(recipient);
        if (targets.isEmpty()) {
            return;
        }
        if (notifications.countPushedSince(recipient, type, at.minus(java.time.Duration.ofHours(1)))
                >= NotificationRules.MAX_PUSH_PER_HOUR) {
            return;
        }
        for (UUID device : targets) {
            outbox.insert(UuidV7.next(), notificationId, device, at);
        }
        notifications.markPushed(notificationId, at);
    }

    /** Công tắc theo nhóm (§3.4): chỉ điều khiển đẩy. */
    static boolean allows(NotificationSettings s, NotificationType type) {
        return switch (type.group()) {
            case TRIP_CHANGES -> s.tripChanges();
            case COMMUNITY -> s.community();
            case MESSAGES -> s.messages();
        };
    }
}
