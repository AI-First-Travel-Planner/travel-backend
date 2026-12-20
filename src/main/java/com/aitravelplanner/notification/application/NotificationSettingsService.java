package com.aitravelplanner.notification.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.notification.domain.NotificationSettings;
import com.aitravelplanner.notification.persistence.NotificationSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

/** Công tắc đẩy ({@code notification-api.md} §2.6, TASK-068). Chưa có đẩy FCM: lưu để bản gửi đẩy đọc. */
@Service
public class NotificationSettingsService {

    private final NotificationSettingsRepository settings;
    private final TransactionTemplate tx;
    private final Clock clock;

    public NotificationSettingsService(NotificationSettingsRepository settings, TransactionTemplate tx, Clock clock) {
        this.settings = settings;
        this.tx = tx;
        this.clock = clock;
    }

    public NotificationSettings get(AccountRef caller) {
        return tx.execute(s -> settings.find(caller.id()).orElse(NotificationSettings.DEFAULTS));
    }

    /** {@code null} ⇒ giữ nguyên công tắc đó. */
    public NotificationSettings patch(AccountRef caller, Boolean tripChanges, Boolean community) {
        return tx.execute(s -> {
            NotificationSettings current = settings.find(caller.id()).orElse(NotificationSettings.DEFAULTS);
            NotificationSettings next = new NotificationSettings(
                    tripChanges == null ? current.tripChanges() : tripChanges,
                    community == null ? current.community() : community);
            settings.save(caller.id(), next, clock.instant().truncatedTo(ChronoUnit.MILLIS));
            return next;
        });
    }
}
