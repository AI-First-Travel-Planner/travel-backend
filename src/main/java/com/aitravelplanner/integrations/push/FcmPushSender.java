package com.aitravelplanner.integrations.push;

import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.AndroidNotification;
import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.Notification;
import com.google.firebase.messaging.SendResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Bản thật: FCM qua {@code firebase-admin} có sẵn ({@code FirebaseMessaging.sendEach}, ADR-E12 phương án A). Thông điệp
 * có {@code tag = notificationId} để lần gửi lặp thay dòng cũ trên máy (mục 5). Log chỉ mã lỗi, không log token.
 */
public class FcmPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(FcmPushSender.class);

    private final FirebaseMessaging messaging;

    public FcmPushSender(FirebaseMessaging messaging) {
        this.messaging = messaging;
    }

    @Override
    public List<PushResult> send(List<PushMessage> messages) {
        if (messages.isEmpty()) {
            return List.of();
        }
        List<Message> batch = messages.stream().map(FcmPushSender::toMessage).toList();
        BatchResponse response;
        try {
            response = messaging.sendEach(batch);
        } catch (FirebaseMessagingException e) {
            log.warn("fcm batch failed code={}", e.getMessagingErrorCode());
            return new ArrayList<>(Collections.nCopies(messages.size(), PushResult.RETRY));
        } catch (RuntimeException e) {
            log.warn("fcm batch failed error={}", e.getClass().getSimpleName());
            return new ArrayList<>(Collections.nCopies(messages.size(), PushResult.RETRY));
        }
        List<PushResult> out = new ArrayList<>(messages.size());
        for (SendResponse r : response.getResponses()) {
            out.add(r.isSuccessful() ? PushResult.SENT : classify(r.getException()));
        }
        return out;
    }

    static PushResult classify(FirebaseMessagingException e) {
        MessagingErrorCode code = e == null ? null : e.getMessagingErrorCode();
        if (code == null) {
            return PushResult.RETRY;
        }
        return switch (code) {
            case UNREGISTERED, SENDER_ID_MISMATCH -> PushResult.TOKEN_DEAD;
            case UNAVAILABLE, INTERNAL, QUOTA_EXCEEDED -> PushResult.RETRY;
            default -> {
                log.warn("fcm message dropped code={}", code);
                yield PushResult.DROP;
            }
        };
    }

    private static Message toMessage(PushMessage m) {
        String tag = m.notificationId().toString();
        return Message.builder()
                .setToken(m.token())
                .setNotification(Notification.builder().setTitle(m.text()).build())
                .setAndroidConfig(AndroidConfig.builder()
                        .setNotification(AndroidNotification.builder().setTag(tag).build())
                        .build())
                .putData("type", m.type())
                .putData("notificationId", tag)
                .build();
    }
}
