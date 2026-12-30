package com.aitravelplanner.notification.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.notification.domain.NotificationSettings;
import com.aitravelplanner.notification.domain.NotificationType;
import com.aitravelplanner.notification.persistence.NotificationSettingsRepository;
import com.aitravelplanner.notification.persistence.PushOutboxRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

/**
 * Công tắc đẩy ({@code notification-api.md} §2.6, TASK-068). Tắt {@code messages} thì bỏ đẩy tin nhắn đang chờ
 * (TASK-203); loại khác được kiểm lại lúc gửi.
 */
@Service
public class NotificationSettingsService {

    private final NotificationSettingsRepository settings;
    private final PushOutboxRepository outbox;
    private final TransactionTemplate tx;
    private final Clock clock;

    public NotificationSettingsService(NotificationSettingsRepository settings, PushOutboxRepository outbox,
                                       TransactionTemplate tx, Clock clock) {
        this.settings = settings;
        this.outbox = outbox;
        this.tx = tx;
        this.clock = clock;
    }

    public NotificationSettings get(AccountRef caller) {
        return tx.execute(s -> settings.find(caller.id()).orElse(NotificationSettings.DEFAULTS));
    }

    /** {@code null} ⇒ giữ nguyên công tắc đó. */
    public NotificationSettings patch(AccountRef caller, Boolean tripChanges, Boolean community, Boolean messages) {
        return tx.execute(s -> {
            NotificationSettings current = settings.find(caller.id()).orElse(NotificationSettings.DEFAULTS);
            NotificationSettings next = new NotificationSettings(
                    tripChanges == null ? current.tripChanges() : tripChanges,
                    community == null ? current.community() : community,
                    messages == null ? current.messages() : messages);
            settings.save(caller.id(), next, clock.instant().truncatedTo(ChronoUnit.MILLIS));
            if (current.messages() && !next.messages()) {
                outbox.deleteForType(caller.id(), NotificationType.CHAT_MESSAGE_RECEIVED);
            }
            return next;
        });
    }
}
