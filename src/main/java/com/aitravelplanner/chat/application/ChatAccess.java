package com.aitravelplanner.chat.application;

import com.aitravelplanner.chat.persistence.ChatConversationRepository;
import com.aitravelplanner.chat.persistence.ChatConversationRepository.Row;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.application.CommunityChatQueries;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/** Một chỗ hỏi quyền vào cuộc: phải ở trong cuộc và hai bên không chặn nhau (R-12.1). */
@Component
public class ChatAccess {

    private final ChatConversationRepository conversations;
    private final CommunityChatQueries community;

    public ChatAccess(ChatConversationRepository conversations, CommunityChatQueries community) {
        this.conversations = conversations;
        this.community = community;
    }

    /** Không có, không ở trong cuộc, đã chặn nhau ⇒ cùng một {@code 404}. */
    public Row require(String rawConversationId, UUID me) {
        return require(id(rawConversationId, ErrorCode.CHAT_CONVERSATION_NOT_FOUND), me);
    }

    Row require(UUID conversationId, UUID me) {
        return find(conversationId, me)
                .orElseThrow(() -> new ApiException(ErrorCode.CHAT_CONVERSATION_NOT_FOUND));
    }

    /** Như {@link #require}, không có quyền ⇒ rỗng. */
    Optional<Row> find(UUID conversationId, UUID me) {
        return conversations.find(conversationId, me)
                .filter(c -> c.otherId() == null || !community.blockedEitherWay(me).contains(c.otherId()));
    }

    static UUID id(String raw, ErrorCode notFound) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(notFound);
        }
    }
}
