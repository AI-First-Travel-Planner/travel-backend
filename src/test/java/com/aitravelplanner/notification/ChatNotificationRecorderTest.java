package com.aitravelplanner.notification;

import com.aitravelplanner.chat.application.ChatEvents;
import com.aitravelplanner.chat.application.ChatNotificationQueries;
import com.aitravelplanner.chat.application.ChatNotificationQueries.MemberState;
import com.aitravelplanner.notification.application.ChatNotificationRecorder;
import com.aitravelplanner.notification.application.PushEnqueuer;
import com.aitravelplanner.notification.persistence.NotificationRepository;
import com.aitravelplanner.notification.persistence.NotificationRepository.ChatGroup;
import com.aitravelplanner.notification.persistence.PushOutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.aitravelplanner.notification.domain.NotificationType.CHAT_MESSAGE_RECEIVED;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** TASK-204 · {@code notification-api.md} v0.2 §1.3: gộp, tắt cuộc, đọc tới tin cuối. */
class ChatNotificationRecorderTest {

    private static final UUID CONVERSATION = UUID.randomUUID();
    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final Instant AT = Instant.parse("2026-12-31T03:00:00Z");

    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final PushOutboxRepository outbox = mock(PushOutboxRepository.class);
    private final PushEnqueuer push = mock(PushEnqueuer.class);
    private final ChatNotificationQueries chat = mock(ChatNotificationQueries.class);
    private final ChatNotificationRecorder recorder = new ChatNotificationRecorder(notifications, outbox, push, chat);

    @BeforeEach
    void setUp() {
        member(2, false);
        group(null);
    }

    private void member(long lastReadSeq, boolean muted) {
        when(chat.stateOf(CONVERSATION, B)).thenReturn(Optional.of(new MemberState(lastReadSeq, muted)));
    }

    private void group(ChatGroup group) {
        when(notifications.findChatGroup(any(), any(), anyLong(), any())).thenReturn(Optional.ofNullable(group));
    }

    private void messageFromA() {
        recorder.on(new ChatEvents.MessageCreated(CONVERSATION, UUID.randomUUID(), 5, A, B, AT));
    }

    @Test
    void firstMessage_newRow_pushed_trimmed() {
        messageFromA();
        InOrder order = inOrder(notifications, push);
        order.verify(notifications).lockRecipient(B);
        order.verify(notifications).findChatGroup(B, CONVERSATION, 2, AT.minus(Duration.ofMinutes(5)));
        order.verify(notifications).insertChat(any(), eq(B), eq(CONVERSATION), eq(A), eq(5L), eq(AT));
        order.verify(notifications).addActor(any(), eq(A), eq(AT));
        order.verify(push).enqueue(any(), eq(B), eq(CHAT_MESSAGE_RECEIVED), eq(AT));
        order.verify(notifications).trimChat(B, 200);
        verify(notifications, never()).trim(any(), anyInt());
    }

    @Test
    void groupedMessage_countsButPushesOnce() {
        UUID id = UUID.randomUUID();
        group(new ChatGroup(id, true));
        messageFromA();
        verify(notifications).addMessage(id, 5);
        verify(notifications).addActor(id, A, AT);
        verify(notifications, never()).insertChat(any(), any(), any(), any(), anyLong(), any());
        verifyNoInteractions(push);

        group(new ChatGroup(id, false));
        messageFromA();
        verify(push).enqueue(id, B, CHAT_MESSAGE_RECEIVED, AT);
    }

    @Test
    void muted_recordsWithoutPush() {
        member(0, true);
        messageFromA();
        verify(notifications).insertChat(any(), eq(B), any(), any(), anyLong(), any());
        verifyNoInteractions(push);
    }

    @Test
    void noAccess_recordsNothing() {
        when(chat.stateOf(CONVERSATION, B)).thenReturn(Optional.empty());
        messageFromA();
        verifyNoInteractions(notifications, push, outbox);
    }

    @Test
    void readAndMute_dropPendingPush() {
        recorder.on(new ChatEvents.ConversationRead(CONVERSATION, B, 7));
        verify(outbox).deleteForConversation(B, CONVERSATION, 7);
        recorder.on(new ChatEvents.ConversationMuted(CONVERSATION, B, false));
        verify(outbox, never()).deleteForConversation(B, CONVERSATION, Long.MAX_VALUE);
        recorder.on(new ChatEvents.ConversationMuted(CONVERSATION, B, true));
        verify(outbox).deleteForConversation(B, CONVERSATION, Long.MAX_VALUE);
        verifyNoInteractions(notifications, push);
    }
}
