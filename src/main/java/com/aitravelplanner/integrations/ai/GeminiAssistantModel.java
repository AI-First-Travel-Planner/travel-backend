package com.aitravelplanner.integrations.ai;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Bản thật của {@link AssistantModel} qua {@link GeminiClient} (ADR-E03, TASK-073). ID gửi đi là mã ngắn ({@code p1},
 * {@code a1}) để đỡ token và AI chép ít sai; mã lạ trong đầu ra ⇒ {@code null}.
 */
class GeminiAssistantModel implements AssistantModel {

    static final String PROMPT = "assistant.v3.md";
    /** Cuộc hỏi chung (TASK-205): câu lệnh và schema riêng, phần sửa lịch theo chuyến giữ nguyên. */
    static final String CHAT_PROMPT = "assistant-chat.v1.md";
    private static final int MAX_OUTPUT_TOKENS = 8_192;
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    /** Nhận cả {@code 9:00}. */
    private static final DateTimeFormatter H_MM = DateTimeFormatter.ofPattern("H:mm");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();
    private static final Map<String, Object> RESPONSE_SCHEMA = responseSchema();
    private static final Map<String, Object> CHAT_SCHEMA = chatSchema();

    private final GeminiClient gemini;
    private final PlannerPrompt prompt;
    private final PlannerPrompt chatPrompt;

    GeminiAssistantModel(RestClient.Builder builder, String model, String apiKey) {
        this.gemini = new GeminiClient(builder, model, apiKey);
        this.prompt = PlannerPrompt.load(PROMPT);
        this.chatPrompt = PlannerPrompt.load(CHAT_PROMPT);
    }

    @Override
    public Reply reply(Request request) {
        Aliases ids = new Aliases();
        try {
            if (request.draft() != null) {
                ChatInputWire input = ChatInputWire.from(request, ids);
                return gemini.generate(new GeminiClient.Call("assistant", chatPrompt, CHAT_SCHEMA, MAX_OUTPUT_TOKENS),
                        () -> JSON.writeValueAsString(input),
                        text -> toChatReply(JSON.readValue(text, ChatOutputWire.class), ids));
            }
            InputWire input = InputWire.from(request, ids);
            return gemini.generate(new GeminiClient.Call("assistant", prompt, RESPONSE_SCHEMA, MAX_OUTPUT_TOKENS),
                    () -> JSON.writeValueAsString(input),
                    text -> toReply(JSON.readValue(text, OutputWire.class), ids));
        } catch (GeminiClient.GeminiException e) {
            throw new AssistantModelException(e.getMessage(), e.isRetryable());
        }
    }

    private static Reply toReply(OutputWire out, Aliases ids) {
        // Giờ không đọc được mà bỏ qua thì đề xuất sẽ khác điều người dùng nhờ ⇒ coi là đầu ra hỏng, thử lại
        if (out == null || out.outcome() == null || nullSafe(out.changes())
                .anyMatch(c -> !isTime(c.startTime()) || !isTime(c.endTime()))) {
            return null;
        }
        return new Reply(out.outcome(), out.text(),
                nullSafe(out.suggestions()).map(s -> new Suggestion(ids.place(s.placeId()), s.reason())).toList(),
                nullSafe(out.changes()).map(c -> new Change(c.operation(), ids.activity(c.activityId()),
                        ids.place(c.placeId()), c.dayIndex(), time(c.startTime()), time(c.endTime()), c.meal(),
                        ids.place(c.replacedPlaceId()))).toList());
    }

    /** Ngày, giờ không đọc được ⇒ coi như không nói: code sẽ hỏi lại, không hỏng cả câu trả lời. */
    private static Reply toChatReply(ChatOutputWire out, Aliases ids) {
        if (out == null || out.outcome() == null || out.outcome() == Outcome.CHANGE) {
            return null;
        }
        PlanWire p = out.plan();
        return new Reply(out.outcome(), out.text(),
                nullSafe(out.suggestions()).map(s -> new Suggestion(ids.place(s.placeId()), s.reason())).toList(),
                List.of(), p == null || p.intent() == null ? null : new Plan(p.intent(),
                        nullSafe(p.destinations()).toList(), Boolean.TRUE.equals(p.unknownDestination()),
                        orNull(p.startDate(), LocalDate::parse), orNull(p.endDate(), LocalDate::parse), p.dayCount(),
                        p.budgetVnd(), orNull(p.departureTime(), GeminiAssistantModel::time),
                        orNull(p.returnTime(), GeminiAssistantModel::time), p.travelerCount(),
                        nullSafe(p.interests()).toList(), p.preferredTransport(), p.intercityTransport()));
    }

    private static <T> T orNull(String value, Function<String, T> parse) {
        try {
            return value == null || value.isBlank() ? null : parse.apply(value.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static <T> Stream<T> nullSafe(List<T> list) {
        return list == null ? Stream.empty() : list.stream().filter(java.util.Objects::nonNull);
    }

    private static boolean isTime(String value) {
        try {
            time(value);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    private static LocalTime time(String value) {
        return value == null || value.isBlank() ? null : LocalTime.parse(value.trim(), H_MM);
    }

    private static Map<String, Object> responseSchema() {
        Map<String, Object> string = Map.of("type", "STRING");
        Map<String, Object> optional = Map.of("type", "STRING", "nullable", true);
        Map<String, Object> time = Map.of("type", "STRING", "nullable", true, "description", "dạng HH:mm, vd 09:00");
        String placeId = "id của địa điểm trong places, dạng p12; không phải tên";
        String activityId = "id của hoạt động trong trip.days, dạng a3; không phải tên";
        List<String> suggestionFields = List.of("placeId", "reason");
        List<String> changeFields = List.of("operation", "activityId", "placeId", "dayIndex", "startTime", "endTime",
                "meal", "replacedPlaceId");
        List<String> fields = List.of("outcome", "text", "suggestions", "changes");
        Map<String, Object> suggestion = Map.of("type", "OBJECT",
                "properties", Map.of("placeId", Map.of("type", "STRING", "description", placeId), "reason", string),
                "required", suggestionFields, "propertyOrdering", suggestionFields);
        Map<String, Object> change = Map.of("type", "OBJECT",
                "properties", Map.of("operation", enumOf(Operation.values()),
                        "activityId", Map.of("type", "STRING", "nullable", true, "description", activityId),
                        "placeId", Map.of("type", "STRING", "nullable", true, "description", placeId),
                        "dayIndex", Map.of("type", "INTEGER", "nullable", true),
                        "startTime", time, "endTime", time,
                        "meal", Map.of("type", "STRING", "nullable", true, "enum",
                                Stream.of(Meal.values()).map(Enum::name).toList(),
                                "description", "bữa của quán khi SET_DINING, REMOVE_DINING; null ở thao tác khác"),
                        "replacedPlaceId", Map.of("type", "STRING", "nullable", true, "description",
                                "id quán cà phê đang chọn bị thay (trong trip.days[].cafes); null khi thêm")),
                "required", changeFields, "propertyOrdering", changeFields);
        return Map.of("type", "OBJECT",
                "properties", Map.of("outcome", enumOf(Outcome.values()), "text", string,
                        "suggestions", Map.of("type", "ARRAY", "items", suggestion, "maxItems", 5),
                        // Không đặt maxItems: Gemini từ chối cả schema ("too many states"); trần token đã chặn độ dài
                        "changes", Map.of("type", "ARRAY", "items", change)),
                "required", fields, "propertyOrdering", fields);
    }

    private static Map<String, Object> chatSchema() {
        Map<String, Object> string = Map.of("type", "STRING");
        Map<String, Object> date = Map.of("type", "STRING", "nullable", true, "description", "dạng YYYY-MM-DD");
        Map<String, Object> time = Map.of("type", "STRING", "nullable", true, "description", "dạng HH:mm");
        Map<String, Object> integer = Map.of("type", "INTEGER", "nullable", true);
        List<String> suggestionFields = List.of("placeId", "reason");
        List<String> planFields = List.of("intent", "destinations", "unknownDestination", "startDate", "endDate",
                "dayCount", "budgetVnd", "departureTime", "returnTime", "travelerCount", "interests",
                "preferredTransport", "intercityTransport");
        List<String> fields = List.of("outcome", "plan", "text", "suggestions");
        Map<String, Object> plan = Map.of("type", "OBJECT",
                "properties", Map.ofEntries(Map.entry("intent", enumOf(Intent.values())),
                        Map.entry("destinations", Map.of("type", "ARRAY", "items", string)),
                        Map.entry("unknownDestination", Map.of("type", "BOOLEAN")),
                        Map.entry("startDate", date), Map.entry("endDate", date), Map.entry("dayCount", integer),
                        Map.entry("budgetVnd", integer), Map.entry("departureTime", time),
                        Map.entry("returnTime", time), Map.entry("travelerCount", integer),
                        Map.entry("interests", Map.of("type", "ARRAY", "items", Map.of("type", "STRING", "enum",
                                Stream.of(Interest.values()).map(Interest::value).toList()))),
                        Map.entry("preferredTransport", transport(Stream.of(TransportMode.values()))),
                        Map.entry("intercityTransport", transport(Stream.of(TransportMode.PLANE, TransportMode.TRAIN,
                                TransportMode.COACH, TransportMode.PRIVATE_CAR)))),
                "required", planFields, "propertyOrdering", planFields);
        Map<String, Object> suggestion = Map.of("type", "OBJECT",
                "properties", Map.of("placeId", Map.of("type", "STRING", "description",
                        "id của địa điểm trong places, dạng p12; không phải tên"), "reason", string),
                "required", suggestionFields, "propertyOrdering", suggestionFields);
        return Map.of("type", "OBJECT",
                "properties", Map.of("outcome", Map.of("type", "STRING", "enum",
                                List.of(Outcome.ANSWER.name(), Outcome.UNSUPPORTED.name())),
                        "plan", plan, "text", string,
                        "suggestions", Map.of("type", "ARRAY", "items", suggestion, "maxItems", 5)),
                "required", fields, "propertyOrdering", fields);
    }

    private static Map<String, Object> transport(Stream<TransportMode> modes) {
        return Map.of("type", "STRING", "nullable", true, "enum", modes.map(TransportMode::value).toList());
    }

    private static Map<String, Object> enumOf(Enum<?>[] values) {
        return Map.of("type", "STRING", "enum", Stream.of(values).map(Enum::name).toList());
    }

    /** Mã ngắn của một lần gọi. */
    private static final class Aliases {

        private final Map<String, UUID> places = new HashMap<>();
        private final Map<String, UUID> activities = new HashMap<>();
        private final Map<String, UUID> choices = new HashMap<>();
        /** Mô hình đôi khi chép tên thay mã; tên trùng nhau (quán chuỗi) ⇒ {@code null}, không đoán. */
        private final Map<String, UUID> placesByName = new HashMap<>();

        String addPlace(UUID id, String name) {
            String alias = "p" + (places.size() + 1);
            places.put(alias, id);
            placesByName.put(name, placesByName.containsKey(name) ? null : id);
            return alias;
        }

        /** Quán đang chọn của ngày: mã {@code q…} riêng để mã {@code p…} của {@code places} giữ nguyên. */
        String addChoice(UUID id) {
            String alias = "q" + (choices.size() + 1);
            choices.put(alias, id);
            return alias;
        }

        String addActivity(UUID id) {
            String alias = "a" + (activities.size() + 1);
            activities.put(alias, id);
            return alias;
        }

        UUID place(String alias) {
            return alias == null ? null
                    : places.getOrDefault(alias, choices.getOrDefault(alias, placesByName.get(alias)));
        }

        UUID activity(String alias) {
            return alias == null ? null : activities.get(alias);
        }
    }

    private record InputWire(String today, String now, String question, List<TurnWire> history, TripWire trip,
                             List<PlaceWire> places) {

        static InputWire from(Request r, Aliases ids) {
            Set<UUID> selected = r.trip() == null ? Set.of() : Stream.concat(
                            r.trip().days().stream().flatMap(d -> Stream.concat(Stream.of(d.lunch(), d.dinner()),
                                    d.cafes().stream())),
                            r.trip().lodging().stream().map(Stay::choice))
                    .filter(java.util.Objects::nonNull).map(Choice::id).collect(Collectors.toSet());
            return new InputWire(r.today().toString(), r.now().format(HH_MM), r.question(),
                    r.history().stream().map(t -> new TurnWire(t.fromUser() ? "user" : "la_ca", t.text())).toList(),
                    r.trip() == null ? null : TripWire.from(r.trip(), ids),
                    r.places().stream().map(p -> PlaceWire.from(p, ids, selected)).toList());
        }
    }

    private record ChatInputWire(String today, String now, List<String> calendar, String question,
                                 List<TurnWire> history, PlanWire knownPlan, List<String> supportedDestinations,
                                 List<PlaceWire> places) {

        /** Mô hình nhỏ tính thứ hay sai, nên đưa sẵn hai tuần tới. */
        private static final int CALENDAR_DAYS = 15;
        private static final List<String> WEEKDAYS = List.of("thứ Hai", "thứ Ba", "thứ Tư", "thứ Năm", "thứ Sáu",
                "thứ Bảy", "Chủ nhật");

        static ChatInputWire from(Request r, Aliases ids) {
            return new ChatInputWire(r.today().toString(), r.now().format(HH_MM),
                    IntStream.range(0, CALENDAR_DAYS).mapToObj(r.today()::plusDays)
                            .map(d -> d + " " + WEEKDAYS.get(d.getDayOfWeek().getValue() - 1)).toList(), r.question(),
                    r.history().stream().map(t -> new TurnWire(t.fromUser() ? "user" : "la_ca", t.text())).toList(),
                    PlanWire.from(r.draft().known()), r.draft().supportedDestinations(),
                    r.places().stream().map(p -> PlaceWire.from(p, ids, Set.of())).toList());
        }
    }

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private record PlanWire(Intent intent, List<String> destinations, Boolean unknownDestination, String startDate,
                            String endDate, Integer dayCount, Long budgetVnd, String departureTime,
                            String returnTime, Integer travelerCount, List<String> interests,
                            String preferredTransport, String intercityTransport) {

        static PlanWire from(Plan p) {
            return p == null ? null : new PlanWire(null, p.destinations(), null, text(p.startDate()),
                    text(p.endDate()), p.dayCount(), p.budgetVnd(), text(p.departureTime()), text(p.returnTime()),
                    p.travelerCount(), p.interests(), p.preferredTransport(), p.intercityTransport());
        }

        private static String text(Object value) {
            return value == null ? null : value.toString();
        }
    }

    private record ChatOutputWire(Outcome outcome, PlanWire plan, String text, List<SuggestionWire> suggestions) {
    }

    private record TurnWire(String from, String text) {
    }

    private record TripWire(List<String> destinations, String startDate, String endDate, String departureTime,
                            String earliestStart, String returnTime, List<DayWire> days, String daysNote,
                            List<StayWire> lodging) {

        static TripWire from(Trip t, Aliases ids) {
            return new TripWire(t.destinations(), t.startDate().toString(), t.endDate().toString(),
                    t.departureTime() == null ? null : t.departureTime().format(HH_MM),
                    t.earliestStart() == null ? null : t.earliestStart().format(HH_MM),
                    t.returnTime() == null ? null : t.returnTime().format(HH_MM),
                    t.days().stream().filter(d -> d.activities() != null).map(d -> new DayWire(d.dayIndex(),
                            d.date().toString(), d.destination(), ChoiceWire.from(d.lunch(), ids),
                            ChoiceWire.from(d.dinner(), ids),
                            d.cafes().stream().map(c -> ChoiceWire.from(c, ids)).toList(),
                            d.activities().stream().map(a -> new ActivityWire(ids.addActivity(a.id()), a.name(),
                                    a.startTime().format(HH_MM), a.endTime().format(HH_MM), a.isPinned())).toList()))
                            .toList(),
                    noteOf(t.days().stream().filter(d -> d.activities() == null)
                            .map(d -> "ngày " + d.dayIndex()).toList()),
                    t.lodging().stream().map(s -> new StayWire(s.destination(), ChoiceWire.from(s.choice(), null)))
                            .toList());
        }
    }

    /** Viết thành câu: mô hình đọc danh sách số vẫn trả lời là lịch đang trống. */
    private static String noteOf(List<String> notSent) {
        return notSent.isEmpty() ? null : "Đã có lịch trình ở " + String.join(", ", notSent)
                + " nhưng không gửi ở đây; không được nói các ngày này trống.";
    }

    /** Quán đang chọn theo bữa (TASK-081): trưa, tối, cà phê. */
    private record DayWire(int dayIndex, String date, String destination, ChoiceWire lunch, ChoiceWire dinner,
                           List<ChoiceWire> cafes, List<ActivityWire> activities) {
    }

    private record StayWire(String destination, ChoiceWire selected) {
    }

    /** {@code id} chỉ có ở quán: để AI nêu quán cà phê bị thay, bị bỏ. */
    private record ChoiceWire(@com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) String id, String name, Long priceVnd) {

        static ChoiceWire from(Choice c, Aliases ids) {
            return c == null ? null
                    : new ChoiceWire(ids == null ? null : ids.addChoice(c.id()), c.name(), c.priceVnd());
        }
    }

    private record ActivityWire(String id, String name, String startTime, String endTime,
                                @com.fasterxml.jackson.annotation.JsonProperty("isPinned") boolean isPinned) {
    }

    private record PlaceWire(String id, String name, String destination, String type, List<String> interestTags,
                             List<String> dishes, String openingHours, Integer visitMinutes, Long priceVnd,
                             String priceUnit, BigDecimal rating, Boolean selected) {

        static PlaceWire from(PlaceInfo p, Aliases ids, Set<UUID> selected) {
            return new PlaceWire(ids.addPlace(p.id(), p.name()), p.name(), p.destination(), p.type(),
                    p.interestTags(), p.dishes(), p.openingHours(), p.visitMinutes(), p.priceVnd(), p.priceUnit(),
                    p.rating(), selected.contains(p.id()) ? true : null);
        }
    }

    private record OutputWire(Outcome outcome, String text, List<SuggestionWire> suggestions,
                              List<ChangeWire> changes) {
    }

    private record SuggestionWire(String placeId, String reason) {
    }

    private record ChangeWire(Operation operation, String activityId, String placeId, Integer dayIndex, String startTime,
                              String endTime, Meal meal, String replacedPlaceId) {
    }
}
