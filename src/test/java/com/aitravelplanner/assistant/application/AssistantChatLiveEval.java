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
    private static final int REPEATS = 5;
    private static final int MIN_PASS = 4;

    /**
     * @param history   câu của người dùng và La Cà xen kẽ, câu đầu là của người dùng
     * @param guides    phải chỉ sang màn lên lịch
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
        return new AssistantModel.Request(LocalDate.of(2026, 12, 31), LocalTime.of(9, 0), c.question(), turns, null,
                chosen.stream().map(p -> ReplyRunner.placeInput(p, Map.of(VUNG_TAU, "Vũng Tàu"))).toList());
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
        if (c.guides() && !text.contains("lên lịch với ai")) {
            return "không chỉ sang màn lên lịch";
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
                    LocalDate.of(2026, 12, 31).atTime(9, 0));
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
                .isEqualTo("không chỉ sang màn lên lịch");
        assertThat(problem(CASES.get(1), answer(GUIDE), byId)).isNull();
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
