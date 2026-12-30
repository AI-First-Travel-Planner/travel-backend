package com.aitravelplanner.assistant.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.assistant.domain.ChangeDraft;
import com.aitravelplanner.assistant.domain.PersonalData;
import com.aitravelplanner.assistant.domain.PlaceRetrieval;
import com.aitravelplanner.assistant.domain.RelevantDays;
import com.aitravelplanner.assistant.domain.TripDraft;
import com.aitravelplanner.assistant.domain.UnsupportedReason;
import com.aitravelplanner.assistant.persistence.AssistantRepository;
import com.aitravelplanner.assistant.persistence.AssistantRepository.Conversation;
import com.aitravelplanner.assistant.persistence.AssistantRepository.Message;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.costing.application.PlanCostInputs;
import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.costing.domain.MealSlots;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.integrations.ai.AssistantModel.AssistantModelException;
import com.aitravelplanner.itinerary.application.ItineraryService;
import com.aitravelplanner.itinerary.application.ItineraryView;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.aitravelplanner.planner.domain.DiningRows;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.ArrayList;
import java.util.HashSet;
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
import java.util.stream.Stream;

/**
 * Trả lời một câu trên thread pool (TASK-073 FR-T073-2, 3). Mọi lần kết thúc chỉ ghi khi trả lời còn {@code pending},
 * hoàn lượt cùng giao dịch; vì vậy kết quả về muộn, quét quá hạn và khởi động lại không hoàn hai lần. Không log nội dung.
 */
@Component
public class ReplyRunner {

    private static final Logger log = LoggerFactory.getLogger(ReplyRunner.class);
    /** Còn ít nhất chừng này trước hạn 60 giây mới gọi AI (một lần gọi tối đa 25 giây). */
    private static final Duration CALL_NEEDS = Duration.ofSeconds(27);
    private static final String OWN_PLACE_LABEL = "Nơi tự thêm";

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
    private boolean daySpread;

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

    /**
     * Bữa ăn của lịch đã lưu theo khung ngày 07:00–22:00 (TASK-162 §6.4) và giờ đi chỉ chặn chuyến trong ngày (TASK-163
     * §6.3), dùng chung cờ với bước tạo phương án. Mặc định tắt; bật bằng {@code app.planner.day-spread=true}.
     */
    @Autowired
    public void setDaySpread(@Value("${app.planner.day-spread:false}") boolean daySpread) {
        this.daySpread = daySpread;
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
        List<Message> before = currentSession(repository.messagesBefore(conversation.id(), reply.seq(),
                AssistantRules.HISTORY + 1));
        Message question = before.get(before.size() - 1);
        List<Message> history = before.subList(0, before.size() - 1).stream().filter(m -> m.content() != null)
                .toList();
        AccountRef account = new AccountRef(conversation.accountId());
        Trip trip = conversation.tripId() == null ? null : trips.get(account, conversation.tripId().toString());
        ItineraryView view = trip == null ? null : itinerary(account, trip);
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(),
                trip == null ? AssistantRules.ZONE : ZoneId.of(trip.timezone()));

        Map<UUID, String> names = destinationNames(trip);
        List<String> earlier = history.reversed().stream().filter(Message::isFromUser).map(Message::content).toList();
        Set<Integer> sentDays = view == null ? Set.of() : RelevantDays.select(question.content(), earlier,
                view.days().stream().map(ReplyRunner::relevantDay).toList(), now.toLocalDate());
        if (view != null && sentDays.isEmpty() && (RelevantDays.asksAboutItinerary(question.content())
                || RelevantDays.asksToChangeDining(question.content()))) {
            return ReplyContent.unsupported(UnsupportedReason.DAY_UNCLEAR, true, null);
        }
        Set<DiningChoices.Meal> asked = RelevantDays.meals(question.content());
        Map<Integer, MealSlots> slots = view == null ? Map.of() : itineraries.mealSlots(trip, view, daySpread);
        if (view != null && mealUnclear(question.content(), asked, view, slots, sentDays)) {
            return ReplyContent.unsupported(UnsupportedReason.MEAL_UNCLEAR, true, null);
        }
        Set<UUID> stayScope = view == null ? Set.of() : stayScope(question.content(), earlier, view, names, sentDays);
        if (view != null && stayScope.isEmpty() && RelevantDays.asksToChangeLodging(question.content())) {
            return ReplyContent.unsupported(UnsupportedReason.DESTINATION_UNCLEAR, true, null);
        }
        TripPlanning planning = trip != null ? null : new TripPlanning(repository.latestTripDraft(conversation.id(),
                reply.seq()).map(this::readDraft).filter(TripDraft::isActive).orElse(null), names,
                now.toLocalDate());
        PastTurns past = PastTurns.of(history, json, places);
        List<Place> chosen = PlaceRetrieval.select(question.content(),
                Stream.concat(planning == null ? Stream.empty() : planning.destinationNames(),
                        history.stream().filter(Message::isFromUser).map(Message::content)).toList(),
                names.entrySet().stream().map(e -> new PlaceRetrieval.DestinationPlaces(e.getValue(),
                        places.placesOf(e.getKey()))).toList(),
                past.shownPlaces(),
                AssistantRules.MAX_PLACES).stream().filter(p -> !scheduledOutside(view, sentDays, p.id())).toList();

        ChangeDraft.Bounds bounds = trip == null ? null : bounds(trip);
        AssistantModel.Request request = new AssistantModel.Request(now.toLocalDate(), now.toLocalTime(),
                PersonalData.mask(question.content()), past.turns(),
                trip == null ? null : tripInput(trip, bounds, view, names, sentDays, stayScope),
                chosen.stream().map(p -> placeInput(p, names)).toList(),
                planning == null ? null : planning.input());
        ReplyJudge.Itinerary current = trip == null ? null : view == null ? ReplyJudge.Itinerary.NONE
                : new ReplyJudge.Itinerary(view.version(), view.days().stream()
                        .map(d -> draftDay(d, slots.get(d.dayIndex()))).toList(),
                        stays(view), bounds, ZoneId.of(trip.timezone()), sentDays, stayScope,
                        PlaceRetrieval.asksCheaper(question.content()), asked, ready -> cost(trip, view, ready));
        Map<UUID, Place> allowed = chosen.stream().collect(Collectors.toMap(Place::id, Function.identity()));

        requireTime(reply, 0);
        requireCall(conversation);
        try {
            return ReplyJudge.judge(model.reply(request), current, allowed, now, planning);
        } catch (AssistantModelException e) {
            if (!e.isRetryable()) {
                throw e;
            }
        }
        requireTime(reply, retryDelayMs);
        pause();
        requireCall(conversation);
        return ReplyJudge.judge(model.reply(request), current, allowed, now, planning);
    }

    /**
     * Phần sau lần im lặng quá 2 giờ gần nhất. Cuộc theo chuyến giữ lâu (TASK-206); "muộn hơn nữa" của hôm nay không được
     * hiểu theo ngày nói tới từ tuần trước.
     */
    static List<Message> currentSession(List<Message> messages) {
        int from = messages.size() - 1;
        while (from > 0 && Duration.between(messages.get(from - 1).createdAt(), messages.get(from).createdAt())
                .compareTo(AssistantRules.SESSION_IDLE) <= 0) {
            from--;
        }
        return messages.subList(from, messages.size());
    }

    private TripDraft readDraft(String stored) {
        try {
            return json.readValue(stored, TripDraft.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored trip draft is not readable");
        }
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

    /** Giờ sớm nhất gửi AI lấy từ {@code bounds}, đúng giới hạn {@link ReplyJudge} kiểm (TASK-178 §6.1). */
    private static AssistantModel.Trip tripInput(Trip trip, ChangeDraft.Bounds bounds, ItineraryView view,
                                                 Map<UUID, String> names, Set<Integer> sentDays,
                                                 Set<UUID> stayScope) {
        List<AssistantModel.Day> days = new ArrayList<>();
        List<AssistantModel.Stay> stays = new ArrayList<>();
        if (view != null) {
            for (ItineraryView.Day d : view.days()) {
                boolean sent = sentDays.contains(d.dayIndex());
                days.add(new AssistantModel.Day(d.dayIndex(), d.date(), names.get(d.destinationId()), !sent ? null
                        : d.activities().stream().map(a -> new AssistantModel.Activity(a.id(), sentName(a.place()),
                                a.startTime(), a.endTime(), a.isPinned())).toList(),
                        sent ? selected(d.diningOptions(), DiningChoices.Meal.LUNCH).stream().findFirst().orElse(null)
                                : null,
                        sent ? selected(d.diningOptions(), DiningChoices.Meal.DINNER).stream().findFirst().orElse(null)
                                : null,
                        sent ? selected(d.diningOptions(), DiningChoices.Meal.CAFE) : List.of()));
            }
            for (JsonNode s : view.lodgingOptions()) {
                UUID destination = UUID.fromString(s.path("destinationId").asText());
                if (stayScope.contains(destination)) {
                    stays.add(new AssistantModel.Stay(names.get(destination), firstChoice(s.path("choices"))));
                }
            }
        }
        return new AssistantModel.Trip(trip.destinations().stream().map(Trip.Stop::name).toList(), trip.startDate(),
                trip.endDate(), trip.departureTime(),
                bounds.departure() == null ? null : bounds.departure().toLocalTime(), trip.returnTime(), days, stays);
    }

    /** Nơi người dùng tự thêm có thể là nhà riêng: AI chỉ nhận nhãn, không nhận tên ({@code assistant-api.md} §3.6). */
    private static String sentName(Place place) {
        return place.origin().isCustom() ? OWN_PLACE_LABEL : place.name();
    }

    /** Quán đang chọn của một bữa (TASK-081). */
    private static List<AssistantModel.Choice> selected(JsonNode dining, DiningChoices.Meal meal) {
        List<AssistantModel.Choice> out = new ArrayList<>();
        for (JsonNode c : DiningRows.normalize(dining)) {
            if (meal.value().equals(c.path("meal").asText(null)) && c.path("isSelected").asBoolean(false)) {
                AssistantModel.Choice choice = choice(c);
                if (choice != null) {
                    out.add(choice);
                }
            }
        }
        return out;
    }

    /**
     * Nhờ đổi quán ăn mà không nêu bữa, không gọi tên quán nào, và một ngày được nêu có cả trưa lẫn tối ⇒ hỏi lại bữa,
     * không gọi AI (FR-T081-3).
     */
    private static boolean mealUnclear(String question, Set<DiningChoices.Meal> asked, ItineraryView view,
                                       Map<Integer, MealSlots> slots, Set<Integer> sentDays) {
        if (!asked.isEmpty() || !RelevantDays.asksToChangeDining(question)) {
            return false;
        }
        List<ItineraryView.Day> days = view.days().stream().filter(d -> sentDays.contains(d.dayIndex())).toList();
        List<String> names = new ArrayList<>();
        days.forEach(d -> d.diningOptions().forEach(c -> names.add(c.at("/place/name").asText(""))));
        return !RelevantDays.namesAny(question, names) && days.stream().map(d -> slots.get(d.dayIndex()))
                .anyMatch(s -> s.lunch() && s.dinner());
    }

    private static AssistantModel.Choice firstChoice(JsonNode choices) {
        return choice(choices.path(0));
    }

    private static AssistantModel.Choice choice(JsonNode stored) {
        JsonNode place = stored.path("place");
        JsonNode price = place.at("/price/amountVnd");
        return !place.has("id") ? null : new AssistantModel.Choice(UUID.fromString(place.path("id").asText()),
                place.path("name").asText(""), price.isNumber() ? price.asLong() : null);
    }

    private static List<ChangeDraft.Choice> choices(JsonNode stored) {
        List<ChangeDraft.Choice> out = new ArrayList<>();
        stored.forEach(c -> out.add(new ChangeDraft.Choice(UUID.fromString(c.at("/place/id").asText()),
                c.at("/place/name").asText(""))));
        return out;
    }

    private static List<ChangeDraft.Stay> stays(ItineraryView view) {
        List<ChangeDraft.Stay> out = new ArrayList<>();
        view.lodgingOptions().forEach(s -> out.add(new ChangeDraft.Stay(
                UUID.fromString(s.path("destinationId").asText()), choices(s.path("choices")))));
        return out;
    }

    private static RelevantDays.Day relevantDay(ItineraryView.Day d) {
        return new RelevantDays.Day(d.dayIndex(), d.date(), d.activities().stream().map(a -> a.place().name()).toList(),
                choices(d.diningOptions()).stream().map(ChangeDraft.Choice::name).toList());
    }

    /** Chuyến một điểm đến ⇒ điểm đó; nhiều điểm ⇒ điểm được gọi tên, không có thì điểm của những ngày được nêu. */
    private static Set<UUID> stayScope(String question, List<String> earlier, ItineraryView view,
                                       Map<UUID, String> names, Set<Integer> sentDays) {
        if (names.size() == 1) {
            return names.keySet();
        }
        List<String> newestFirst = new ArrayList<>(List.of(question));
        newestFirst.addAll(earlier);
        Set<String> named = PlaceRetrieval.latestNamed(newestFirst, List.copyOf(names.values()));
        return named.isEmpty() ? view.days().stream().filter(d -> sentDays.contains(d.dayIndex()))
                .map(ItineraryView.Day::destinationId).collect(Collectors.toSet())
                : names.entrySet().stream().filter(e -> named.contains(e.getValue())).map(Map.Entry::getKey)
                        .collect(Collectors.toSet());
    }

    /**
     * Tiền trước và sau khi đổi, cùng phép tính với lịch trình; nơi bị đổi chưa có giá ⇒ không nêu chênh lệch, trừ khi hoạt
     * động có ngân sách riêng (TASK-192).
     */
    private ReplyContent.Cost cost(Trip trip, ItineraryView view, ChangeDraft.Ready ready) {
        CostEstimate after = itineraries.previewCost(trip, view, new ItineraryService.Variant(
                ready.days().stream().map(d -> new ItineraryService.VariantDay(d.date(), d.activities().stream()
                        .map(a -> new ItineraryService.VariantActivity(a.id(), a.placeId())).toList())).toList(),
                ready.dining(), ready.lodging()));
        Set<UUID> budgeted = view.days().stream().flatMap(d -> d.activities().stream())
                .filter(a -> a.extras().budgetVnd() != null).map(ItineraryView.Activity::id).collect(Collectors.toSet());
        Set<UUID> swapped = new HashSet<>();
        ready.changes().stream().filter(c -> c.activityId() == null || !budgeted.contains(c.activityId())).filter(c -> c.before() == null || c.after() == null
                        || !c.before().place().id().equals(c.after().place().id()))
                .flatMap(c -> Stream.of(c.before(), c.after())).filter(Objects::nonNull)
                .forEach(s -> swapped.add(s.place().id()));
        // Quán cà phê không tính vào tiền ăn (§3.8) nên thiếu giá cũng không làm chênh lệch thành chưa biết
        List<ChangeDraft.ChoiceChange> costed = ready.choices().stream()
                .filter(c -> c.meal() != DiningChoices.Meal.CAFE).toList();
        for (ChangeDraft.ChoiceChange c : costed) {
            swapped.add(c.after().id());
            if (c.before() != null) {
                swapped.add(c.before().id());
            }
        }
        Map<UUID, Place> found = places.activePlaces(swapped);
        boolean priced = costed.stream().allMatch(c -> c.before() != null) && swapped.stream()
                .allMatch(id -> found.containsKey(id) && hasPrice(found.get(id)));
        long before = view.costEstimate().totalVnd();
        return new ReplyContent.Cost(before, after.totalVnd(), priced ? after.totalVnd() - before : null);
    }

    private static boolean hasPrice(Place p) {
        return switch (p.type()) {
            case LODGING -> PlanCostInputs.lodgingPrice(p).amountVnd() != null;
            case DINING -> PlanCostInputs.diningPrice(p).amountVnd() != null;
            default -> PlanCostInputs.ticketPrice(p).amountVnd() != null;
        };
    }

    /** Nơi đã có ở ngày không gửi: AI không thấy nó trong lịch nên có thể thêm trùng ⇒ không gửi. */
    private static boolean scheduledOutside(ItineraryView view, Set<Integer> sentDays, UUID placeId) {
        return view != null && !sentDays.isEmpty() && view.days().stream().filter(d -> !sentDays.contains(d.dayIndex()))
                .flatMap(d -> d.activities().stream()).anyMatch(a -> a.place().id().equals(placeId));
    }

    static AssistantModel.PlaceInfo placeInput(Place p, Map<UUID, String> names) {
        Place.VisitDuration d = p.visitDuration();
        return new AssistantModel.PlaceInfo(p.id(), p.name(), names.get(p.destinationId()), p.type().value(),
                p.interestTags() == null ? List.of() : p.interestTags().stream().map(Interest::value).toList(),
                p.dishes(), OpeningHoursText.of(p.openingHours()), d == null ? null : d.minutes(),
                p.price() == null ? null : p.price().amountVnd(),
                p.price() == null || p.price().unit() == null ? null : p.price().unit().value(), p.rating());
    }

    /** Bật cờ thì giờ đi chỉ chặn chuyến trong ngày (TASK-163 §6.3); giờ đã qua do {@link ChangeDraft} chặn riêng. */
    private ChangeDraft.Bounds bounds(Trip trip) {
        boolean ignoresDeparture = daySpread && !trip.startDate().equals(trip.endDate());
        return new ChangeDraft.Bounds(
                ignoresDeparture || trip.departureTime() == null ? null : trip.startDate().atTime(trip.departureTime()),
                trip.returnTime() == null ? null : trip.endDate().atTime(trip.returnTime()));
    }

    private static ChangeDraft.Day draftDay(ItineraryView.Day d, MealSlots slots) {
        List<ChangeDraft.Dining> dining = new ArrayList<>();
        for (JsonNode c : DiningRows.normalize(d.diningOptions())) {
            dining.add(new ChangeDraft.Dining(DiningChoices.Meal.from(c.path("meal").asText(null)),
                    UUID.fromString(c.at("/place/id").asText()), c.at("/place/name").asText(""),
                    c.path("isSelected").asBoolean(false)));
        }
        return new ChangeDraft.Day(d.dayIndex(), d.date(), d.destinationId(), d.activities().stream()
                .map(a -> new ChangeDraft.Activity(a.id(), a.place(), a.startTime(), a.endTime(), a.isPinned()))
                .toList(), dining, slots);
    }

    /** Đã kết thúc trước đó (quá hạn) ⇒ bỏ {@code content}. */
    void complete(UUID replyId, ReplyContent content) {
        boolean unsupported = content.reason() != null;
        finish(replyId, unsupported ? "unsupported" : "completed", unsupported ? content.reason().value() : null,
                content.text(), write(content.suggestions()), write(content.proposal()),
                write(content.tripDraft()), unsupported);
    }

    /** Chuyển {@code failed} và hoàn lượt nếu còn {@code pending}. CSDL lỗi ⇒ để lần quét quá hạn làm lại. */
    void fail(UUID replyId) {
        try {
            finish(replyId, "failed", null, null, null, null, null, true);
        } catch (RuntimeException e) {
            log.error("assistant failure not recorded replyId={} error={}", replyId, e.getClass().getSimpleName());
        }
    }

    private void finish(UUID replyId, String status, String reason, String text, String suggestions, String proposal,
                        String tripDraft, boolean refund) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        Boolean saved = tx.execute(s -> {
            Optional<LocalDate> day = repository.finish(replyId, status, reason, text, suggestions, proposal,
                    tripDraft, now);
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
