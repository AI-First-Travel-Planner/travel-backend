package com.aitravelplanner.chat.application;

import com.aitravelplanner.chat.persistence.ChatConversationRepository;
import com.aitravelplanner.chat.persistence.ChatConversationRepository.Row;
import com.aitravelplanner.community.application.CommunityChatQueries;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Điều module {@code notification} cần biết về cuộc trò chuyện (TASK-204, TASK-214), để không đọc bảng của {@code chat}. */
@Component
public class ChatNotificationQueries {

    private final ChatAccess access;
    private final ChatConversationRepository conversations;
    private final CommunityChatQueries community;

    public ChatNotificationQueries(ChatAccess access, ChatConversationRepository conversations,
                                   CommunityChatQueries community) {
        this.access = access;
        this.conversations = conversations;
        this.community = community;
    }

    public record MemberState(long lastReadSeq, boolean isMuted) {
    }

    /** Mốc đọc và tắt thông báo của {@code account}; không còn quyền xem cuộc ⇒ rỗng. */
    public Optional<MemberState> stateOf(UUID conversationId, UUID account) {
        return access.find(conversationId, account).map(c -> new MemberState(c.lastReadSeq(), c.isMuted()));
    }

    /** Cuộc {@code account} mở được: nhóm đang ở trong, hoặc còn quyền xem và người kia chưa xoá tài khoản. */
    public Set<UUID> openable(Collection<UUID> conversationIds, UUID account) {
        if (conversationIds.isEmpty()) {
            return Set.of();
        }
        Set<UUID> blocked = community.blockedEitherWay(account);
        return conversations.findAll(conversationIds, account, blocked).stream()
                .filter(c -> c.isGroup() || c.otherId() != null && !blocked.contains(c.otherId())).map(Row::id)
                .collect(Collectors.toSet());
    }
}
