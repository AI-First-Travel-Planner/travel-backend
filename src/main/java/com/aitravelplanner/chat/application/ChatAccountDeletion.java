package com.aitravelplanner.chat.application;

import com.aitravelplanner.account.application.AccountDeletionParticipant;
import com.aitravelplanner.chat.persistence.ChatConversationRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Cuộc còn cho người kia (khoá ngoại bỏ người đã xoá); cả hai đã đi thì xoá cuộc (TASK-193 FR-T193-7). */
@Component
public class ChatAccountDeletion implements AccountDeletionParticipant {

    private final ChatConversationRepository conversations;

    public ChatAccountDeletion(ChatConversationRepository conversations) {
        this.conversations = conversations;
    }

    @Override
    public void beforeAccountRowDeleted(UUID accountId) {
        conversations.deleteWhereOnly(accountId);
    }
}
