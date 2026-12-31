package com.aitravelplanner.chat.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.chat.domain.Conversation;
import com.aitravelplanner.chat.domain.Previews;
import com.aitravelplanner.chat.persistence.ChatConversationRepository;
import com.aitravelplanner.chat.persistence.ChatMessageRepository;
import com.aitravelplanner.chat.persistence.ChatMessageRepository.Hit;
import com.aitravelplanner.common.text.SearchText;
import com.aitravelplanner.community.application.CommunityChatQueries;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.trip.application.TripDirectory;
import com.aitravelplanner.trip.domain.Trip;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Người để nhắn, tìm cuộc và tin ({@code chat-api.md} v0.1 §2.3, §2.10, TASK-194). Không log từ khoá. */
@Service
public class ChatSearchService {

    private static final int Q_MIN = 2;
    private static final int Q_MAX = 100;

    private final ChatConversationRepository conversations;
    private final ChatMessageRepository messages;
    private final ChatViews views;
    private final CommunityChatQueries community;
    private final TripDirectory trips;
    private final TransactionTemplate tx;

    public ChatSearchService(ChatConversationRepository conversations, ChatMessageRepository messages,
                             ChatViews views, CommunityChatQueries community, TripDirectory trips,
                             TransactionTemplate tx) {
        this.conversations = conversations;
        this.messages = messages;
        this.views = views;
        this.community = community;
        this.trips = trips;
        this.tx = tx;
    }

    /** ⏳ CQ-CH-01: người mình theo dõi, người theo dõi mình, người đã có tin với mình. */
    public ContactPage contacts(AccountRef me, String q, int limit, int offset) {
        String keyword = q == null ? null : keyword(q, 0);
        return tx.execute(s -> {
            Set<UUID> known = new LinkedHashSet<>(community.connectedWith(me.id()));
            known.addAll(conversations.peopleWithMessages(me.id()));
            known.removeAll(community.blockedEitherWay(me.id()));
            List<UUID> found = community.byName(known, keyword);
            List<UUID> page = found.stream().skip(offset).limit(limit).toList();
            Map<UUID, ProfileSummary> people = community.summaries(page, me.id());
            return new ContactPage(page.stream().map(people::get).toList(), limit, offset, found.size());
        });
    }

    public Found search(AccountRef me, String q, int limit) {
        String keyword = keyword(q, Q_MIN);
        String needle = SearchText.normalize(keyword);
        if (needle.isBlank()) {
            return new Found(List.of(), List.of());
        }
        return tx.execute(s -> {
            Set<UUID> blocked = community.blockedEitherWay(me.id());
            List<UUID> people = community.byName(conversations.peopleListed(me.id()).stream()
                    .filter(p -> !blocked.contains(p)).toList(), keyword).stream().limit(limit).toList();
            Map<UUID, ChatConversationRepository.Row> byPerson = conversations.withPeople(me.id(), people, blocked).stream()
                    .collect(Collectors.toMap(ChatConversationRepository.Row::otherId, Function.identity()));
            List<ChatConversationRepository.Row> groups = conversations.groups(me.id(), blocked);
            Map<UUID, Trip> tripsById = trips.findAll(groups.stream().map(ChatConversationRepository.Row::tripId)
                    .toList());
            // Cuộc hai người khớp tên người, rồi tới nhóm khớp tên điểm đến.
            List<Conversation> found = views.conversations(Stream.concat(people.stream().map(byPerson::get)
                    .filter(Objects::nonNull), groups.stream().filter(g -> SearchText.normalize(ChatViews.title(
                    tripsById.get(g.tripId()))).contains(needle))).limit(limit).toList(), me.id());
            List<Hit> hits = messages.search(me.id(), blocked, "%" + escape(needle) + "%", limit);
            Map<UUID, ProfileSummary> others = community.summaries(hits.stream().map(Hit::otherId)
                    .filter(Objects::nonNull).distinct().toList(), me.id());
            return new Found(found, hits.stream().map(h -> new MessageHit(h.message().conversationId(),
                    h.tripId() != null ? ChatViews.title(tripsById.get(h.tripId()))
                            : ChatViews.title(h.otherId() == null ? null : others.get(h.otherId())), h.message().id(),
                    h.message().seq(), Previews.around(h.message().text(), needle),
                    me.id().equals(h.message().senderId()), h.message().createdAt())).toList());
        });
    }

    private static String keyword(String q, int min) {
        String s = q == null ? "" : q.strip();
        int length = s.codePointCount(0, s.length());
        if (length < min || length > Q_MAX || !SearchText.isStorable(s)) {
            throw ChatInput.queryError("q");
        }
        return s;
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    public record ContactPage(List<ProfileSummary> items, int limit, int offset, long total) {
    }

    public record Found(List<Conversation> conversations, List<MessageHit> messages) {
    }

    /** {@code MessageHit} ({@code chat-api.md} v0.1 §3.4). */
    public record MessageHit(UUID conversationId, String conversationTitle, UUID messageId, long seq, String preview,
                             boolean isMine, Instant createdAt) {

        @Override
        public String toString() {
            return "MessageHit[messageId=" + messageId + "]";
        }
    }
}
