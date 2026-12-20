package com.aitravelplanner.integrations.push;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Bản giả ({@code INTEGRATION_PUSH=mock}, {@code notification-api.md} §5): không gọi FCM, ghi thông điệp đã gửi vào bộ
 * nhớ để kiểm thử. Token {@code mock-unregistered} ⇒ {@code TOKEN_DEAD}; {@code mock-unavailable} ⇒ {@code RETRY};
 * {@code mock-invalid} ⇒ {@code DROP}.
 */
public class MockPushSender implements PushSender {

    public static final String TOKEN_UNREGISTERED = "mock-unregistered";
    public static final String TOKEN_UNAVAILABLE = "mock-unavailable";
    public static final String TOKEN_INVALID = "mock-invalid";

    private final List<PushMessage> sent = new CopyOnWriteArrayList<>();

    @Override
    public List<PushResult> send(List<PushMessage> messages) {
        List<PushResult> out = new ArrayList<>(messages.size());
        for (PushMessage m : messages) {
            PushResult r = switch (m.token()) {
                case TOKEN_UNREGISTERED -> PushResult.TOKEN_DEAD;
                case TOKEN_UNAVAILABLE -> PushResult.RETRY;
                case TOKEN_INVALID -> PushResult.DROP;
                default -> PushResult.SENT;
            };
            if (r == PushResult.SENT) {
                sent.add(m);
            }
            out.add(r);
        }
        return out;
    }

    /** Thông điệp đã "gửi" thành công. */
    public List<PushMessage> sent() {
        return List.copyOf(sent);
    }

    public void clear() {
        sent.clear();
    }
}
