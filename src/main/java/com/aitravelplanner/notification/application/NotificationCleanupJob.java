package com.aitravelplanner.notification.application;

import com.aitravelplanner.notification.domain.NotificationRules;
import com.aitravelplanner.notification.persistence.NotificationDeviceRepository;
import com.aitravelplanner.notification.persistence.NotificationRepository;
import com.aitravelplanner.notification.persistence.PushOutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Mỗi giờ ({@code notification-api.md} §3.7; ADR-E02 Decision 1): xoá thông báo quá 90 ngày (TASK-068), máy 60 ngày không
 * {@code PUT}, dòng hàng chờ đẩy quá 24 giờ (TASK-069).
 */
@Component
@EnableScheduling
public class NotificationCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(NotificationCleanupJob.class);

    private final NotificationRepository notifications;
    private final NotificationDeviceRepository devices;
    private final PushOutboxRepository outbox;
    private final Clock clock;

    public NotificationCleanupJob(NotificationRepository notifications, NotificationDeviceRepository devices,
                                  PushOutboxRepository outbox, Clock clock) {
        this.notifications = notifications;
        this.devices = devices;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.notification.cleanup-cron:0 47 * * * *}")
    public int deleteExpired() {
        int deleted = notifications.deleteCreatedBefore(clock.instant().minus(NotificationRules.RETENTION));
        int idle = devices.deleteIdleBefore(clock.instant().minus(NotificationRules.DEVICE_IDLE));
        int stale = outbox.deleteCreatedBefore(clock.instant().minus(NotificationRules.OUTBOX_MAX_AGE));
        if (deleted + idle + stale > 0) {
            log.info("Notification cleanup: {} notifications, {} idle devices, {} stale pushes", deleted, idle, stale);
        }
        return deleted;
    }
}
