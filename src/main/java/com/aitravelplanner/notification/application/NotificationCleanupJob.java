package com.aitravelplanner.notification.application;

import com.aitravelplanner.notification.domain.NotificationRules;
import com.aitravelplanner.notification.persistence.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/** Xoá thông báo quá 90 ngày mỗi giờ ({@code notification-api.md} §3.7, TASK-068; ADR-E02 Decision 1). */
@Component
@EnableScheduling
public class NotificationCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(NotificationCleanupJob.class);

    private final NotificationRepository notifications;
    private final Clock clock;

    public NotificationCleanupJob(NotificationRepository notifications, Clock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.notification.cleanup-cron:0 47 * * * *}")
    public int deleteExpired() {
        int deleted = notifications.deleteCreatedBefore(clock.instant().minus(NotificationRules.RETENTION));
        if (deleted > 0) {
            log.info("Deleted {} expired notifications", deleted);
        }
        return deleted;
    }
}
