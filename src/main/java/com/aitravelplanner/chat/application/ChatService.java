package com.aitravelplanner.chat.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.chat.application.ChatSender.Draft;
import com.aitravelplanner.chat.domain.ChatMessage;
import com.aitravelplanner.chat.domain.Conversation;
import com.aitravelplanner.chat.persistence.ChatConversationRepository;
import com.aitravelplanner.chat.persistence.ChatConversationRepository.Locked;
import com.aitravelplanner.chat.persistence.ChatConversationRepository.Opened;
import com.aitravelplanner.chat.persistence.ChatMessageRepository;
import com.aitravelplanner.chat.persistence.ChatMessageRepository.Hearts;
import com.aitravelplanner.chat.persistence.ChatMessageRepository.Row;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.community.application.CommunityChatQueries;
import com.aitravelplanner.media.application.MediaService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Nhắn riêng hai người và nhóm của chuyến ({@code chat-api.md} v0.3 §2.1, §2.2, §2.4 → §2.9, TASK-193, TASK-214). Mọi lần ghi tin khoá dòng cuộc
 * rồi mới cấp {@code seq}, {@code syncSeq}: người đọc đọc số của cuộc trước, đọc tin sau nên không sót. Log chỉ id.
 */
@Service
public class ChatService {

    static final int MAX_CHANGES = 200;

    private final ChatConversationRepository conversations;
    private final ChatMessageRepository messages;
    private final ChatAccess access;
    private final ChatViews views;
    private final ChatSender sender;
    private final CommunityChatQueries community;
    private final MediaService media;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public ChatService(ChatConversationRepository conversations, ChatMessageRepository messages, ChatAccess access,
                       ChatViews views, ChatSender sender, CommunityChatQueries community, MediaService media,
                       TransactionTemplate tx, Clock clock, ApplicationEventPublisher events) {
        this.conversations = conversations;
        this.messages = messages;
        this.access = access;
        this.views = views;
        this.sender = sender;
        this.community = community;
        this.media = media;
        this.tx = tx;
        this.clock = clock;
        this.events = events;
    }

    public record OpenResult(Conversation conversation, boolean created) {
    }

    public OpenResult open(AccountRef me, JsonNode accountId) {
        ChatInput in = new ChatInput(ErrorCode.COMMON_VALIDATION_FAILED);
        UUID other = in.requiredId("accountId", accountId);
        in.rejectIfAny();
        if (other.equals(me.id())) {
            throw new ApiException(ErrorCode.CHAT_SELF_TARGET);
        }
        return tx.execute(s -> {
            if (!community.reachable(me.id(), List.of(other)).contains(other)) {
                throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
            }
            Instant now = now();
            Opened opened = conversations.openPair(me.id(), other, now, UuidV7.next());
            conversations.markOpened(opened.id(), me.id(), now);
            return new OpenResult(views.conversation(access.require(opened.id(), me.id()), me.id()),
                    opened.created());
        });
    }

    public ConversationPage list(AccountRef me, boolean unreadOnly, int limit, int offset) {
        return tx.execute(s -> {
            ChatConversationRepository.Page page = conversations.page(me.id(), community.blockedEitherWay(me.id()),
                    unreadOnly, limit, offset);
            return new ConversationPage(views.conversations(page.items(), me.id()), limit, offset, page.total());
        });
    }

    /** §2.4: {@code before}, {@code since} {@code null} ⇒ tin mới nhất. */
    public History history(AccountRef me, String conversationId, Long before, Long since, int limit) {
        if (before != null && since != null) {
            throw ChatInput.queryError("since");
        }
        return tx.execute(s -> {
            ChatConversationRepository.Row c = access.require(conversationId, me.id());
            List<Row> rows;
            boolean hasMore = false;
            if (since != null) {
                rows = messages.changedSince(c.id(), c.joinedSeq(), since, MAX_CHANGES + 1);
                if (since > c.lastSyncSeq() || rows.size() > MAX_CHANGES) {
                    throw new ApiException(ErrorCode.CHAT_SYNC_TOO_OLD);
                }
            } else {
                rows = messages.before(c.id(), c.joinedSeq(), before == null ? Long.MAX_VALUE : before, limit + 1);
                hasMore = rows.size() > limit;
                rows = rows.subList(0, Math.min(limit, rows.size()));
            }
            List<Row> ordered = rows.stream().sorted(Comparator.comparingLong(Row::seq)).toList();
            return new History(views.messages(ordered, access.lens(c, me.id())), c.lastSyncSeq(), hasMore);
        });
    }

    /** Trường của body gửi tin, chưa kiểm. */
    public record SendFields(JsonNode clientMessageId, JsonNode text, JsonNode mediaId, JsonNode placeId,
                             JsonNode postId, JsonNode replyToMessageId) {

        @Override
        public String toString() {
            return "SendFields[]";
        }
    }

    /** Gọi trong giao dịch của {@code Idempotency-Key}. */
    public ChatMessage send(AccountRef me, String conversationId, SendFields f) {
        ChatInput in = new ChatInput(ErrorCode.CHAT_MESSAGE_INVALID);
        UUID clientId = in.requiredId("clientMessageId", f.clientMessageId());
        Map<String, JsonNode> attachments = new LinkedHashMap<>();
        attachments.put("mediaId", f.mediaId());
        attachments.put("placeId", f.placeId());
        attachments.put("postId", f.postId());
        in.atMostOne(attachments);
        Draft draft = new Draft(in.text(f.text(), ChatInput.MAX_TEXT), in.optionalId("mediaId", f.mediaId()),
                in.optionalId("placeId", f.placeId()), in.optionalId("postId", f.postId()),
                in.optionalId("replyToMessageId", f.replyToMessageId()));
        if (!in.hasErrors() && draft.text() == null && draft.mediaId() == null && draft.placeId() == null
                && draft.postId() == null) {
            in.invalid("text");
        }
        in.rejectIfAny();
        return tx.execute(s -> {
            ChatConversationRepository.Row seen = access.require(conversationId, me.id());
            UUID id = seen.id();
            ChatLens lens = access.lens(seen, me.id());
            messages.lockSender(me.id());
            Optional<Row> sent = messages.findByClientId(id, me.id(), clientId);
            if (sent.isPresent()) {
                return views.message(sent.get(), lens);
            }
            // Đọc lại sau khi có khoá người gửi: người kia có thể vừa xoá tài khoản.
            UUID other = access.require(id, me.id()).otherId();
            List<UUID> others = seen.isGroup() ? conversations.membersOf(List.of(id)).getOrDefault(id, List.of())
                    .stream().filter(a -> !a.equals(me.id())).toList() : other == null ? List.of() : List.of(other);
            // Giữ tài khoản người nhận trước khi khoá cuộc, cùng thứ tự với xoá tài khoản: ghi thông báo cho họ (TASK-204)
            // không khoá chết.
            Set<UUID> reachable = community.reachable(me.id(), others);
            if (!seen.isGroup() && reachable.isEmpty()) {
                access.require(id, me.id());
                throw new ApiException(ErrorCode.CHAT_RECIPIENT_UNAVAILABLE);
            }
            sender.requireRoom(me.id(), 1, now());
            if (draft.replyToId() != null
                    && messages.find(id, draft.replyToId(), lens.after()).filter(r -> !lens.hides(r)).isEmpty()) {
                throw new ApiException(ErrorCode.CHAT_REPLY_NOT_FOUND);
            }
            ChatSender.SentPlace place = sender.prepare(me.id(), draft, seen.tripId());
            Locked c = lock(id, me.id());
            if (c.tripId() == null && c.others().isEmpty()) {
                throw new ApiException(ErrorCode.CHAT_RECIPIENT_UNAVAILABLE);
            }
            // Gửi trong cuộc là đang đọc cuộc đó.
            boolean caughtUp = conversations.markRead(id, me.id(), c.lastSeq()).isPresent();
            Row written = sender.write(c, me.id(), clientId, draft, place, now());
            conversations.markRead(id, me.id(), written.seq());
            events.publishEvent(ChatSender.created(c, written, reachable));
            if (caughtUp) {
                events.publishEvent(new ChatEvents.ConversationRead(id, me.id(), written.seq()));
            }
            return views.message(written, lens);
        });
    }

    /** Tin đã gửi theo trạng thái hiện tại, cho kết quả {@code Idempotency-Key} phát lại. Đã ra khỏi nhóm ⇒ {@code 404}. */
    public ChatMessage replay(UUID conversationId, UUID messageId, UUID senderId) {
        return tx.execute(s -> messages.find(conversationId, messageId, 0)
                .map(r -> views.message(r, conversations.find(conversationId, senderId, List.of())
                        .map(c -> access.lens(c, senderId))
                        .orElseThrow(() -> new ApiException(ErrorCode.CHAT_CONVERSATION_NOT_FOUND))))
                .orElseThrow(() -> new ApiException(ErrorCode.CHAT_MESSAGE_NOT_FOUND)));
    }

    public ChatMessage recall(AccountRef me, String conversationId, String messageId) {
        return tx.execute(s -> {
            ChatConversationRepository.Row seen = access.require(conversationId, me.id());
            Locked c = lock(seen.id(), me.id());
            Row m = message(c, messageId);
            if (!me.id().equals(m.senderId())) {
                throw new ApiException(ErrorCode.CHAT_NOT_MESSAGE_AUTHOR);
            }
            if (!m.recalled()) {
                Instant now = now();
                messages.recall(m.id(), c.lastSyncSeq() + 1, now);
                conversations.saveSyncSeq(c.id(), c.lastSyncSeq() + 1);
                if (m.mediaId() != null) {
                    media.release(m.mediaId(), now);
                }
                events.publishEvent(updated(c, me.id(), m.id()));
            }
            return views.message(message(c, messageId), access.lens(seen, me.id()));
        });
    }

    public Hearts setHeart(AccountRef me, String conversationId, String messageId, boolean on) {
        return tx.execute(s -> {
            ChatConversationRepository.Row seen = access.require(conversationId, me.id());
            Locked c = lock(seen.id(), me.id());
            Row m = message(c, messageId);
            if (access.lens(seen, me.id()).hides(m)) {
                throw new ApiException(ErrorCode.CHAT_MESSAGE_NOT_FOUND);
            }
            if (on && m.recalled()) {
                throw new ApiException(ErrorCode.CHAT_MESSAGE_RECALLED);
            }
            if (messages.setHeart(m.id(), me.id(), on)) {
                messages.saveSyncSeq(m.id(), c.lastSyncSeq() + 1);
                conversations.saveSyncSeq(c.id(), c.lastSyncSeq() + 1);
                events.publishEvent(updated(c, me.id(), m.id()));
            }
            return messages.heartsOf(List.of(m.id()), me.id()).getOrDefault(m.id(), Hearts.NONE);
        });
    }

    /** @return số tin còn chưa đọc */
    public int markRead(AccountRef me, String conversationId, JsonNode upToSeq) {
        ChatInput in = new ChatInput(ErrorCode.COMMON_VALIDATION_FAILED);
        long upTo = in.nonNegative("upToSeq", upToSeq);
        in.rejectIfAny();
        return tx.execute(s -> {
            // Khoá cuộc để đọc và gửi cùng lúc có thứ tự: thông báo của tin mới không sót, không thừa (TASK-204).
            UUID id = lock(access.require(conversationId, me.id()).id(), me.id()).id();
            conversations.markRead(id, me.id(), upTo).ifPresent(seq ->
                    events.publishEvent(new ChatEvents.ConversationRead(id, me.id(), seq)));
            return access.require(id, me.id()).unread();
        });
    }

    public boolean setMuted(AccountRef me, String conversationId, JsonNode isMuted) {
        ChatInput in = new ChatInput(ErrorCode.COMMON_VALIDATION_FAILED);
        boolean muted = in.bool("isMuted", isMuted);
        in.rejectIfAny();
        tx.executeWithoutResult(s -> {
            UUID id = access.require(conversationId, me.id()).id();
            if (conversations.setMuted(id, me.id(), muted)) {
                events.publishEvent(new ChatEvents.ConversationMuted(id, me.id(), muted));
            }
        });
        return muted;
    }

    /** Tin như {@code viewer} thấy lúc này; không còn quyền xem cuộc hoặc tin không còn ⇒ rỗng. */
    public Optional<ChatMessage> messageFor(UUID conversationId, UUID messageId, UUID viewer) {
        return tx.execute(s -> access.find(conversationId, viewer)
                .flatMap(c -> messages.find(c.id(), messageId, c.joinedSeq())
                        .map(m -> views.message(m, access.lens(c, viewer)))));
    }

    public boolean canView(UUID conversationId, UUID viewer) {
        return Boolean.TRUE.equals(tx.execute(s -> access.find(conversationId, viewer).isPresent()));
    }

    private static ChatEvents.MessageUpdated updated(Locked c, UUID me, UUID messageId) {
        List<UUID> all = new ArrayList<>(List.of(me));
        all.addAll(c.others());
        return new ChatEvents.MessageUpdated(c.id(), messageId, all);
    }

    private Locked lock(UUID conversation, UUID me) {
        return conversations.lock(conversation, me)
                .orElseThrow(() -> new ApiException(ErrorCode.CHAT_CONVERSATION_NOT_FOUND));
    }

    private Row message(Locked c, String rawMessageId) {
        return messages.find(c.id(), ChatAccess.id(rawMessageId, ErrorCode.CHAT_MESSAGE_NOT_FOUND), c.joinedSeq())
                .orElseThrow(() -> new ApiException(ErrorCode.CHAT_MESSAGE_NOT_FOUND));
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    public record ConversationPage(List<Conversation> items, int limit, int offset, long total) {
    }

    public record History(List<ChatMessage> messages, long latestSyncSeq, boolean hasMore) {
    }
}
