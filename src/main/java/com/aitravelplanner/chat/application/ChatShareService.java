package com.aitravelplanner.chat.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.chat.application.ChatSender.Draft;
import com.aitravelplanner.chat.persistence.ChatConversationRepository;
import com.aitravelplanner.chat.persistence.ChatConversationRepository.Locked;
import com.aitravelplanner.chat.persistence.ChatMessageRepository;
import com.aitravelplanner.chat.persistence.ChatMessageRepository.Row;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.community.application.CommunityChatQueries;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Gửi một nơi hoặc một bài cho nhiều người ({@code chat-api.md} v0.1 §2.11, TASK-194). Mọi tin ghi trong một giao dịch.
 * Mở cuộc theo thứ tự cặp, khoá cuộc theo thứ tự id, nên nhiều người gửi chéo nhau không khoá chết.
 */
@Service
public class ChatShareService {

    private final ChatConversationRepository conversations;
    private final ChatMessageRepository messages;
    private final ChatSender sender;
    private final CommunityChatQueries community;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public ChatShareService(ChatConversationRepository conversations, ChatMessageRepository messages,
                            ChatSender sender, CommunityChatQueries community, TransactionTemplate tx, Clock clock,
                            ApplicationEventPublisher events) {
        this.conversations = conversations;
        this.messages = messages;
        this.sender = sender;
        this.community = community;
        this.tx = tx;
        this.clock = clock;
        this.events = events;
    }

    /** Trường của body, chưa kiểm. */
    public record ShareFields(JsonNode placeId, JsonNode postId, JsonNode accountIds, JsonNode text) {

        @Override
        public String toString() {
            return "ShareFields[]";
        }
    }

    /** Kết quả một người; gửi được ⇒ {@code errorCode} {@code null}. */
    public record Result(UUID accountId, boolean isSent, UUID conversationId, UUID messageId, String errorCode) {

        static Result failed(UUID accountId, ErrorCode code) {
            return new Result(accountId, false, null, null, code.name());
        }
    }

    public record Results(List<Result> results) {
    }

    /** Gọi trong giao dịch của {@code Idempotency-Key}. */
    public Results share(AccountRef me, ShareFields f) {
        ChatInput in = new ChatInput(ErrorCode.CHAT_MESSAGE_INVALID);
        Map<String, JsonNode> items = new LinkedHashMap<>();
        items.put("placeId", f.placeId());
        items.put("postId", f.postId());
        in.atMostOne(items);
        Draft draft = new Draft(in.text(f.text(), ChatInput.MAX_SHARE_TEXT), null,
                in.optionalId("placeId", f.placeId()), in.optionalId("postId", f.postId()), null);
        if (!in.hasErrors() && draft.placeId() == null && draft.postId() == null) {
            in.invalid("placeId");
        }
        List<UUID> people = in.recipients(f.accountIds());
        in.rejectIfAny();
        return tx.execute(s -> {
            messages.lockSender(me.id());
            Map<UUID, Result> results = new HashMap<>();
            Set<UUID> found = community.reachable(me.id(), people.stream().filter(p -> !p.equals(me.id())).toList());
            for (UUID person : people) {
                if (person.equals(me.id())) {
                    results.put(person, Result.failed(person, ErrorCode.CHAT_SELF_TARGET));
                } else if (!found.contains(person)) {
                    results.put(person, Result.failed(person, ErrorCode.COMMUNITY_PROFILE_NOT_FOUND));
                }
            }
            List<UUID> reachable = people.stream().filter(p -> !results.containsKey(p)).toList();
            sender.requireRoom(me.id(), reachable.size(), now());
            ChatSender.SentPlace place = sender.prepare(me.id(), draft, null);
            Map<UUID, UUID> personByConversation = reachable.stream()
                    .sorted(Comparator.comparing(p -> pairKey(me.id(), p)))
                    .collect(Collectors.toMap(p -> conversations.openPair(me.id(), p, now(), UuidV7.next()).id(),
                            p -> p, (a, b) -> a, LinkedHashMap::new));
            List<ChatEvents.MessageCreated> created = new ArrayList<>();
            // Thứ tự chữ của UUID trùng thứ tự của Postgres (lúc xoá tài khoản cũng khoá theo id).
            personByConversation.keySet().stream().sorted(Comparator.comparing(UUID::toString)).forEach(id -> {
                UUID person = personByConversation.get(id);
                Locked c = conversations.lock(id, me.id()).orElse(null);
                if (c == null || c.others().isEmpty()) {
                    results.put(person, Result.failed(person, ErrorCode.COMMUNITY_PROFILE_NOT_FOUND));
                    return;
                }
                Row written = sender.write(c, me.id(), UuidV7.next(), draft, place, now());
                results.put(person, new Result(person, true, id, written.id(), null));
                created.add(ChatSender.created(c, written, found));
            });
            // Sau khi đã khoá hết cuộc, theo thứ tự người nhận: bên nghe khoá theo người nhận cũng không khoá chết.
            created.stream().sorted(Comparator.comparing(e -> e.recipientIds().getFirst().toString()))
                    .forEach(events::publishEvent);
            return new Results(people.stream().map(results::get).toList());
        });
    }

    private static String pairKey(UUID a, UUID b) {
        String x = a.toString();
        String y = b.toString();
        return x.compareTo(y) < 0 ? x + y : y + x;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
