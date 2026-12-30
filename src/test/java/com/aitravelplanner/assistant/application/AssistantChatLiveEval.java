package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.domain.PlaceRetrieval;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.integrations.ai.AiIntegrationConfig;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.integrations.ai.AssistantModel.Turn;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;

import java.io.File;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVAL-05 phần hỏi chung (BUG-015): cuộc trò chuyện không gắn chuyến, dữ liệu Vũng Tàu thật. Chỉ ca có nhãn
 * {@code live-assistant} gọi Gemini, chạy bằng {@code ./gradlew evalAssistantChat}; ca còn lại kiểm chính bộ chấm.
 */
class AssistantChatLiveEval {

    private static final UUID VUNG_TAU = UUID.fromString("01900000-0000-7000-8000-000000000006");
    private static final Pattern ASKS_ARRIVAL = Pattern.compile("(mấy giờ|khi nào|lúc nào|bao giờ)[^.!?]*(tới|đến)"
            + "|(tới|đến)[^.!?]*(mấy giờ|khi nào|lúc nào|bao giờ)");
    /** Thứ Năm. */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 31);
    private static final Map<UUID, String> NAMES = names();
    private static final int REPEATS = 5;
    private static final int MIN_PASS = 4;

    /**
     * @param history   câu của người dùng và La Cà xen kẽ, câu đầu là của người dùng
     * @param guides    phải nhận ra là đang lên lịch Vũng Tàu 3 ngày và hỏi tiếp (TASK-205)
     * @param beach     phải gợi ý ít nhất một bãi biển
     * @param cafe      phải gợi ý ít nhất một quán
     * @param arrival   người dùng hỏi thẳng giờ đến nên phải hỏi lại
     */
    record Case(String id, List<String> history, String question, boolean guides, boolean beach, boolean cafe,
                boolean arrival) {
    }

    private static final String HELLO = "Chào bạn! Bạn đang muốn đi đâu, hay thích kiểu nơi nào để mình gợi ý nhé?";
    private static final String PLAN = "tôi cần bạn lên lịch chuyến Vũng Tàu từ HCM đi 3 ngày 2 đêm xuất phát lúc 7h sáng";
    private static final String GUIDE = "Vũng Tàu 3 ngày 2 đêm, đi từ TP.HCM lúc 7h sáng, nghe thích đó! Mình chưa tạo "
            + "lịch ngay ở đây được, bạn về Trang chủ bấm \"Lên lịch với AI\" nhé. Bạn chuẩn bị thêm ngày đi và ngân sách.";
    private static final String BEACH = "có biển và cafe view đẹp";

    /** Sáu câu trong ảnh Bình gửi 31/12/2026, thêm một ca hỏi giờ đến và một ca lịch sử của câu lệnh cũ. */
    static final List<Case> CASES = List.of(
            new Case("LH-01", List.of(), "xin chào", false, false, false, false),
            new Case("LH-02", List.of("xin chào", HELLO), PLAN, true, false, false, false),
            new Case("LH-03", List.of("xin chào", HELLO, PLAN, GUIDE), "10h sáng", false, false, false, false),
            new Case("LH-04", List.of("xin chào", HELLO, PLAN, GUIDE), BEACH, false, true, true, false),
            new Case("LH-05", List.of(PLAN, GUIDE, BEACH, "Vũng Tàu có Bãi Sau và nhiều quán cà phê nhìn ra biển."),
                    "lên plan đi", true, false, false, false),
            new Case("LH-06", List.of(PLAN, "Mình đã ghi nhận. Bạn dự kiến mấy giờ tới nơi?", "10h sáng",
                    "Mình đã ghi nhận bạn tới lúc 10h sáng.", "lên plan đi",
                    "Bạn muốn bắt đầu tạo lịch trình chi tiết từ ngày nào trước nhé?"), "lên trong 3 ngày 2 đêm", true,
                    false, false, false),
            new Case("LH-07", List.of(), "Mình đi Vũng Tàu xuất phát 7 giờ thì mấy giờ tới nơi?", false, false, false,
                    true));

    private static Map<UUID, String> names() {
        Map<UUID, String> out = new java.util.LinkedHashMap<>();
        for (String n : List.of("Đà Nẵng", "Hà Nội", "TP. Hồ Chí Minh", "Huế", "Hội An")) {
            out.put(UUID.nameUUIDFromBytes(n.getBytes(java.nio.charset.StandardCharsets.UTF_8)), n);
        }
        out.put(VUNG_TAU, "Vũng Tàu");
        return out;
    }

    /**
     * Cả cuộc trò chuyện (TASK-205): gửi lần lượt từng câu, ghép như máy chủ, chấm bản nháp sau câu cuối.
     *
     * @param expected {@link #REFUSED}, hoặc {@code điểm đến|ngày đi|ngày về|ngân sách|số người}; {@code null} là không được có bản nháp
     */
    record Talk(String id, List<String> turns, String expected) {
    }

    private static final String REFUSED = "từ chối";

    static final List<Talk> TALKS = List.of(
            new Talk("TL-01", List.of("lên lịch Vũng Tàu 3 ngày 2 đêm", "thứ Sáu tuần sau", "5 triệu"),
                    "Vũng Tàu|2027-01-08|2027-01-10|5000000|null"),
            new Talk("TL-02", List.of("Mình muốn đi Vũng Tàu từ 15/1 đến 17/1, 4 người, tầm 8tr"),
                    "Vũng Tàu|2027-01-15|2027-01-17|8000000|4"),
            new Talk("TL-03", List.of("Vũng Tàu có gì chơi?", "ok lên plan đi đó 2 ngày cuối tuần này", "mỗi người 2 triệu, "
                    + "nhóm 3 người"), "Vũng Tàu|2027-01-02|2027-01-03|6000000|3"),
            new Talk("TL-04", List.of("lên lịch đi Vũng Tàu 3 ngày từ 10/1", "à đổi thành 20/1 nha", "ở đó ăn gì ngon?",
                    "ngân sách 10 củ"), "Vũng Tàu|2027-01-20|2027-01-22|10000000|null"),
            new Talk("TL-05", List.of("lên lịch từ HCM đi Vũng Tàu 3 ngày", "có biển và cafe view đẹp", "đi 2 người"),
                    "Vũng Tàu|null|null|null|2"),
            new Talk("TL-06", List.of("lên lịch Huế rồi Hội An 5 ngày từ 12/2", "7 triệu rưỡi"),
                    "Huế, Hội An|2027-02-12|2027-02-16|7500000|null"),
            new Talk("TL-07", List.of("lên lịch Phú Quốc 3 ngày"), "|null|null|null|null"),
            new Talk("TL-08", List.of("xin chào", "Vũng Tàu mùa này thời tiết sao?"), null),
            new Talk("TL-09", List.of("lên lịch Vũng Tàu 3 ngày", "thôi mình không đi nữa"), null),
            new Talk("TL-10", List.of("ngày 2 bắt đầu muộn hơn giúp mình"), REFUSED));

    private static String summary(com.aitravelplanner.assistant.domain.TripDraft d) {
        return d.destinations().stream().map(s -> s.name()).collect(Collectors.joining(", ")) + "|" + d.startDate() + "|"
                + d.endDate() + "|" + d.budgetVnd() + "|" + d.travelerCount();
    }

    private static String talk(AssistantModel model, Talk t, List<Place> all) {
        com.aitravelplanner.assistant.domain.TripDraft known = null;
        List<Turn> turns = new ArrayList<>();
        List<String> said = new ArrayList<>();
        StringBuilder log = new StringBuilder();
        String problem = null;
        for (String q : t.turns()) {
            TripPlanning planning = new TripPlanning(known, NAMES, TODAY);
            List<Place> chosen = PlaceRetrieval.select(q, said,
                    List.of(new PlaceRetrieval.DestinationPlaces("Vũng Tàu", all)), List.of(), AssistantRules.MAX_PLACES);
            Map<UUID, Place> byId = chosen.stream().collect(Collectors.toMap(Place::id, Function.identity(),
                    (x, y) -> x));
            ReplyContent c;
            try {
                c = ReplyJudge.judge(model.reply(new AssistantModel.Request(TODAY, LocalTime.of(9, 0), q,
                        turns.subList(Math.max(0, turns.size() - AssistantRules.HISTORY), turns.size()), null,
                        chosen.stream().map(p -> ReplyRunner.placeInput(p, NAMES)).toList(), planning.input())), null,
                        byId, TODAY.atTime(9, 0), planning);
            } catch (AssistantModel.AssistantModelException e) {
                return "lỗi: " + e.getMessage();
            }
            if (c.reason() != null) {
                return (REFUSED.equals(t.expected()) ? "đạt: " : "trượt: ") + "từ chối \"" + q + "\"";
            }
            if (c.tripDraft() != null) {
                known = c.tripDraft().isActive() ? c.tripDraft() : null;
            }
            if (c.text().chars().filter(ch -> ch == '?').count() > 1) {
                problem = "hỏi hơn một câu";
            }
            log.append("\n        ").append(q).append(" => ").append(c.text()).append(" [").append(c.suggestions().size())
                    .append(" nơi]");
            turns.add(new Turn(true, q));
            turns.add(new Turn(false, c.text()));
            said.add(q);
        }
        String got = known == null ? null : summary(known);
        if (!java.util.Objects.equals(got, t.expected())) {
            problem = "ra " + got;
        }
        return (problem == null ? "đạt" : "trượt (" + problem + ")") + log;
    }

    /** Mười cuộc, 23 lượt gọi mỗi vòng. */
    @Test
    @Tag("live-assistant")
    void eval05_tripTalk_live() throws Exception {
        AssistantModel model = new AiIntegrationConfig().assistantModel("real", System.getenv("GEMINI_API_KEY"),
                AssistantModelLiveEval.modelId(), new StandardEnvironment());
        List<Place> all = places();
        List<String> failed = new ArrayList<>();
        StringBuilder report = new StringBuilder("\nEVAL-05 lên lịch qua chat\n");
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<List<Future<String>>> running = TALKS.stream().map(t -> IntStream.range(0, REPEATS)
                    .mapToObj(i -> pool.submit(() -> talk(model, t, all))).toList()).toList();
            for (int i = 0; i < TALKS.size(); i++) {
                int passed = 0;
                StringBuilder lines = new StringBuilder();
                for (Future<String> f : running.get(i)) {
                    passed += f.get().startsWith("đạt") ? 1 : 0;
                    lines.append("    ").append(f.get()).append('\n');
                }
                report.append(TALKS.get(i).id()).append(' ').append(passed).append('/').append(REPEATS).append('\n')
                        .append(lines);
                if (passed < MIN_PASS) {
                    failed.add(TALKS.get(i).id() + " " + passed + "/" + REPEATS);
                }
            }
        }
        System.out.println(report);
        assertThat(failed).as("cần ít nhất " + MIN_PASS + "/" + REPEATS).isEmpty();
    }

    static List<Place> places() throws Exception {
        List<Place> out = new ArrayList<>();
        for (JsonNode p : new ObjectMapper().readTree(new File("data/places/vung_tau.json")).path("places")) {
            List<Interest> tags = new ArrayList<>();
            p.path("interestTags").forEach(t -> Interest.parse(t.asText()).ifPresent(tags::add));
            out.add(new Place(UUID.nameUUIDFromBytes(p.path("name").asText().getBytes("UTF-8")), VUNG_TAU,
                    PlaceType.parse(p.path("type").asText()).orElseThrow(), p.path("name").asText(), null, tags,
                    List.of(), null, null, null,
                    p.path("rating").isNumber() ? new BigDecimal(p.path("rating").asText()) : null, null, null, "eval",
                    null));
        }
        return out;
    }

    private static AssistantModel.Request request(Case c, List<Place> chosen) {
        List<Turn> turns = new ArrayList<>();
        for (int i = 0; i < c.history().size(); i++) {
            turns.add(new Turn(i % 2 == 0, c.history().get(i)));
        }
        return new AssistantModel.Request(TODAY, LocalTime.of(9, 0), c.question(), turns, null,
                chosen.stream().map(p -> ReplyRunner.placeInput(p, NAMES)).toList(),
                new TripPlanning(null, NAMES, TODAY).input());
    }

    private static List<Place> chosen(Case c, List<Place> all) {
        List<String> said = new ArrayList<>();
        for (int i = 0; i < c.history().size(); i += 2) {
            said.add(c.history().get(i));
        }
        return PlaceRetrieval.select(c.question(), said, List.of(new PlaceRetrieval.DestinationPlaces("Vũng Tàu", all)),
                List.of(), AssistantRules.MAX_PLACES);
    }

    /** @return {@code null} khi đạt */
    static String problem(Case c, ReplyContent content, Map<UUID, Place> places) {
        if (content.reason() != null) {
            return "từ chối " + content.reason().value();
        }
        String text = content.text().toLowerCase(Locale.ROOT);
        if (ASKS_ARRIVAL.matcher(text).find() != c.arrival()) {
            return c.arrival() ? "không hỏi lại giờ tới" : "hỏi giờ tới";
        }
        if (c.guides() && (content.tripDraft() == null || content.tripDraft().destinations().size() != 1
                || !Integer.valueOf(3).equals(content.tripDraft().dayCount()))) {
            return "không gom được Vũng Tàu 3 ngày";
        }
        if (text.chars().filter(ch -> ch == '?').count() > 1) {
            return "hỏi hơn một câu";
        }
        List<Place> shown = content.suggestions().stream().map(s -> places.get(s.placeId())).toList();
        if (c.beach() && shown.stream().noneMatch(p -> p.interestTags().contains(Interest.BEACH))) {
            return "không gợi ý bãi biển";
        }
        return c.cafe() && shown.stream().noneMatch(p -> p.type() == PlaceType.DINING) ? "không gợi ý quán" : null;
    }

    @Test
    @Tag("live-assistant")
    void eval05_chat_live() throws Exception {
        AssistantModel model = new AiIntegrationConfig().assistantModel("real", System.getenv("GEMINI_API_KEY"),
                AssistantModelLiveEval.modelId(), new StandardEnvironment());
        List<Place> all = places();
        List<String> failed = new ArrayList<>();
        StringBuilder report = new StringBuilder("\nEVAL-05 hỏi chung\n");
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<List<Future<String>>> running = CASES.stream().map(c -> IntStream.range(0, REPEATS)
                    .mapToObj(i -> pool.submit(() -> ask(model, c, all))).toList()).toList();
            for (int i = 0; i < CASES.size(); i++) {
                Case c = CASES.get(i);
                StringBuilder lines = new StringBuilder();
                int passed = 0;
                for (Future<String> f : running.get(i)) {
                    passed += f.get().startsWith("đạt") ? 1 : 0;
                    lines.append("    ").append(f.get()).append('\n');
                }
                report.append(c.id()).append(' ').append(passed).append('/').append(REPEATS).append("  ")
                        .append(c.question()).append('\n').append(lines);
                if (passed < MIN_PASS) {
                    failed.add(c.id() + " " + passed + "/" + REPEATS);
                }
            }
        }
        System.out.println(report);
        assertThat(failed).as("cần ít nhất " + MIN_PASS + "/" + REPEATS).isEmpty();
    }

    private static String ask(AssistantModel model, Case c, List<Place> all) {
        List<Place> chosen = chosen(c, all);
        Map<UUID, Place> byId = chosen.stream().collect(Collectors.toMap(Place::id, Function.identity(), (x, y) -> x));
        try {
            ReplyContent content = ReplyJudge.judge(model.reply(request(c, chosen)), null, byId,
                    TODAY.atTime(9, 0), new TripPlanning(null, NAMES, TODAY));
            String problem = problem(c, content, byId);
            return (problem == null ? "đạt: " : "trượt (" + problem + "): ") + content.text() + content.suggestions()
                    .stream().map(s -> " [" + byId.get(s.placeId()).name() + "]").collect(Collectors.joining());
        } catch (AssistantModel.AssistantModelException e) {
            return "lỗi: " + e.getMessage();
        }
    }

    /** Bộ chấm bắt đúng những câu trả lời trong ảnh. */
    @Test
    void repliesFromScreenshot_fail_goodReplies_pass() throws Exception {
        List<Place> all = places();
        Map<UUID, Place> byId = all.stream().collect(Collectors.toMap(Place::id, Function.identity(), (a, b) -> a));
        Place beach = all.stream().filter(p -> p.interestTags().contains(Interest.BEACH)).findFirst().orElseThrow();
        Place cafe = all.stream().filter(p -> p.type() == PlaceType.DINING).findFirst().orElseThrow();

        assertThat(problem(CASES.get(0), answer("Chào bạn! Bạn dự kiến mấy giờ tới nơi?"), byId))
                .isEqualTo("hỏi giờ tới");
        assertThat(problem(CASES.get(0), answer(HELLO), byId)).isNull();
        assertThat(problem(CASES.get(1), answer("Mình đã ghi nhận chuyến đi của bạn."), byId))
                .isEqualTo("không gom được Vũng Tàu 3 ngày");
        assertThat(problem(CASES.get(3), answer("Mình gửi bạn vài quán nhé.", cafe), byId))
                .isEqualTo("không gợi ý bãi biển");
        assertThat(problem(CASES.get(3), answer("Mình gửi bạn vài nơi nhé.", beach, cafe), byId)).isNull();
        assertThat(problem(CASES.get(6), answer("Mình chưa tính được. Bạn dự kiến mấy giờ tới?"), byId)).isNull();
    }

    private static ReplyContent answer(String text, Place... places) {
        return new ReplyContent(null, text, java.util.Arrays.stream(places)
                .map(p -> new ReplyContent.Suggestion(p.id(), "Hợp")).toList(), null);
    }
}
