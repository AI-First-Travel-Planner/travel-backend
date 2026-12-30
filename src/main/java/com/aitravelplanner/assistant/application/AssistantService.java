package com.aitravelplanner.assistant.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.assistant.domain.TripDraft;
import com.aitravelplanner.assistant.persistence.AssistantRepository;
import com.aitravelplanner.assistant.persistence.AssistantRepository.Message;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Destination;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/** Trợ lý La Cà ({@code assistant-api.md} §2, TASK-073). Không endpoint nào ở đây sửa lịch trình. */
@Service
public class AssistantService {

    private static final TypeReference<List<ReplyContent.Suggestion>> SUGGESTIONS = new TypeReference<>() { };
    private static final TypeReference<TripDraft> DRAFT = new TypeReference<>() { };

    private final AssistantRepository repository;
    private final ReplyRunner runner;
    private final TripService trips;
    private final PlaceService places;
    private final DestinationService destinations;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;
    private final int dailyLimit;
    private final int dailyCallLimit;

    public AssistantService(AssistantRepository repository, ReplyRunner runner, TripService trips,
                            PlaceService places, DestinationService destinations,
                            TransactionTemplate tx, ObjectMapper json, Clock clock,
                            @Value("${app.assistant.daily-limit:30}") int dailyLimit,
                            @Value("${app.assistant.daily-call-limit:60}") int dailyCallLimit) {
        this.repository = repository;
        this.runner = runner;
        this.trips = trips;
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

    public record PlaceSuggestion(Place place, String destinationName, String reason) {
    }

    public record MessageView(Message message, List<PlaceSuggestion> suggestions, JsonNode proposal,
                              TripDraft tripDraft) {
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
                repository.insertConversation(conversation, account.id(), trip, now);
            } else {
                conversation = repository.lockConversation(account.id(),
                                uuid(conversationId, ErrorCode.ASSISTANT_CONVERSATION_NOT_FOUND), liveSince())
                        .orElseThrow(() -> new ApiException(ErrorCode.ASSISTANT_CONVERSATION_NOT_FOUND)).id();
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
        return view(repository.findMessage(account.id(), id, liveSince())
                .orElseThrow(() -> new ApiException(ErrorCode.ASSISTANT_MESSAGE_NOT_FOUND)));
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

    private MessageView view(Message message) {
        List<ReplyContent.Suggestion> stored = message.suggestions() == null ? List.of()
                : read(message.suggestions(), SUGGESTIONS);
        Map<UUID, Place> found = places.activePlaces(stored.stream().map(ReplyContent.Suggestion::placeId).toList());
        Map<UUID, String> names = found.isEmpty() ? Map.of() : destinations.all().stream()
                .collect(Collectors.toMap(Destination::id, Destination::name));
        return new MessageView(message, stored.stream().filter(s -> found.containsKey(s.placeId()))
                .map(s -> new PlaceSuggestion(found.get(s.placeId()),
                        names.get(found.get(s.placeId()).destinationId()), s.reason())).toList(),
                proposal(message.proposal()), message.tripDraft() == null ? null
                        : Optional.of(read(message.tripDraft(), DRAFT)).filter(TripDraft::isActive).orElse(null));
    }

    /**
     * Thêm {@code isExpired} theo đồng hồ máy chủ: App đọc lại ngay trước khi áp dụng (§3.4). Đề xuất lưu trước v0.2
     * (ngày có {@code diningPlaceIds}) luôn hết hạn: {@code PUT …/activities} không còn nhận field đó (FR-T081-5).
     */
    private JsonNode proposal(String stored) {
        if (stored == null) {
            return null;
        }
        ObjectNode node = read(stored, new TypeReference<>() { });
        boolean legacy = false;
        for (JsonNode day : node.path("days")) {
            legacy |= day.hasNonNull("diningPlaceIds");
        }
        return node.put("isExpired", legacy
                || !clock.instant().isBefore(Instant.parse(node.path("expiresAt").asText())));
    }

    private <T> T read(String value, TypeReference<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored assistant reply is not readable");
        }
    }

    /** Cuộc im lặng từ trước mốc này coi như đã hết phiên, dù chưa được dọn. */
    private Instant liveSince() {
        return clock.instant().minus(AssistantRules.SESSION_IDLE);
    }

    private static UUID uuid(String raw, ErrorCode notFound) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw new ApiException(notFound);
        }
    }
}
