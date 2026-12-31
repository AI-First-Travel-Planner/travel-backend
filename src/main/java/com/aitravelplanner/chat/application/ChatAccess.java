package com.aitravelplanner.chat.application;

import com.aitravelplanner.chat.persistence.ChatConversationRepository;
import com.aitravelplanner.chat.persistence.ChatConversationRepository.Row;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.application.CommunityChatQueries;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Một chỗ hỏi quyền vào cuộc: phải ở trong cuộc; cuộc hai người thì hai bên không chặn nhau (R-12.1). Nhóm của chuyến không
 * ẩn vì chặn, chỉ che từng tin ({@link ChatLens}).
 */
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
        Set<UUID> blocked = community.blockedEitherWay(me);
        return conversations.find(conversationId, me, blocked)
                .filter(c -> c.otherId() == null || !blocked.contains(c.otherId()));
    }

    /** Cách {@code me} thấy tin của {@code c}. */
    ChatLens lens(Row c, UUID me) {
        return c.isGroup() ? new ChatLens(me, c.joinedSeq(), community.blockedEitherWay(me)) : ChatLens.direct(me);
    }

    static UUID id(String raw, ErrorCode notFound) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(notFound);
        }
    }
}
