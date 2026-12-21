package com.aitravelplanner.assistant.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.assistant.domain.ChangeDraft;
import com.aitravelplanner.assistant.domain.PersonalData;
import com.aitravelplanner.assistant.domain.PlaceRetrieval;
import com.aitravelplanner.assistant.domain.RelevantDays;
import com.aitravelplanner.assistant.domain.UnsupportedReason;
import com.aitravelplanner.assistant.persistence.AssistantRepository;
import com.aitravelplanner.assistant.persistence.AssistantRepository.Conversation;
import com.aitravelplanner.assistant.persistence.AssistantRepository.Message;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.integrations.ai.AssistantModel.AssistantModelException;
import com.aitravelplanner.itinerary.application.ItineraryService;
import com.aitravelplanner.itinerary.application.ItineraryView;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Trả lời một câu trên thread pool (TASK-073 FR-T073-2, 3). Mọi lần kết thúc chỉ ghi khi trả lời còn {@code pending},
 * hoàn lượt cùng giao dịch; vì vậy kết quả về muộn, quét quá hạn và khởi động lại không hoàn hai lần. Không log nội dung.
 */
@Component
public class ReplyRunner {

    private static final Logger log = LoggerFactory.getLogger(ReplyRunner.class);
    /** Còn ít nhất chừng này trước hạn 60 giây mới gọi AI (một lần gọi tối đa 25 giây). */
    private static final Duration CALL_NEEDS = Duration.ofSeconds(27);

    private final AssistantRepository repository;
    private final AssistantModel model;
    private final TripService trips;
    private final ItineraryService itineraries;
    private final PlaceService places;
    private final DestinationService destinations;
    private final ThreadPoolTaskExecutor executor;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;
    private final long retryDelayMs;
    private final int dailyCallLimit;

    public ReplyRunner(AssistantRepository repository, AssistantModel model, TripService trips,
                       ItineraryService itineraries, PlaceService places, DestinationService destinations,
                       @Qualifier(AssistantExecutorConfig.ASSISTANT_EXECUTOR) ThreadPoolTaskExecutor executor,
                       TransactionTemplate tx, ObjectMapper json, Clock clock,
                       @Value("${app.assistant.ai-retry-delay-ms:1000}") long retryDelayMs,
                       @Value("${app.assistant.daily-call-limit:60}") int dailyCallLimit) {
        this.repository = repository;
        this.model = model;
        this.trips = trips;
        this.itineraries = itineraries;
        this.places = places;
        this.destinations = destinations;
        this.executor = executor;
        // Giao dịch riêng: submit chạy trong afterCommit của giao dịch gửi câu, REQUIRED sẽ mất lệnh ghi
        this.tx = new TransactionTemplate(Objects.requireNonNull(tx.getTransactionManager()));
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.json = json;
        this.clock = clock;
        this.retryDelayMs = retryDelayMs;
        this.dailyCallLimit = dailyCallLimit;
    }

    /** Gọi sau khi giao dịch gửi câu đã commit. */
    void submit(UUID replyId) {
        try {
            executor.execute(() -> run(replyId));
        } catch (RejectedExecutionException e) {
            log.warn("assistant queue full replyId={}", replyId);
            // Luồng này còn giữ kết nối CSDL của giao dịch vừa commit; ghi ngay tại đây cần kết nối thứ hai, nhiều câu
            // cùng bị từ chối sẽ chờ nhau tới hết hạn
            CompletableFuture.runAsync(() -> fail(replyId));
        }
    }

    void run(UUID replyId) {
        try {
            Message reply = repository.findReply(replyId).orElse(null);
            Conversation conversation = repository.findConversationOfReply(replyId).orElse(null);
            if (reply == null || conversation == null || !reply.isPending()) {
                return;
            }
            complete(replyId, answer(conversation, reply));
        } catch (AssistantModelException e) {
            fail(replyId); // mã lỗi đã có trong log của adapter
        } catch (RuntimeException e) {
            log.error("assistant reply failed replyId={} error={}", replyId, e.getClass().getSimpleName());
            fail(replyId);
        }
    }

    private ReplyContent answer(Conversation conversation, Message reply) {
        List<Message> before = repository.messagesBefore(conversation.id(), reply.seq(), AssistantRules.HISTORY + 1);
        Message question = before.get(before.size() - 1);
        List<Message> history = before.subList(0, before.size() - 1).stream().filter(m -> m.content() != null)
                .toList();
        AccountRef account = new AccountRef(conversation.accountId());
        Trip trip = conversation.tripId() == null ? null : trips.get(account, conversation.tripId().toString());
        ItineraryView view = trip == null ? null : itinerary(account, trip);
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(),
                trip == null ? AssistantRules.ZONE : ZoneId.of(trip.timezone()));

        Map<UUID, String> names = destinationNames(trip);
        Set<Integer> sentDays = view == null ? Set.of() : RelevantDays.select(question.content(),
                history.reversed().stream().filter(Message::isFromUser).map(Message::content).toList(),
                view.days().stream().map(d -> new RelevantDays.Day(d.dayIndex(), d.date(),
                        d.activities().stream().map(a -> a.place().name()).toList())).toList(), now.toLocalDate());
        if (view != null && sentDays.isEmpty() && RelevantDays.asksAboutItinerary(question.content())) {
            return ReplyContent.unsupported(UnsupportedReason.DAY_UNCLEAR, true, null);
        }
        PastTurns past = PastTurns.of(history, json, places);
        List<Place> chosen = PlaceRetrieval.select(question.content(),
                history.stream().filter(Message::isFromUser).map(Message::content).toList(),
                names.entrySet().stream().map(e -> new PlaceRetrieval.DestinationPlaces(e.getValue(),
                        places.placesOf(e.getKey()))).toList(),
                past.shownPlaces(),
                AssistantRules.MAX_PLACES).stream().filter(p -> !scheduledOutside(view, sentDays, p.id())).toList();

        AssistantModel.Request request = new AssistantModel.Request(now.toLocalDate(), now.toLocalTime(),
                PersonalData.mask(question.content()), past.turns(),
                trip == null ? null : tripInput(trip, view, names, sentDays),
                chosen.stream().map(p -> placeInput(p, names)).toList());
        ReplyJudge.Itinerary current = trip == null ? null : view == null
                ? new ReplyJudge.Itinerary(null, List.of(), ChangeDraft.Bounds.NONE, AssistantRules.ZONE, Set.of())
                : new ReplyJudge.Itinerary(view.version(), view.days().stream().map(ReplyRunner::draftDay).toList(),
                        bounds(trip), ZoneId.of(trip.timezone()), sentDays);
        Map<UUID, Place> allowed = chosen.stream().collect(Collectors.toMap(Place::id, Function.identity()));

        requireTime(reply, 0);
        requireCall(conversation);
        try {
            return ReplyJudge.judge(model.reply(request), current, allowed, now);
        } catch (AssistantModelException e) {
            if (!e.isRetryable()) {
                throw e;
            }
        }
        requireTime(reply, retryDelayMs);
        pause();
        requireCall(conversation);
        return ReplyJudge.judge(model.reply(request), current, allowed, now);
    }

    /** Không đủ giờ cho một lần gọi trọn vẹn (chờ lâu trong hàng đợi) ⇒ không gọi, tránh tốn token vô ích. */
    private void requireTime(Message reply, long delayMs) {
        if (clock.instant().plusMillis(delayMs).plus(CALL_NEEDS)
                .isAfter(reply.createdAt().plus(AssistantRules.REPLY_TIMEOUT))) {
            throw new AssistantModelException("no time left", false);
        }
    }

    /** Trần số lần gọi AI mỗi ngày, tính cả lần lỗi và lần của câu được hoàn lượt; không hoàn. */
    private void requireCall(Conversation conversation) {
        if (!repository.takeCall(conversation.accountId(), AssistantRules.quotaDay(clock.instant()), dailyCallLimit)) {
            log.warn("assistant call limit reached conversationId={}", conversation.id());
            throw new AssistantModelException("daily call limit", false);
        }
    }

    private ItineraryView itinerary(AccountRef account, Trip trip) {
        try {
            return itineraries.get(account, trip.id().toString());
        } catch (ApiException e) {
            if (e.code() == ErrorCode.ITINERARY_NOT_FOUND) {
                return null;
            }
            throw e;
        }
    }

    /** Hỏi chung: mọi điểm đến. Theo chuyến: điểm đến của chuyến. */
    private Map<UUID, String> destinationNames(Trip trip) {
        Map<UUID, String> out = new LinkedHashMap<>();
        if (trip == null) {
            destinations.all().forEach(d -> out.put(d.id(), d.name()));
        } else {
            trip.destinations().forEach(s -> out.put(s.destinationId(), s.name()));
        }
        return out;
    }

    private static AssistantModel.Trip tripInput(Trip trip, ItineraryView view, Map<UUID, String> names,
                                                 Set<Integer> sentDays) {
        return new AssistantModel.Trip(trip.destinations().stream().map(Trip.Stop::name).toList(), trip.startDate(),
                trip.endDate(), trip.departureTime(), trip.returnTime(), view == null ? List.of() : view.days().stream()
                .map(d -> new AssistantModel.Day(d.dayIndex(), d.date(), names.get(d.destinationId()),
                        !sentDays.contains(d.dayIndex()) ? null : d.activities().stream().map(a -> new AssistantModel.Activity(a.id(), a.place().name(),
                                a.startTime(), a.endTime(), a.isPinned())).toList())).toList());
    }

    /** Nơi đã có ở ngày không gửi: AI không thấy nó trong lịch nên có thể thêm trùng ⇒ không gửi. */
    private static boolean scheduledOutside(ItineraryView view, Set<Integer> sentDays, UUID placeId) {
        return view != null && !sentDays.isEmpty() && view.days().stream().filter(d -> !sentDays.contains(d.dayIndex()))
                .flatMap(d -> d.activities().stream()).anyMatch(a -> a.place().id().equals(placeId));
    }

    private static AssistantModel.PlaceInfo placeInput(Place p, Map<UUID, String> names) {
        Place.VisitDuration d = p.visitDuration();
        return new AssistantModel.PlaceInfo(p.id(), p.name(), names.get(p.destinationId()), p.type().value(),
                p.interestTags() == null ? List.of() : p.interestTags().stream().map(Interest::value).toList(),
                p.dishes(), OpeningHoursText.of(p.openingHours()), d == null ? null : d.minutes(),
                p.price() == null ? null : p.price().amountVnd(),
                p.price() == null || p.price().unit() == null ? null : p.price().unit().value(), p.rating());
    }

    private static ChangeDraft.Bounds bounds(Trip trip) {
        return new ChangeDraft.Bounds(
                trip.departureTime() == null ? null : trip.startDate().atTime(trip.departureTime()),
                trip.returnTime() == null ? null : trip.endDate().atTime(trip.returnTime()));
    }

    private static ChangeDraft.Day draftDay(ItineraryView.Day d) {
        return new ChangeDraft.Day(d.dayIndex(), d.date(), d.destinationId(), d.activities().stream()
                .map(a -> new ChangeDraft.Activity(a.id(), a.place(), a.startTime(), a.endTime(), a.isPinned()))
                .toList());
    }

    /** Đã kết thúc trước đó (quá hạn) ⇒ bỏ {@code content}. */
    void complete(UUID replyId, ReplyContent content) {
        boolean unsupported = content.reason() != null;
        finish(replyId, unsupported ? "unsupported" : "completed", unsupported ? content.reason().value() : null,
                content.text(), write(content.suggestions()), write(content.proposal()), unsupported);
    }

    /** Chuyển {@code failed} và hoàn lượt nếu còn {@code pending}. CSDL lỗi ⇒ để lần quét quá hạn làm lại. */
    void fail(UUID replyId) {
        try {
            finish(replyId, "failed", null, null, null, null, true);
        } catch (RuntimeException e) {
            log.error("assistant failure not recorded replyId={} error={}", replyId, e.getClass().getSimpleName());
        }
    }

    private void finish(UUID replyId, String status, String reason, String text, String suggestions, String proposal,
                        boolean refund) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        Boolean saved = tx.execute(s -> {
            Optional<LocalDate> day = repository.finish(replyId, status, reason, text, suggestions, proposal, now);
            if (refund && day.isPresent()) {
                repository.findConversationOfReply(replyId)
                        .ifPresent(c -> repository.refund(c.accountId(), day.get()));
            }
            return day.isPresent();
        });
        log.info("assistant reply finished replyId={} status={}", replyId,
                Boolean.TRUE.equals(saved) ? status : "dropped");
    }

    private String write(Object value) {
        try {
            return value == null ? null : json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize assistant reply");
        }
    }

    private void pause() {
        try {
            Thread.sleep(retryDelayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssistantModelException("interrupted", false);
        }
    }
}
