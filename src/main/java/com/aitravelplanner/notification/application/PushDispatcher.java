package com.aitravelplanner.notification.application;

import com.aitravelplanner.chat.application.ChatNotificationQueries;
import com.aitravelplanner.community.application.CommunityNotificationQueries;
import com.aitravelplanner.integrations.push.PushMessage;
import com.aitravelplanner.integrations.push.PushResult;
import com.aitravelplanner.integrations.push.PushSender;
import com.aitravelplanner.notification.domain.NotificationRules;
import com.aitravelplanner.notification.domain.NotificationSettings;
import com.aitravelplanner.notification.domain.NotificationTexts;
import com.aitravelplanner.notification.domain.PushPermission;
import com.aitravelplanner.notification.persistence.NotificationDeviceRepository;
import com.aitravelplanner.notification.persistence.NotificationRepository;
import com.aitravelplanner.notification.persistence.NotificationSettingsRepository;
import com.aitravelplanner.notification.persistence.PushOutboxRepository;
import com.aitravelplanner.notification.persistence.PushOutboxRepository.Claimed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Bộ gửi đẩy (ADR-E12 mục 3–6, TASK-069): mỗi 5 giây nhận tối đa 100 dòng đến hạn bằng hạn giữ 60 giây, kiểm lại (công
 * tắc, quyền máy, chủ máy, chưa đọc, chặn), gọi {@link PushSender} ngoài giao dịch, rồi ghi kết quả. Log chỉ id, số đếm.
 */
@Component
@EnableScheduling
public class PushDispatcher {

    static final int BATCH = 100;
    private static final Logger log = LoggerFactory.getLogger(PushDispatcher.class);

    private final PushOutboxRepository outbox;
    private final NotificationRepository notifications;
    private final NotificationSettingsRepository settings;
    private final NotificationDeviceRepository devices;
    private final CommunityNotificationQueries community;
    private final ChatNotificationQueries chat;
    private final PushSender sender;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PushDispatcher(PushOutboxRepository outbox, NotificationRepository notifications,
                          NotificationSettingsRepository settings, NotificationDeviceRepository devices,
                          CommunityNotificationQueries community, ChatNotificationQueries chat,
                          PushSender sender, TransactionTemplate tx, Clock clock) {
        this.outbox = outbox;
        this.notifications = notifications;
        this.settings = settings;
        this.devices = devices;
        this.community = community;
        this.chat = chat;
        this.sender = sender;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.notification.push-dispatch-delay-ms:5000}")
    public void scheduled() {
        try {
            dispatch();
        } catch (RuntimeException e) {
            log.warn("push dispatch failed error={}", e.getClass().getSimpleName());
        }
    }

    /** Một vòng gửi. @return số thông điệp đã giao cho {@link PushSender}. */
    public int dispatch() {
        Instant now = clock.instant();
        List<Claimed> claimed = Objects.requireNonNull(
                tx.execute(s -> outbox.claim(now, now.plus(NotificationRules.PUSH_LEASE), BATCH)));
        if (claimed.isEmpty()) {
            return 0;
        }
        List<Claimed> toSend = new ArrayList<>();
        for (Claimed c : claimed) {
            if (stillWanted(c, now)) {
                toSend.add(c);
            } else {
                tx.executeWithoutResult(s -> outbox.delete(c.id()));
            }
        }
        if (toSend.isEmpty()) {
            return 0;
        }
        List<PushResult> results = sender.send(toSend.stream()
                .map(c -> new PushMessage(c.token(), NotificationTexts.lockScreen(c.type(), c.aboutCheckIn()),
                        c.type().value(), c.notificationId()))
                .toList());
        Instant done = clock.instant();
        int dead = 0;
        int retry = 0;
        for (int i = 0; i < toSend.size(); i++) {
            Claimed c = toSend.get(i);
            PushResult r = i < results.size() ? results.get(i) : PushResult.RETRY;
            switch (r) {
                case SENT, DROP -> tx.executeWithoutResult(s -> outbox.delete(c.id()));
                case TOKEN_DEAD -> {
                    dead++;
                    tx.executeWithoutResult(s -> devices.deleteById(c.deviceId()));
                }
                case RETRY -> {
                    retry++;
                    int attempts = c.attempts() + 1;
                    Duration delay = NotificationRules.retryDelay(attempts);
                    Instant next = delay == null ? null : done.plus(delay);
                    if (next == null || next.isAfter(c.createdAt().plus(NotificationRules.PUSH_GIVE_UP))) {
                        tx.executeWithoutResult(s -> outbox.delete(c.id()));
                    } else {
                        tx.executeWithoutResult(s -> outbox.reschedule(c.id(), attempts, next));
                    }
                }
            }
        }
        log.info("push dispatched sent={} retry={} deadTokens={}", toSend.size() - retry - dead, retry, dead);
        return toSend.size();
    }

    /** ADR-E12 mục 6 và §3.6: kiểm lại lúc gửi; quá 1 giờ ⇒ bỏ. */
    private boolean stillWanted(Claimed c, Instant now) {
        if (c.createdAt().plus(NotificationRules.PUSH_GIVE_UP).isBefore(now)) {
            return false;
        }
        if (!c.recipientId().equals(c.deviceAccountId())
                || PushPermission.fromValue(c.permission()) != PushPermission.GRANTED) {
            return false;
        }
        NotificationSettings s = Objects.requireNonNull(tx.execute(t ->
                settings.find(c.recipientId()).orElse(NotificationSettings.DEFAULTS)));
        if (!PushEnqueuer.allows(s, c.type())) {
            return false;
        }
        Set<java.util.UUID> hidden = community.blockedEitherWay(c.recipientId());
        return Boolean.TRUE.equals(tx.execute(t -> notifications
                .findVisible(c.recipientId(), c.notificationId(), hidden, now.minus(NotificationRules.RETENTION))
                .map(n -> n.readAt() == null && (n.conversationId() == null || chatWanted(n))).orElse(false)));
    }

    /** Tin nhắn: cuộc chưa tắt thông báo, còn quyền xem, chưa đọc tới tin cuối của nhóm (TASK-204). */
    private boolean chatWanted(NotificationRepository.Row n) {
        return chat.stateOf(n.conversationId(), n.recipientId())
                .filter(m -> !m.isMuted() && m.lastReadSeq() < n.lastMessageSeq()).isPresent();
    }
}
