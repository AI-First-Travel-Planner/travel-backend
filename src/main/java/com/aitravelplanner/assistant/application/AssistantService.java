package com.aitravelplanner.assistant.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.assistant.persistence.AssistantRepository;
import com.aitravelplanner.assistant.persistence.AssistantRepository.Conversation;
import com.aitravelplanner.assistant.persistence.AssistantRepository.Message;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.application.TripDirectory;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Destination;
import com.aitravelplanner.trip.domain.Trip;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/** Trợ lý La Cà ({@code assistant-api.md} §2, TASK-073). Không endpoint nào ở đây sửa lịch trình. */
@Service
public class AssistantService {

    private static final TypeReference<List<ReplyContent.Suggestion>> SUGGESTIONS = new TypeReference<>() { };

    private final AssistantRepository repository;
    private final ReplyRunner runner;
    private final TripService trips;
    private final TripDirectory tripDirectory;
    private final PlaceService places;
    private final DestinationService destinations;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;
    private final int dailyLimit;
    private final int dailyCallLimit;

    public AssistantService(AssistantRepository repository, ReplyRunner runner, TripService trips,
                            TripDirectory tripDirectory, PlaceService places, DestinationService destinations,
                            TransactionTemplate tx, ObjectMapper json, Clock clock,
                            @Value("${app.assistant.daily-limit:30}") int dailyLimit,
                            @Value("${app.assistant.daily-call-limit:60}") int dailyCallLimit) {
        this.repository = repository;
        this.runner = runner;
        this.trips = trips;
        this.tripDirectory = tripDirectory;
        this.places = places;
        this.destinations = destinations;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
        this.dailyLimit = dailyLimit;
        this.dailyCallLimit = dailyCallLimit;
    }

    public record Quota(int dailyLimit, int used, int remaining, Instant resetsAt) {
    }

    public record Sent(UUID conversationId, UUID userMessageId, UUID replyId, Quota quota) {
    }

    public record ConversationView(UUID id, String kind, UUID tripId, List<String> destinationNames, String title,
                                   Instant lastMessageAt, Instant createdAt) {
    }

    public record PlaceSuggestion(Place place, String destinationName, String reason) {
    }

    public record MessageView(Message message, List<PlaceSuggestion> suggestions, JsonNode proposal) {
    }

    public record Page(List<ConversationView> items, int limit, int offset, long total) {
    }

    public record OpenConversation(ConversationView conversation, List<MessageView> messages, boolean hasMore) {
    }

    /**
     * Một giao dịch, tham gia giao dịch chốt {@code Idempotency-Key}: khoá cuộc → kiểm đang chờ → trừ lượt → ghi câu và
     * trả lời {@code pending}. Commit xong mới gọi AI.
     *
     * @param tripId chỉ dùng khi mở cuộc mới ({@code conversationId} null)
     */
    public Sent send(AccountRef account, String conversationId, String tripId, String text) {
        return tx.execute(s -> {
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            UUID conversation;
            if (conversationId == null) {
                UUID trip = tripId == null ? null : trips.get(account, tripId).id();
                conversation = UuidV7.next();
                repository.insertConversation(conversation, account.id(), trip,
                        AssistantRules.cut(text.replaceAll("\\s+", " "), AssistantRules.TITLE_LENGTH), now);
            } else {
                conversation = repository.lockConversation(account.id(), conversationIdOf(conversationId))
                        .orElseThrow(AssistantService::conversationNotFound).id();
                if (repository.hasPending(conversation)) {
                    throw new ApiException(ErrorCode.ASSISTANT_REPLY_PENDING);
                }
            }
            LocalDate day = AssistantRules.quotaDay(now);
            int used = (repository.calls(account.id(), day) >= dailyCallLimit ? Optional.<Integer>empty()
                    : repository.charge(account.id(), day, dailyLimit)).orElseThrow(() -> new ApiException(
                    ErrorCode.ASSISTANT_QUOTA_EXCEEDED, Map.of("resetsAt", AssistantRules.resetsAt(day))));
            UUID question = UuidV7.next();
            UUID reply = UuidV7.next();
            repository.insertUserMessage(question, conversation, text, now);
            repository.insertPendingReply(reply, conversation, day, now);
            repository.touch(conversation, now);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    runner.submit(reply);
                }
            });
            return new Sent(conversation, question, reply, quota(account, day, used));
        });
    }

    public MessageView message(AccountRef account, String messageId) {
        UUID id = uuid(messageId, ErrorCode.ASSISTANT_MESSAGE_NOT_FOUND);
        return views(List.of(repository.findMessage(account.id(), id)
                .orElseThrow(() -> new ApiException(ErrorCode.ASSISTANT_MESSAGE_NOT_FOUND)))).get(0);
    }

    /** @param tripId {@code null} ⇒ mọi cuộc */
    public Page list(AccountRef account, UUID tripId, int limit, int offset) {
        return new Page(conversationViews(repository.page(account.id(), tripId, limit, offset)), limit, offset,
                repository.count(account.id(), tripId));
    }

    /** @param before id tin nhắn, {@code null} ⇒ các tin mới nhất */
    public OpenConversation open(AccountRef account, String conversationId, UUID before, int limit) {
        Conversation c = find(account, conversationId);
        long beforeSeq = before == null ? Long.MAX_VALUE : repository.findMessage(account.id(), before)
                .filter(m -> m.conversationId().equals(c.id())).map(Message::seq)
                .orElseThrow(() -> invalid("before"));
        List<Message> found = repository.messagesBefore(c.id(), beforeSeq, limit + 1);
        boolean hasMore = found.size() > limit;
        return new OpenConversation(conversationViews(List.of(c)).get(0),
                views(hasMore ? found.subList(1, found.size()) : found), hasMore);
    }

    /** @return lúc hết hạn hoàn tác */
    public Instant delete(AccountRef account, String conversationId) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        if (repository.softDelete(account.id(), conversationIdOf(conversationId), now) == 0) {
            throw conversationNotFound();
        }
        return now.plus(AssistantRules.RESTORE_WINDOW);
    }

    /** Chưa xoá ⇒ không đổi gì; quá hạn hoàn tác ⇒ {@code 404}. */
    public ConversationView restore(AccountRef account, String conversationId) {
        repository.restore(account.id(), conversationIdOf(conversationId),
                clock.instant().minus(AssistantRules.RESTORE_WINDOW));
        return conversationViews(List.of(find(account, conversationId))).get(0);
    }

    public Quota quota(AccountRef account) {
        LocalDate day = AssistantRules.quotaDay(clock.instant());
        return quota(account, day, repository.used(account.id(), day));
    }

    public static ApiException invalid(String field) {
        return new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                List.of(new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                        ErrorCode.COMMON_VALIDATION_FAILED.messageVi()))));
    }

    /** Chạm trần số lần gọi AI ⇒ hết lượt dù {@code used} chưa đầy. */
    private Quota quota(AccountRef account, LocalDate day, int used) {
        int remaining = repository.calls(account.id(), day) >= dailyCallLimit ? 0 : Math.max(0, dailyLimit - used);
        return new Quota(dailyLimit, used, remaining, AssistantRules.resetsAt(day));
    }

    private Conversation find(AccountRef account, String conversationId) {
        return repository.findConversation(account.id(), conversationIdOf(conversationId))
                .orElseThrow(AssistantService::conversationNotFound);
    }

    private List<ConversationView> conversationViews(List<Conversation> rows) {
        Map<UUID, Trip> byId = tripDirectory.findAll(rows.stream().map(Conversation::tripId).filter(Objects::nonNull)
                .distinct().toList());
        return rows.stream().map(c -> {
            Trip trip = c.tripId() == null ? null : byId.get(c.tripId());
            return new ConversationView(c.id(), c.tripId() == null ? "general" : "trip", c.tripId(),
                    trip == null ? List.of() : trip.destinations().stream().map(Trip.Stop::name).toList(), c.title(),
                    c.lastMessageAt(), c.createdAt());
        }).toList();
    }

    private List<MessageView> views(List<Message> rows) {
        List<List<ReplyContent.Suggestion>> stored = new ArrayList<>();
        for (Message m : rows) {
            stored.add(m.suggestions() == null ? List.of() : read(m.suggestions(), SUGGESTIONS));
        }
        Map<UUID, Place> found = places.activePlaces(stored.stream().flatMap(List::stream)
                .map(ReplyContent.Suggestion::placeId).distinct().toList());
        Map<UUID, String> names = found.isEmpty() ? Map.of() : destinations.all().stream()
                .collect(Collectors.toMap(Destination::id, Destination::name));
        List<MessageView> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            JsonNode proposal = proposal(rows.get(i).proposal());
            out.add(new MessageView(rows.get(i),
                    stored.get(i).stream().filter(s -> found.containsKey(s.placeId()))
                            .map(s -> new PlaceSuggestion(found.get(s.placeId()),
                                    names.get(found.get(s.placeId()).destinationId()), s.reason())).toList(),
                    proposal));
        }
        return out;
    }

    /** Thêm {@code isExpired} theo đồng hồ máy chủ: App đọc lại ngay trước khi áp dụng (§3.4). */
    private JsonNode proposal(String stored) {
        if (stored == null) {
            return null;
        }
        ObjectNode node = read(stored, new TypeReference<>() { });
        return node.put("isExpired", !clock.instant().isBefore(Instant.parse(node.path("expiresAt").asText())));
    }

    private <T> T read(String value, TypeReference<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored assistant reply is not readable");
        }
    }

    private static UUID conversationIdOf(String raw) {
        return uuid(raw, ErrorCode.ASSISTANT_CONVERSATION_NOT_FOUND);
    }

    private static UUID uuid(String raw, ErrorCode notFound) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw new ApiException(notFound);
        }
    }

    private static ApiException conversationNotFound() {
        return new ApiException(ErrorCode.ASSISTANT_CONVERSATION_NOT_FOUND);
    }
}
