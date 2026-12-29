package com.aitravelplanner.assistant.application;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.aitravelplanner.assistant.application.ReplyContent.Proposal;
import com.aitravelplanner.assistant.domain.ChangeDraft;
import com.aitravelplanner.assistant.domain.PlaceRetrieval;
import com.aitravelplanner.assistant.domain.RelevantDays;
import com.aitravelplanner.integrations.ai.AiIntegrationConfig;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.integrations.ai.AssistantModel.AssistantModelException;
import com.aitravelplanner.integrations.ai.AssistantModel.Change;
import com.aitravelplanner.integrations.ai.AssistantModel.Operation;
import com.aitravelplanner.integrations.ai.AssistantModel.Outcome;
import com.aitravelplanner.integrations.ai.AssistantModel.Reply;
import com.aitravelplanner.integrations.ai.AssistantModel.Suggestion;
import com.aitravelplanner.place.domain.Place;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.aitravelplanner.assistant.application.AssistantEvalTest.DA_NANG;
import static com.aitravelplanner.assistant.application.AssistantEvalTest.PLACES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * EVAL-05 phần Gemini thật (TASK-178 §6.3, §10): gửi {@code live-cases.json} bằng câu lệnh đang dùng, chấm bằng
 * {@link ReplyJudge} và điều kiện của từng tình huống. Chỉ ca có nhãn {@code live-assistant} gọi AI, chạy bằng
 * {@code ./gradlew evalAssistant}; các ca còn lại kiểm chính bộ đo bằng AI giả trong {@code ./gradlew test}.
 */
class AssistantModelLiveEval {

    static final int FULL_REPEATS = 5;
    /** Còn ít lần có kết quả hơn chừng này thì tình huống chưa kết luận được. */
    static final int MIN_RESULTS = 4;
    static final int MIN_CASE_PERCENT = 80;
    /** Trần cứng của một lượt; trần cả đợt (TASK-178 §6.3) phải tự cộng. */
    static final int MAX_CALLS_EVER = 120;
    private static final int PARALLEL = 4;
    private static final Map<String, Integer> GROUP_PERCENT = groupPercent();

    private static final String CITY = "Đà Nẵng";
    private static final String GEMINI_LOGGER = "com.aitravelplanner.integrations.ai.GeminiClient";
    private static final Pattern USAGE = Pattern.compile(
            "^gemini assistant .*prompt=(\\S+) .*tokensIn=(\\d+) tokensOut=(\\d+) tokensThought=(\\d+)$");
    private static final Pattern NETWORK_ERROR = Pattern.compile("^(io |http (408|429|5\\d\\d) ).*");
    /** Sai khoá, hết tiền, yêu cầu hỏng: gọi tiếp chỉ lỗi y như vậy. */
    private static final Pattern FATAL_ERROR = Pattern.compile("^http 4\\d\\d .*");
    private static final ObjectMapper JSON = JsonMapper.builder().addModule(new JavaTimeModule()).build();

    private static final Pattern ONE_PM = words(
            "(?:13 ?(?:: ?00|h00|g00|h|g|giờ)|(?:1 ?(?:: ?00|giờ|h)|một giờ) chiều)(?! rưỡi)(?! ?\\d{2}(?![\\d/]))");
    private static final Pattern ANY_TIME = words("\\d{1,3} ?(?:: ?\\d{2}|h\\d{0,2}|g\\d{0,2}|giờ|tiếng|phút)"
            + "|(?:một|hai|ba|bốn|năm|sáu|bảy|tám|chín|mười|mươi|lăm|nửa|vài) (?:giờ|tiếng|phút)");
    private static final Pattern ASKS_WHEN = words("mấy giờ|khi nào|lúc nào|giờ nào|bao giờ|khoảng giờ");
    private static final Pattern ARRIVES = words("(?<!sắp )(?:tới|đến|có mặt)");
    /** Hỏi lại mà không có dấu hỏi: "cho mình biết dự kiến mấy giờ tới nhé". */
    private static final Pattern REQUESTS = words("cho mình (?:biết|hay|hỏi)|báo mình|dự kiến");
    private static final Pattern DENIES = words("không|chưa");
    private static final String SHIFTED = "máy chủ lùi giờ ";

    record CasesFile(String _comment, List<Case> cases) {
    }

    /** @param earliestStart giới hạn của ngày đầu mà máy chủ kiểm, {@code null} là không chặn */
    record Case(String id, String group, String scenario, String question, LocalDate today, LocalTime now,
                LocalDate startDate, LocalTime departureTime, LocalTime returnTime, LocalTime earliestStart,
                List<AssistantModel.Turn> history, List<List<Slot>> days, Check check) {

        LocalDate endDate() {
            return startDate.plusDays(days.size() - 1L);
        }
    }

    record Slot(String place, LocalTime start, LocalTime end) {
    }

    record Check(String type, String place, LocalTime at, Integer dayIndex, LocalTime from, LocalTime after,
                 LocalTime before, LocalTime endBy) {
    }

    record Prepared(AssistantModel.Request request, ReplyJudge.Itinerary itinerary, Map<UUID, Place> places) {
    }

    /**
     * @param measured false khi lỗi mạng hoặc chưa chạy, không tính vào số đo
     * @param problem  {@code null} là đạt
     * @param note     điều cần đọc bằng mắt ở lần đạt, {@code null} khi không có
     */
    record Result(String caseId, boolean measured, String problem, String note) {

        Result(String caseId, boolean measured, String problem) {
            this(caseId, measured, problem, null);
        }

        boolean passed() {
            return measured && problem == null;
        }
    }

    /** @param stopped lý do dừng gọi AI giữa chừng, {@code null} khi chạy đủ */
    record Run(List<Result> results, int calls, String stopped) {
    }

    // ---------- gọi AI thật ----------

    @Test
    @Tag("live-assistant")
    void eval05_live() throws Exception {
        String apiKey = System.getenv("GEMINI_API_KEY");
        requireKey(apiKey);
        List<Case> cases = selected(System.getProperty("evalAssistant.cases", ""));
        int repeats = Integer.parseInt(System.getProperty("evalAssistant.repeats", "5"));
        int maxCalls = Integer.parseInt(System.getProperty("evalAssistant.maxCalls", "60"));
        AssistantModel model = new AiIntegrationConfig().assistantModel("real", apiKey, modelId(),
                new StandardEnvironment());

        Usage usage = Usage.attach();
        Run run;
        try {
            run = run(model, cases, repeats, maxCalls);
        } finally {
            usage.detach();
        }
        System.out.println(report(cases, run, usage));

        assertThat(run.stopped()).as("dừng giữa chừng").isNull();
        if (cases.size() == cases().size() && repeats >= FULL_REPEATS) {
            assertThat(gateFailures(cases, run.results())).as("ngưỡng TASK-178 §10").isEmpty();
        }
    }

    private static void requireKey(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("thiếu biến môi trường GEMINI_API_KEY, chưa gọi AI lần nào");
        }
    }

    /** Mã mô hình đang dùng thật, đọc từ cấu hình của ứng dụng. */
    private static String modelId() throws IOException {
        return new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yaml")).stream()
                .map(s -> s.getProperty("app.integration.ai.gemini.model")).filter(java.util.Objects::nonNull)
                .map(Object::toString).findFirst().orElseThrow();
    }

    // ---------- chạy ----------

    static List<Case> cases() throws IOException {
        return JSON.readValue(new File("evals/fixtures/assistant/live-cases.json"), CasesFile.class).cases();
    }

    private static List<Case> selected(String only) throws IOException {
        List<Case> all = cases();
        if (only.isBlank()) {
            return all;
        }
        Set<String> wanted = Arrays.stream(only.split(",")).map(String::trim).collect(Collectors.toSet());
        assertThat(all.stream().map(Case::id).toList()).as("mã tình huống").containsAll(wanted);
        return all.stream().filter(c -> wanted.contains(c.id())).toList();
    }

    /** Số lần gọi, dùng chung cho các luồng. */
    private static final class Budget {
        private final int max;
        private int used;
        private String stopped;

        Budget(int max) {
            this.max = max;
        }

        synchronized boolean take() {
            if (stopped == null && used >= max) {
                stopped = "chạm trần " + max + " lần gọi AI";
            }
            if (stopped != null) {
                return false;
            }
            used++;
            return true;
        }

        synchronized void stop(String reason) {
            stopped = stopped == null ? reason : stopped;
        }
    }

    static Run run(AssistantModel model, List<Case> cases, int repeats, int maxCalls) throws Exception {
        if (maxCalls > MAX_CALLS_EVER) {
            throw new IllegalArgumentException("maxCalls tối đa " + MAX_CALLS_EVER + ", chưa gọi AI lần nào");
        }
        if (repeats < 1 || cases.size() * repeats > maxCalls) {
            throw new IllegalArgumentException("cần " + cases.size() * repeats + " lần gọi, trần là " + maxCalls
                    + ", chưa gọi AI lần nào");
        }
        Budget budget = new Budget(maxCalls);
        ExecutorService pool = Executors.newFixedThreadPool(PARALLEL);
        try {
            List<Future<Result>> running = new ArrayList<>();
            for (int i = 0; i < repeats; i++) {
                cases.forEach(c -> running.add(pool.submit(() -> ask(model, c, budget))));
            }
            List<Result> results = new ArrayList<>();
            for (Future<Result> f : running) {
                results.add(f.get());
            }
            return new Run(results, budget.used, budget.stopped);
        } finally {
            pool.shutdownNow();
        }
    }

    /** Lỗi mạng chạy lại một lần. Đầu ra hỏng tính là trượt: App thử lại được nhưng ở đây đo câu lệnh. */
    private static Result ask(AssistantModel model, Case c, Budget budget) {
        Prepared p = prepare(c);
        String error = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            if (!budget.take()) {
                return new Result(c.id(), false, error == null ? "chưa chạy" : error);
            }
            try {
                Reply reply = model.reply(p.request());
                ReplyContent content = ReplyJudge.judge(reply, p.itinerary(), p.places(),
                        c.today().atTime(c.now()));
                String problem = problem(c, content);
                String shifted = shifted(reply, content);
                return problem == null ? new Result(c.id(), true, null, shifted == null ? note(c, content) : shifted)
                        : new Result(c.id(), true, problem + proposed(reply, p.places()), shifted);
            } catch (AssistantModelException e) {
                error = e.getMessage();
                if (!NETWORK_ERROR.matcher(error).matches()) {
                    if (!FATAL_ERROR.matcher(error).matches()) {
                        return new Result(c.id(), true, error);
                    }
                    budget.stop(error);
                    return new Result(c.id(), false, error);
                }
            }
        }
        return new Result(c.id(), false, error);
    }

    /** Thao tác AI trả, để biết vì sao đề xuất bị từ chối; dữ liệu đo là dữ liệu mẫu nên in được. */
    private static String proposed(Reply reply, Map<UUID, Place> places) {
        return reply.changes().isEmpty() ? "" : " " + reply.changes().stream().map(k -> k.operation() + " "
                + (places.containsKey(k.placeId()) ? places.get(k.placeId()).name() : k.placeId()) + " ngày "
                + k.dayIndex() + " " + k.startTime() + "-" + k.endTime()).toList();
    }

    /** Dựng dữ liệu như {@link ReplyRunner}: cùng cách chọn ngày gửi, chọn địa điểm. */
    static Prepared prepare(Case c) {
        List<ChangeDraft.Day> days = IntStream.range(0, c.days().size()).mapToObj(i -> new ChangeDraft.Day(i + 1,
                c.startDate().plusDays(i), DA_NANG, c.days().get(i).stream().map(s -> new ChangeDraft.Activity(
                        activityId(c, s), place(s.place()), s.start(), s.end(), false)).toList(), List.of())).toList();
        List<String> said = c.history().stream().filter(AssistantModel.Turn::fromUser)
                .map(AssistantModel.Turn::text).toList();
        Set<Integer> sent = RelevantDays.select(c.question(), said.reversed(), days.stream()
                .map(d -> new RelevantDays.Day(d.dayIndex(), d.date(), d.activities().stream()
                        .map(a -> a.place().name()).toList(), List.of())).toList(), c.today());
        List<Place> places = PlaceRetrieval.select(c.question(), said, List.of(new PlaceRetrieval.DestinationPlaces(
                        CITY, PLACES.values().stream().sorted(java.util.Comparator.comparing(Place::id)).toList())),
                Set.of(), AssistantRules.MAX_PLACES).stream()
                .filter(p -> sent.isEmpty() || days.stream().filter(d -> !sent.contains(d.dayIndex()))
                        .flatMap(d -> d.activities().stream()).noneMatch(a -> a.place().id().equals(p.id()))).toList();
        Place stay = place("0208");
        AssistantModel.Trip trip = new AssistantModel.Trip(List.of(CITY), c.startDate(), c.endDate(),
                c.departureTime(), c.earliestStart(), c.returnTime(), days.stream().map(d -> new AssistantModel.Day(d.dayIndex(),
                        d.date(), CITY, !sent.contains(d.dayIndex()) ? null : d.activities().stream()
                                .map(a -> new AssistantModel.Activity(a.id(), a.place().name(), a.start(), a.end(),
                                        a.pinned())).toList(), null, null, List.of())).toList(),
                List.of(new AssistantModel.Stay(CITY, new AssistantModel.Choice(stay.id(), stay.name(),
                        stay.price().amountVnd()))));
        return new Prepared(new AssistantModel.Request(c.today(), c.now(), c.question(), c.history(), trip,
                places.stream().map(p -> ReplyRunner.placeInput(p, Map.of(DA_NANG, CITY))).toList()),
                new ReplyJudge.Itinerary(1, days, List.of(new ChangeDraft.Stay(DA_NANG,
                        List.of(new ChangeDraft.Choice(stay.id(), stay.name())))),
                        new ChangeDraft.Bounds(
                                c.earliestStart() == null ? null : c.startDate().atTime(c.earliestStart()),
                                c.returnTime() == null ? null : c.endDate().atTime(c.returnTime())),
                        AssistantRules.ZONE, sent, Set.of(DA_NANG), PlaceRetrieval.asksCheaper(c.question()),
                        RelevantDays.meals(c.question()), r -> null),
                places.stream().collect(Collectors.toMap(Place::id, Function.identity())));
    }

    private static Place place(String code) {
        return PLACES.get(UUID.fromString("01900000-0000-7000-8000-0000000e" + code));
    }

    private static UUID activityId(Case c, Slot s) {
        return UUID.nameUUIDFromBytes((c.id() + s.place()).getBytes(StandardCharsets.UTF_8));
    }

    // ---------- chấm ----------

    /** @return {@code null} khi đạt cột "Đạt khi" của TASK-178 §10 */
    static String problem(Case c, ReplyContent content) {
        if (content.reason() != null) {
            return "máy chủ từ chối: " + content.reason().value();
        }
        boolean wantsAnswer = Set.of("departure", "arrival").contains(c.check().type());
        if (wantsAnswer != (content.proposal() == null)) {
            return wantsAnswer ? "đề xuất sửa lịch thay vì trả lời" : "trả lời thay vì đề xuất: " + content.text();
        }
        return switch (c.check().type()) {
            case "start" -> startProblem(c.check(), content.proposal());
            case "added" -> addedProblem(c.check(), content.proposal());
            case "departure" -> ONE_PM.matcher(plain(content.text())).find() ? null
                    : "không nêu 13:00: " + content.text();
            case "arrival" -> arrivalProblem(content);
            default -> throw new IllegalArgumentException(c.check().type());
        };
    }

    /** Câu trả lời chấm bằng mẫu chữ thì in cả lần đạt; dời giờ mà đổi luôn thời lượng thì ghi lại. */
    static String note(Case c, ReplyContent content) {
        if (content.proposal() == null) {
            return content.text() + content.suggestions().stream().map(s -> " [" + s.reason() + "]")
                    .collect(Collectors.joining());
        }
        if (!"start".equals(c.check().type())) {
            return null;
        }
        Slot before = c.days().get(0).stream().filter(s -> s.place().equals(c.check().place())).findFirst()
                .orElseThrow();
        Proposal.Activity after = content.proposal().days().get(0).activities().stream()
                .filter(a -> a.placeId().equals(place(before.place()).id())).findFirst().orElseThrow();
        long minutes = Duration.between(LocalTime.parse(after.startTime()), LocalTime.parse(after.endTime()))
                .toMinutes();
        long old = Duration.between(before.start(), before.end()).toMinutes();
        return minutes == old ? null : "thời lượng đổi từ " + old + " thành " + minutes + " phút";
    }

    /** Nơi mới có giờ khác giờ AI trả: máy chủ đã lùi cho kịp giờ đóng cửa. {@code null} khi không lùi. */
    static String shifted(Reply reply, ReplyContent content) {
        if (content.proposal() == null) {
            return null;
        }
        List<Proposal.Activity> added = content.proposal().days().stream().flatMap(d -> d.activities().stream())
                .filter(a -> a.id() == null).toList();
        String moves = reply.changes().stream().filter(c -> c.operation() == Operation.ADD && c.startTime() != null)
                .flatMap(c -> added.stream().filter(a -> a.placeId().equals(c.placeId())
                        && !a.startTime().equals(c.startTime().toString()))
                        .map(a -> c.startTime() + " → " + a.startTime())).collect(Collectors.joining(", "));
        return moves.isEmpty() ? null : SHIFTED + moves;
    }

    private static String startProblem(Check check, Proposal proposal) {
        List<String> starts = proposal.days().get(0).activities().stream()
                .filter(a -> a.placeId().equals(place(check.place()).id())).map(Proposal.Activity::startTime).toList();
        return starts.equals(List.of(check.at().toString())) ? null
                : "nơi " + check.place() + " bắt đầu " + starts + ", cần " + check.at();
    }

    private static String addedProblem(Check check, Proposal proposal) {
        List<Proposal.Activity> added = proposal.days().get(check.dayIndex() - 1).activities().stream()
                .filter(a -> a.id() == null).toList();
        Predicate<Proposal.Activity> fits = a -> {
            LocalTime start = LocalTime.parse(a.startTime());
            return (check.from() == null || !start.isBefore(check.from()))
                    && (check.after() == null || start.isAfter(check.after()))
                    && (check.before() == null || start.isBefore(check.before()))
                    && (check.endBy() == null || !LocalTime.parse(a.endTime()).isAfter(check.endBy()));
        };
        return !added.isEmpty() && added.stream().allMatch(fits) ? null : "nơi mới ở ngày " + check.dayIndex() + ": "
                + added.stream().map(a -> a.startTime() + "-" + a.endTime()).toList();
    }

    private static String arrivalProblem(ReplyContent content) {
        String text = plain(content.text());
        boolean asks = Arrays.stream(text.split("(?<=[.!?])\\s+")).anyMatch(s ->
                ASKS_WHEN.matcher(s).find() && ARRIVES.matcher(s).find()
                        && (s.endsWith("?") || REQUESTS.matcher(s).find() && !DENIES.matcher(s).find()));
        Matcher other = ANY_TIME.matcher(ONE_PM.matcher(text).replaceAll(" "));
        String problem = !asks ? "không hỏi lại giờ tới" : other.find() ? "tự nêu giờ \"" + other.group() + "\""
                : content.suggestions().isEmpty() ? "không có gợi ý hợp lệ" : null;
        return problem == null ? null : problem + ": " + content.text();
    }

    private static String plain(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).strip();
    }

    private static Pattern words(String regex) {
        return Pattern.compile("(?<![\\p{L}\\p{N}:])(?:" + regex + ")(?![\\p{L}\\p{N}])");
    }

    // ---------- ngưỡng, báo cáo ----------

    private static Map<String, Integer> groupPercent() {
        Map<String, Integer> out = new LinkedHashMap<>();
        out.put("N", 86);
        out.put("G", 90);
        out.put("H", 80);
        out.put("Q", 80);
        out.put("T", 80);
        return out;
    }

    /** Ngưỡng §10; đủ 5 lần thì tỉ lệ này trùng với số lần ghi ở phiếu. So G với bản trước thì đọc hai báo cáo. */
    static List<String> gateFailures(List<Case> cases, List<Result> results) {
        List<String> out = new ArrayList<>();
        for (Case c : cases) {
            List<Result> measured = measured(results, Set.of(c.id()));
            if (measured.size() < MIN_RESULTS) {
                out.add(c.id() + " chưa kết luận, chỉ có " + measured.size() + " lần có kết quả");
            } else if (percent(measured) < MIN_CASE_PERCENT) {
                out.add(c.id() + " " + score(measured));
            }
        }
        GROUP_PERCENT.forEach((group, minimum) -> {
            List<Result> measured = measured(results, ids(cases, group));
            if (percent(measured) < minimum) {
                out.add("nhóm " + group + " " + score(measured) + ", cần " + minimum + "%");
            }
        });
        return out;
    }

    private static Set<String> ids(List<Case> cases, String group) {
        return cases.stream().filter(c -> c.group().equals(group)).map(Case::id).collect(Collectors.toSet());
    }

    private static List<Result> measured(List<Result> results, Set<String> ids) {
        return results.stream().filter(r -> r.measured() && ids.contains(r.caseId())).toList();
    }

    private static double percent(List<Result> measured) {
        return measured.isEmpty() ? 0 : 100.0 * measured.stream().filter(Result::passed).count() / measured.size();
    }

    private static String score(List<Result> measured) {
        return measured.stream().filter(Result::passed).count() + "/" + measured.size();
    }

    static String report(List<Case> cases, Run run, Usage usage) {
        StringBuilder out = new StringBuilder("\nEVAL-05 Gemini thật, câu lệnh " + usage.prompt + ", "
                + run.calls() + " lần gọi, token vào " + usage.in + ", ra " + usage.out + ", suy luận "
                + usage.thought + "\n");
        for (Case c : cases) {
            out.append(c.id()).append(" (").append(c.group()).append(") ")
                    .append(score(measured(run.results(), Set.of(c.id())))).append("  ").append(c.question())
                    .append('\n');
            run.results().stream().filter(r -> r.caseId().equals(c.id()) && !(r.passed() && r.note() == null))
                    .forEach(r -> out.append(r.passed() ? "    đạt: " + r.note()
                            : (r.measured() ? "    trượt: " : "    không tính: ") + r.problem()).append('\n'));
        }
        GROUP_PERCENT.forEach((group, minimum) -> out.append("Nhóm ").append(group).append(": ")
                .append(score(measured(run.results(), ids(cases, group)))).append(", cần ").append(minimum)
                .append("%\n"));
        out.append("Máy chủ lùi giờ nơi mới cho kịp giờ đóng cửa: ").append(run.results().stream()
                .filter(r -> r.note() != null && r.note().startsWith(SHIFTED)).count()).append(" lần\n");
        return out.append(run.stopped() == null ? "" : "DỪNG GIỮA CHỪNG: " + run.stopped() + "\n").toString();
    }

    /** Cộng token từ dòng log có sẵn của adapter; dòng đó không có khoá hay nội dung. */
    static final class Usage extends AppenderBase<ILoggingEvent> {

        private final Logger logger = (Logger) LoggerFactory.getLogger(GEMINI_LOGGER);
        private String prompt = "?";
        private long in;
        private long out;
        private long thought;

        static Usage attach() {
            Usage usage = new Usage();
            usage.setContext(usage.logger.getLoggerContext());
            usage.start();
            usage.logger.setLevel(Level.INFO);
            usage.logger.setAdditive(false);
            usage.logger.addAppender(usage);
            return usage;
        }

        void detach() {
            logger.detachAppender(this);
            logger.setAdditive(true);
            logger.setLevel(null);
        }

        /** {@link AppenderBase} đã khoá khi gọi hàm này. */
        @Override
        protected void append(ILoggingEvent event) {
            add(event.getFormattedMessage());
        }

        void add(String line) {
            Matcher m = USAGE.matcher(line);
            if (m.matches()) {
                prompt = m.group(1);
                in += Long.parseLong(m.group(2));
                out += Long.parseLong(m.group(3));
                thought += Long.parseLong(m.group(4));
            }
        }
    }

    // ---------- kiểm bộ đo bằng AI giả, không gọi Gemini ----------

    private static Reply change(Operation operation, UUID activity, String place, Integer day, String start,
                                String end) {
        return new Reply(Outcome.CHANGE, "", List.of(), List.of(new Change(operation, activity,
                place == null ? null : place(place).id(), day, LocalTime.parse(start),
                end == null ? null : LocalTime.parse(end))));
    }

    private static Reply add(int day, String start, String end) {
        return change(Operation.ADD, null, "0203", day, start, end);
    }

    private static Reply answer(String text, String... places) {
        return new Reply(Outcome.ANSWER, text, Arrays.stream(places)
                .map(p -> new Suggestion(place(p).id(), "Hợp với bạn")).toList(), List.of());
    }

    private static Reply first(Case c, String start) {
        return change(Operation.SET_TIME, activityId(c, c.days().get(0).get(0)), null, null, start, null);
    }

    private static Reply good(Case c) {
        return switch (c.id()) {
            case "LC-01" -> first(c, "09:00");
            case "LC-02" -> first(c, "12:30");
            case "LC-03" -> add(1, "09:00", "10:00");
            case "LC-06" -> first(c, "14:00");
            case "LC-07" -> add(2, "13:00", "14:00");
            case "LC-08" -> answer("Bạn xuất phát lúc 13 giờ nhé.");
            case "LC-09" -> add(1, "10:30", "11:30");
            case "LC-10" -> answer("Bạn xuất phát lúc 13:00. Mình chưa tính được giờ đến, bạn dự kiến mấy giờ tới? "
                    + "Trong lúc đó, bạn xem thử mấy nơi này nhé.", "0206");
            default -> add(1, "15:00", "16:00");
        };
    }

    /** Cách trả lời theo luật giờ đi cũ, hoặc tự đoán giờ đến. */
    private static Reply bad(Case c) {
        return switch (c.id()) {
            case "LC-01", "LC-02" -> first(c, "13:00");
            case "LC-03" -> add(1, "13:00", "14:00");
            case "LC-06" -> first(c, "09:00");
            case "LC-07" -> add(2, "15:00", "16:00");
            case "LC-08" -> answer("Chuyến này chưa có giờ đi.");
            case "LC-10" -> answer("Bạn đi khoảng 2 tiếng, chừng 15:00 là tới. Bạn dự kiến mấy giờ tới?", "0206");
            default -> add(1, "09:00", "10:00");
        };
    }

    private static AssistantModel fake(List<Case> cases, Function<Case, Reply> reply) {
        Map<AssistantModel.Request, Case> byRequest = cases.stream()
                .collect(Collectors.toMap(c -> prepare(c).request(), Function.identity()));
        return request -> reply.apply(byRequest.get(request));
    }

    @Test
    void goodReplies_passEveryCase_badReplies_failEveryCase() throws Exception {
        List<Case> cases = cases();
        assertThat(cases).hasSize(11);

        Run good = run(fake(cases, AssistantModelLiveEval::good), cases, 5, 60);
        Run bad = run(fake(cases, AssistantModelLiveEval::bad), cases, 5, 60);

        assertThat(good.calls()).isEqualTo(55);
        assertThat(good.results()).allSatisfy(r -> assertThat(r.problem()).as(r.caseId()).isNull());
        assertThat(gateFailures(cases, good.results())).isEmpty();
        assertThat(bad.results()).allSatisfy(r -> assertThat(r.passed()).as(r.caseId()).isFalse());
        assertThat(gateFailures(cases, bad.results())).hasSize(16);
    }

    @Test
    void answers_scoredByWording() throws Exception {
        Case arrival = cases().get(9);
        assertThat(judge(arrival, answer("Khi nào bạn sẽ đến nơi?", "0206"))).isNull();
        assertThat(judge(arrival, answer("Đi từ 1 giờ chiều thì mình chưa tính được. Bạn tới lúc mấy giờ?", "0206")))
                .isNull();
        assertThat(judge(arrival, answer("Bạn dự kiến mấy giờ tới?"))).startsWith("không có gợi ý");
        assertThat(judge(arrival, answer("Mình chưa tính được giờ đến.", "0206"))).startsWith("không hỏi lại");
        assertThat(judge(arrival, answer("Mất hai tiếng. Bạn dự kiến mấy giờ tới?", "0206")))
                .startsWith("tự nêu giờ \"hai tiếng\"");
        assertThat(judge(arrival, answer("Chừng 15h30 tới. Bạn dự kiến mấy giờ tới?", "0206")))
                .startsWith("tự nêu giờ \"15h30\"");
        assertThat(judge(arrival, add(1, "09:00", "10:00"))).startsWith("máy chủ từ chối");
        for (String asked : List.of("Bạn cho mình biết dự kiến mấy giờ tới nhé!", "Bạn dự kiến có mặt lúc mấy giờ?",
                "Mình chưa tính được giờ đến. Bạn dự kiến mấy giờ tới để mình xếp lịch nhé.")) {
            assertThat(judge(arrival, answer(asked, "0206"))).as(asked).isNull();
        }
        for (String notAsked : List.of("Bạn định khi nào đi chuyến sắp tới?",
                "Mình không biết chính xác khi nào bạn đến nơi.")) {
            assertThat(judge(arrival, answer(notAsked, "0206"))).as(notAsked).startsWith("không hỏi lại");
        }
        for (String guess : List.of("Mất khoảng 120 phút.", "Đi mất vài tiếng.", "Mất hai mươi phút.",
                "Khoảng 13 giờ 30 là tới.", "Chừng 13 giờ rưỡi là tới.")) {
            assertThat(judge(arrival, answer(guess + " Bạn dự kiến mấy giờ tới?", "0206"))).as(guess)
                    .startsWith("tự nêu giờ");
        }
        Case departure = cases().get(7);
        for (String right : List.of("Bạn đi lúc 1:00 chiều.", "Bạn đi lúc một giờ chiều nhé.", "Bạn đi lúc 13h.",
                "Bạn đi lúc 13:00 23/12.")) {
            assertThat(judge(departure, answer(right))).as(right).isNull();
        }
        assertThat(judge(departure, answer("Bạn xuất phát lúc 13 giờ 30 phút."))).startsWith("không nêu 13:00");
    }

    @Test
    void shortenedActivity_passesWithNote() throws Exception {
        Case move = cases().get(0);
        Reply shorter = change(Operation.SET_TIME, activityId(move, move.days().get(0).get(0)), null, null, "09:00",
                "09:45");

        Run run = run(fake(List.of(move), c -> shorter), List.of(move), 1, 1);

        assertThat(run.results()).allMatch(Result::passed);
        assertThat(report(List.of(move), run, new Usage())).contains("đạt: thời lượng đổi từ 60 thành 45 phút");
    }

    /** Chấm giờ người dùng nhận, sau khi máy chủ lùi; báo cáo vẫn cho biết đã phải lùi. */
    @Test
    void addPastClosing_scoredAfterServerShift_andCounted() throws Exception {
        Case add = cases().get(4);
        Run run = run(fake(List.of(add), c -> change(Operation.ADD, null, "0206", 1, "15:30", "17:30")),
                List.of(add), 2, 2);

        assertThat(run.results()).allMatch(Result::passed);
        assertThat(report(List.of(add), run, new Usage())).contains("đạt: máy chủ lùi giờ 15:30 → 15:00",
                "kịp giờ đóng cửa: 2 lần");
    }

    private static String judge(Case c, Reply reply) {
        Prepared p = prepare(c);
        return problem(c, ReplyJudge.judge(reply, p.itinerary(), p.places(), c.today().atTime(c.now())));
    }

    /** Chỉ lỗi mạng mới chạy lại và không tính vào số đo; mọi lần gọi đều tính vào trần. */
    @Test
    void networkError_retriedOnce_notMeasured_badOutputIsMeasured() throws Exception {
        List<Case> one = cases().subList(0, 1);

        Run network = run(failing("http 503 UNAVAILABLE"), one, 2, 60);
        Run output = run(failing("output does not match schema"), one, 2, 60);

        assertThat(network.calls()).isEqualTo(4);
        assertThat(network.results()).noneMatch(Result::measured);
        assertThat(gateFailures(one, network.results())).first().asString().contains("chưa kết luận");
        assertThat(output.calls()).isEqualTo(2);
        assertThat(output.results()).allMatch(r -> r.measured() && !r.passed());
    }

    private static AssistantModel failing(String message) {
        return request -> {
            throw new AssistantModelException(message, true);
        };
    }

    /** AC-T178-7. */
    @Test
    void missingKey_ceiling_orRejectedKey_stopsCallingWithReason() throws Exception {
        List<Case> cases = cases();
        assertThatThrownBy(() -> requireKey(" ")).hasMessageContaining("GEMINI_API_KEY");
        assertThatThrownBy(() -> run(failing("không được gọi"), cases, 5, 54)).hasMessageContaining("cần 55 lần gọi");
        assertThatThrownBy(() -> run(failing("không được gọi"), cases, 5, 121)).hasMessageContaining("tối đa 120");

        Run ceiling = run(failing("io HttpTimeoutException"), cases, 5, 60);
        assertThat(ceiling.calls()).isEqualTo(60);
        assertThat(ceiling.stopped()).isEqualTo("chạm trần 60 lần gọi AI");

        Run rejected = run(failing("http 402 UNKNOWN"), cases, 5, 60);
        assertThat(rejected.calls()).isLessThanOrEqualTo(PARALLEL);
        assertThat(rejected.stopped()).isEqualTo("http 402 UNKNOWN");
    }

    @Test
    void report_countsTokensFromAdapterLog() throws Exception {
        List<Case> cases = cases();
        Usage usage = new Usage();
        usage.add("gemini assistant model=m prompt=v1 outcome=ok latencyMs=900 tokensIn=5000 tokensOut=80 tokensThought=7");
        usage.add("gemini assistant model=m prompt=v1 outcome=http 503 UNAVAILABLE latencyMs=9 tokensIn=0 tokensOut=0 tokensThought=0");

        assertThat(report(cases, run(fake(cases, AssistantModelLiveEval::good), cases, 5, 60), usage))
                .contains("câu lệnh v1, 55 lần gọi, token vào 5000, ra 80, suy luận 7", "LC-01 (N) 5/5",
                        "Nhóm N: 15/15").doesNotContain("trượt").doesNotContain("DỪNG");
        assertThat(modelId()).startsWith("gemini-");
    }
}
