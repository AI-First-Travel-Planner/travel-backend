package com.aitravelplanner.planner.application;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.ai.AiIntegrationConfig;
import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.places.PlaceSource;
import com.aitravelplanner.place.application.PlaceFile;
import com.aitravelplanner.place.application.PlaceLoadService;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.persistence.DbPlaceSource;
import com.aitravelplanner.place.persistence.PlaceStore;
import com.aitravelplanner.planner.application.PlanOutcomeScorer.Outcome;
import com.aitravelplanner.planner.application.PlanOutcomeScorer.Tally;
import com.aitravelplanner.planner.application.PlanOutcomeScorer.Tracked;
import com.aitravelplanner.planner.application.PlannerOutputScorer.Metric;
import com.aitravelplanner.planner.application.PlannerOutputScorer.Score;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.domain.Destination;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVAL-06 (TASK-116): gọi Gemini thật cho {@code evals/eval-06/cases.json}, chấm từng lần gọi bằng
 * {@link PlannerOutputScorer}. Chỉ chạy bằng {@code ./gradlew evalAi}; nhãn {@code live-ai} bị loại khỏi
 * {@code ./gradlew test}. Pipeline chạy không có dịch vụ tuyến nên không gọi Vietmap.
 *
 * <p>Mỗi lượt còn chấm lịch cuối cùng bằng {@link PlanOutcomeScorer}, với bù từ danh mục tắt rồi bật trên cùng đầu ra AI
 * (TASK-139 §10). {@code -Preplay=<lượt>} chấm lại lượt đã lưu, không gọi AI.
 */
@Tag("live-ai")
@WebLayerTest
class PlannerModelLiveEval {

    static final double WELL_FORMED_GATE = 0.98;
    /** Số lần gọi trượt {@code ids_valid} nhiều nhất trong một lượt (TASK-117 §10). */
    static final int MAX_IDS_INVALID_CALLS = 1;
    static final int MAX_PARALLEL = 4;
    /** Một lượt pipeline gọi AI nhiều nhất chừng này lần (NFR-AI-03). */
    static final int MAX_CALLS_PER_RUN = 2;
    /** Lần đầu và một lần chạy lại khi gặp lỗi mạng. */
    static final int MAX_ATTEMPTS = 2;
    /** Thiếu nhiều hơn chừng này lượt thì chưa kết luận (TASK-139 §10). */
    static final int MAX_MISSING_RUNS = 3;

    private static final Path EVAL_DIR = Path.of("evals", "eval-06");
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String GEMINI_LOGGER = "com.aitravelplanner.integrations.ai.GeminiClient";
    private static final Pattern USAGE = Pattern.compile(
            "^gemini planner .*latencyMs=(\\d+) tokensIn=(\\d+) tokensOut=(\\d+) tokensThought=(\\d+)$");
    private static final Pattern UUID_TEXT = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final ObjectMapper JSON = JsonMapper.builder().addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();

    record CasesFile(String _comment, List<Case> cases) {
    }

    record Case(String id, String group, String scenario, LocalDate startDate, LocalDate endDate,
                LocalDateTime createdAtLocal, List<String> destinations, Integer travelerCount, long budgetVnd,
                LocalTime departureTime, LocalTime returnTime, List<String> interests, String preferredTransport,
                String intercityTransport, List<RetainedRef> retained, NameOverride placeNameOverride) {
    }

    record RetainedRef(LocalDate date, String sourceRef, LocalTime startTime, LocalTime endTime) {
    }

    record NameOverride(String sourceRef, String name) {
    }

    /** Lấy từ dòng log có sẵn của adapter. */
    record Usage(long latencyMs, int tokensIn, int tokensOut, int tokensThought) {
    }

    /** @param round 1 = lần gọi đầu (gồm cả gọi lại khi lỗi), 2 = lần gọi thêm có {@code previousOptions} */
    record Call(String caseId, int repeat, int attempt, int seq, int round, boolean passed, Map<String, Boolean> metrics,
                List<String> problems, String error, Usage usage, PlannerModel.PlannerResponse output) {
    }

    /**
     * @param outcome {@code n phương án} hoặc lý do pipeline không ra phương án
     * @param crashed pipeline ném lỗi ngoài dự kiến
     * @param attempt 2 khi chạy lại vì lỗi mạng
     * @param plans   lịch cuối cùng; {@code null} khi lượt gặp lỗi mạng nên không chấm lịch
     */
    record RunResult(String caseId, int repeat, int attempt, String outcome, boolean crashed, List<Call> calls,
                     Plans plans) {

        boolean hasNetworkError() {
            return calls.stream().anyMatch(c -> PlanOutcomeScorer.isNetworkError(c.error()));
        }
    }

    /** Lịch cuối cùng của một lượt, bù từ danh mục tắt và bật, cùng đầu ra AI. */
    record Plans(String caseId, int repeat, boolean secondCall, List<PlanOutcomeScorer.Option> fillOff,
                 List<PlanOutcomeScorer.Option> fillOn, Outcome scoreFillOff, Outcome scoreFillOn,
                 Tracked trackedFillOff, Tracked trackedFillOn) {
    }

    @Autowired
    PlaceLoadService loader;
    @Autowired
    PlaceStore store;
    @Autowired
    DestinationService destinations;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    Environment environment;
    @Value("${app.integration.ai.gemini.model}")
    String modelId;
    @Value("${app.planner.unknown-leg-buffer-minutes:15}")
    int bufferMinutes;
    @Value("${app.planner.ai-retry-delay-ms:2000}")
    long retryDelayMillis;

    private final Map<String, Destination> destinationByCode = new HashMap<>();
    private final Map<String, UUID> placeByRef = new HashMap<>();
    private CallBudget callBudget;

    @Test
    void eval06() throws Exception {
        String replay = System.getProperty("evalAi.replay", "");
        if (!replay.isBlank()) {
            replay(Arrays.stream(replay.split(",")).map(String::trim).filter(r -> !r.isEmpty()).toList());
            return;
        }
        String apiKey = System.getenv("GEMINI_API_KEY");
        assertThat(apiKey == null || apiKey.isBlank()).as("thiếu biến môi trường GEMINI_API_KEY").isFalse();
        int repeats = Integer.parseInt(System.getProperty("evalAi.repeats", "2"));
        int parallel = Math.clamp(Integer.parseInt(System.getProperty("evalAi.parallel", "4")), 1, MAX_PARALLEL);
        assertThat(repeats).as("repeats").isPositive();
        int maxCalls = Integer.parseInt(System.getProperty("evalAi.maxCalls", "0"));
        callBudget = maxCalls > 0 ? new CallBudget(maxCalls) : null;
        List<Case> cases = selectedCases(System.getProperty("evalAi.cases", ""));
        loadPlaces(cases);
        cases.forEach(this::input); // sai dữ liệu tình huống thì dừng trước khi gọi AI
        PlannerModel model = new AiIntegrationConfig().plannerModel("real", apiKey, modelId, environment);

        LocalDateTime startedAt = LocalDateTime.now(ZONE);
        long started = System.nanoTime();
        List<RunResult> results;
        UsageAppender usage = UsageAppender.attach();
        try {
            results = runAll(cases, repeats, parallel, model, usage);
        } finally {
            usage.detach();
        }
        Path dir = EVAL_DIR.resolve("runs").resolve(
                startedAt.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + "-" + model.promptVersion());
        Map<String, Object> summary = summary(dir.getFileName().toString(), startedAt, model, cases, repeats,
                results, Duration.ofNanos(System.nanoTime() - started));
        Map<UUID, String> refById = new HashMap<>();
        placeByRef.forEach((ref, id) -> refById.put(id, ref));
        writeReport(dir, summary, results, refById, apiKey);
        System.out.println("\n" + metricTable(summary) + "\n" + outcomeTable(plans(results)) + "\nBáo cáo: " + dir.toAbsolutePath());

        if (callBudget != null) {
            System.out.printf("Trần %d lần gọi, đã dùng %d, bỏ %d lượt chưa chạy%n", callBudget.max, callBudget.used,
                    cases.size() * repeats - results.stream().filter(r -> r.attempt() == 1).count());
        }

        assertThat(results.stream().filter(RunResult::crashed)).as("pipeline lỗi ngoài dự kiến").isEmpty();
        assertThat(results).as("tình huống không gọi AI lần nào").allSatisfy(r -> assertThat(r.calls()).isNotEmpty());
        // Lỗi mạng không phải phản hồi của AI: ghi riêng, không tính vào hai chỉ số chặn (TASK-139 §10)
        List<Call> calls = results.stream().flatMap(r -> r.calls().stream())
                .filter(c -> !PlanOutcomeScorer.isNetworkError(c.error())).toList();
        double rate = rate(calls, Metric.WELL_FORMED);
        assertThat(rate).as("well_formed phải từ %.0f%%", WELL_FORMED_GATE * 100)
                .isGreaterThanOrEqualTo(WELL_FORMED_GATE);
        assertThat(count(calls, Metric.IDS_VALID, false)).as("số lần gọi trượt ids_valid")
                .isLessThanOrEqualTo(MAX_IDS_INVALID_CALLS);
        if (!System.getProperty("evalAi.cases", "").isBlank()) {
            return; // chạy vài tình huống thì mẫu không đủ để chấm lịch cuối cùng
        }
        List<Plans> plans = plans(results);
        assertThat(cases.size() * repeats - plans.size()).as("số lượt thiếu lịch cuối cùng, chưa kết luận được")
                .isLessThanOrEqualTo(MAX_MISSING_RUNS);
        assertThat(PlanOutcomeScorer.gateFailures(PlanOutcomeScorer.tally(plans.stream().map(Plans::scoreFillOff)
                .toList()))).as("lịch cuối cùng, bù danh mục tắt").isEmpty();
    }

    // ---------- chuẩn bị ----------

    private static List<Case> selectedCases(String only) throws IOException {
        List<Case> all = JSON.readValue(EVAL_DIR.resolve("cases.json").toFile(), CasesFile.class).cases();
        if (only.isBlank()) {
            return all;
        }
        Set<String> wanted = Arrays.stream(only.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        assertThat(all.stream().map(Case::id).toList()).as("mã tình huống").containsAll(wanted);
        return all.stream().filter(c -> wanted.contains(c.id())).toList();
    }

    private void loadPlaces(List<Case> cases) throws Exception {
        destinations.all().forEach(d -> destinationByCode.put(d.code(), d));
        for (String code : cases.stream().flatMap(c -> c.destinations().stream()).distinct().toList()) {
            try (InputStream in = Files.newInputStream(Path.of("data", "places", code + ".json"))) {
                loader.load(PlaceFile.read(in));
            }
        }
        jdbc.query("SELECT source_ref, id FROM place",
                rs -> { placeByRef.put(rs.getString(1), rs.getObject(2, UUID.class)); });
    }

    private PlanningInput input(Case c) {
        List<PlanningInput.Destination> stops = new ArrayList<>();
        for (String code : c.destinations()) {
            Destination d = destinationByCode.get(code);
            stops.add(new PlanningInput.Destination(d.id(), d.name(), stops.size() + 1));
        }
        List<Interest> interests = c.interests().stream().map(i -> Interest.parse(i).orElseThrow()).toList();
        List<RetainedActivity> retained = c.retained() == null ? List.of() : c.retained().stream()
                .map(r -> new RetainedActivity(r.date(), placeByRef.get(r.sourceRef()), r.startTime(), r.endTime(),
                        true, false))
                .toList();
        return new PlanningInput(UUID.randomUUID(), stops, c.startDate(), c.endDate(), ZONE.getId(), c.budgetVnd(),
                c.departureTime(), c.returnTime(), c.createdAtLocal().atZone(ZONE).toInstant(), c.createdAtLocal(),
                c.travelerCount() == null ? 1 : c.travelerCount(), c.travelerCount() == null, interests, interests.isEmpty(), transport(c.preferredTransport()), retained,
                transport(c.intercityTransport()));
    }

    private static TransportMode transport(String value) {
        return value == null ? null : TransportMode.parse(value).orElseThrow();
    }

    private PlaceSource source(Case c) {
        PlaceSource db = new DbPlaceSource(store);
        if (c.placeNameOverride() == null) {
            return db;
        }
        UUID renamed = placeByRef.get(c.placeNameOverride().sourceRef());
        return destinationId -> db.placesOf(destinationId).stream()
                .map(p -> p.id().equals(renamed) ? withName(p, c.placeNameOverride().name()) : p).toList();
    }

    private static Place withName(Place p, String name) {
        return new Place(p.id(), p.destinationId(), p.type(), name, p.coordinates(), p.interestTags(), p.dishes(),
                p.openingHours(), p.visitDuration(), p.price(), p.rating(), p.ratingCount(), p.providerUrl(),
                p.source(), p.updatedAt(), p.address(), p.category(), p.introduction(), p.diningCategory(), p.phone(),
                p.photos());
    }

    // ---------- chạy ----------

    private List<RunResult> runAll(List<Case> cases, int repeats, int parallel, PlannerModel model,
                                   UsageAppender usage) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(parallel);
        try {
            List<Future<List<RunResult>>> running = new ArrayList<>();
            for (int repeat = 1; repeat <= repeats; repeat++) {
                for (Case c : cases) {
                    int n = repeat;
                    running.add(pool.submit(() -> runCase(c, n, model, usage)));
                }
            }
            List<RunResult> results = new ArrayList<>();
            for (Future<List<RunResult>> f : running) {
                results.addAll(f.get());
            }
            results.sort(Comparator.comparing(RunResult::caseId).thenComparing(RunResult::repeat)
                    .thenComparing(RunResult::attempt));
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    /** Lượt gặp lỗi mạng được chạy lại đúng một lần (TASK-139 §10). @return rỗng khi hết hạn mức số lần gọi AI */
    private List<RunResult> runCase(Case c, int repeat, PlannerModel model, UsageAppender usage) {
        List<RunResult> attempts = new ArrayList<>();
        do {
            RunResult result = runAttempt(c, repeat, attempts.size() + 1, model, usage);
            if (result == null) {
                break;
            }
            attempts.add(result);
        } while (attempts.size() < MAX_ATTEMPTS && attempts.getLast().hasNetworkError());
        return attempts;
    }

    /** @return {@code null} khi hết hạn mức số lần gọi AI: lượt đó không chạy, không tính vào số đo */
    private RunResult runAttempt(Case c, int repeat, int attempt, PlannerModel model, UsageAppender usage) {
        if (callBudget == null) {
            return runWithoutBudget(c, repeat, attempt, model, usage);
        }
        if (!callBudget.reserveRun()) {
            return null;
        }
        int calls = MAX_CALLS_PER_RUN;
        try {
            RunResult result = runWithoutBudget(c, repeat, attempt, model, usage);
            calls = result.calls().size();
            return result;
        } finally {
            callBudget.finishRun(calls);
        }
    }

    private RunResult runWithoutBudget(Case c, int repeat, int attempt, PlannerModel model, UsageAppender usage) {
        Recorder recorder = new Recorder(c.id(), repeat, attempt, model, usage);
        List<GeneratedOption> options = List.of();
        String outcome;
        boolean crashed = false;
        try {
            options = pipeline(c, recorder, false).run(input(c), s -> { }, UUID::randomUUID).options();
            outcome = options.size() + " phương án";
        } catch (PlanGenerationException e) {
            outcome = e.getMessage();
        } catch (RuntimeException e) {
            // Giữ kết quả các tình huống khác: lần gọi AI đã tốn tiền
            outcome = "lỗi ngoài dự kiến: " + e;
            crashed = true;
        }
        List<String> failed = recorder.calls.stream().flatMap(k -> k.metrics().entrySet().stream())
                .filter(e -> !e.getValue()).map(Map.Entry::getKey).distinct().toList();
        System.out.printf("%s lần %d: %d lần gọi, %s%s%n", c.id(), repeat, recorder.calls.size(), outcome,
                failed.isEmpty() ? "" : ", trượt " + String.join(", ", failed));
        RunResult result = new RunResult(c.id(), repeat, attempt, outcome, crashed, List.copyOf(recorder.calls), null);
        if (crashed || result.hasNetworkError()) {
            return result;
        }
        return new RunResult(c.id(), repeat, attempt, outcome, false, result.calls(), plans(c, repeat,
                recorder.firstRequest, options, result.calls().stream().map(Call::output)
                        .filter(java.util.Objects::nonNull).toList(), recorder.secondCall));
    }

    private PlanPipeline pipeline(Case c, PlannerModel model, boolean catalogFill) {
        PlanPipeline pipeline = new PlanPipeline(new PlaceService(source(c), destinations), model, bufferMinutes,
                retryDelayMillis, Thread::sleep);
        pipeline.setCatalogFill(catalogFill);
        return pipeline;
    }

    // ---------- lịch cuối cùng ----------

    /** Bù từ danh mục chạy sau khi đã quyết gọi AI lần hai, nên hai cấu hình dùng chung đầu ra AI. */
    private Plans plans(Case c, int repeat, PlannerModel.PlannerRequest request, List<GeneratedOption> fillOff,
                        List<PlannerModel.PlannerResponse> replies, boolean secondCall) {
        List<PlanOutcomeScorer.Option> off = fillOff.stream().map(PlanOutcomeScorer::option).toList();
        List<GeneratedOption> filled = replay(c, new Replies(replies), true);
        List<PlanOutcomeScorer.Option> on = filled.stream().map(PlanOutcomeScorer::option).toList();
        return new Plans(c.id(), repeat, secondCall, off, on, PlanOutcomeScorer.score(request, off),
                PlanOutcomeScorer.score(request, on), tracked(request, fillOff), tracked(request, filled));
    }

    private static Tracked tracked(PlannerModel.PlannerRequest request, List<GeneratedOption> options) {
        return PlanOutcomeScorer.tracked(request.interests(), request.candidates(),
                options.stream().map(GeneratedOption::plan).toList());
    }

    private List<GeneratedOption> replay(Case c, Replies replies, boolean catalogFill) {
        try {
            return pipeline(c, replies, catalogFill).run(input(c), s -> { }, UUID::randomUUID).options();
        } catch (PlanGenerationException e) {
            return List.of();
        }
    }

    /** Trả lần lượt các đầu ra đã có, không gọi AI. Hết thì báo lỗi để pipeline giữ đầu ra trước. */
    private static final class Replies implements PlannerModel {
        private final List<PlannerResponse> replies;
        private final List<PlannerRequest> requests = new ArrayList<>();

        Replies(List<PlannerResponse> replies) {
            this.replies = replies;
        }

        @Override
        public PlannerResponse plan(PlannerRequest request) {
            requests.add(request);
            if (requests.size() > replies.size()) {
                throw new PlannerModelException("không có đầu ra đã lưu", false);
            }
            return replies.get(requests.size() - 1);
        }
    }

    /**
     * Chấm lại lịch cuối cùng từ các lượt đã lưu, in số gộp chung, ghi {@code outcomes.json} của từng lượt; không gọi AI. Mỗi lượt cần {@code places.json}: ID trong
     * {@code calls.jsonl} → {@code sourceRef}, vì ID địa điểm đổi theo lần nạp.
     */
    private void replay(List<String> runs) throws Exception {
        Map<String, Case> cases = selectedCases("").stream().collect(Collectors.toMap(Case::id, c -> c));
        loadPlaces(List.copyOf(cases.values()));
        List<Plans> plans = new ArrayList<>();
        int missingSecond = 0;
        for (String run : runs) {
            Path dir = EVAL_DIR.resolve("runs").resolve(run);
            Map<String, String> places = JSON.readValue(dir.resolve("places.json").toFile(),
                    new TypeReference<Map<String, String>>() { });
            Map<String, List<JsonNode>> saved = new LinkedHashMap<>();
            for (String line : Files.readAllLines(dir.resolve("calls.jsonl"))) {
                JsonNode call = JSON.readTree(withCurrentIds(line, places));
                if (call.hasNonNull("output")) {
                    saved.computeIfAbsent(call.get("caseId").asText() + "#" + call.get("repeat").asInt() + "#"
                            + call.path("attempt").asInt(1), k -> new ArrayList<>()).add(call);
                }
            }
            List<Plans> ofRun = new ArrayList<>();
            for (List<JsonNode> calls : saved.values()) {
                Case c = cases.get(calls.getFirst().get("caseId").asText());
                List<PlannerModel.PlannerResponse> outputs = new ArrayList<>();
                for (JsonNode call : calls) {
                    outputs.add(JSON.treeToValue(call.get("output"), PlannerModel.PlannerResponse.class));
                }
                Replies replies = new Replies(outputs);
                List<GeneratedOption> off = replay(c, replies, false);
                PlannerModel.PlannerRequest request = replies.requests.getFirst();
                for (int i = 0; i < calls.size(); i++) {
                    assertSameScore(run, calls.get(i), PlannerOutputScorer.score(request, outputs.get(i), null));
                }
                missingSecond += replies.requests.size() > outputs.size() ? 1 : 0;
                ofRun.add(plans(c, calls.getFirst().get("repeat").asInt(), request, off, outputs,
                        replies.requests.size() > 1));
            }
            Files.writeString(dir.resolve("outcomes.json"),
                    JSON.writerWithDefaultPrettyPrinter().writeValueAsString(outcomes(ofRun)) + "\n");
            plans.addAll(ofRun);
        }
        System.out.println("\nChấm lại " + String.join(", ", runs) + ", không gọi AI\n\n" + outcomeTable(plans)
                + "\nCần gọi AI lần hai nhưng không có đầu ra lưu: " + missingSecond + " lượt");
    }

    private String withCurrentIds(String line, Map<String, String> places) {
        Matcher m = UUID_TEXT.matcher(line);
        return m.replaceAll(r -> {
            String ref = places.get(r.group());
            return ref == null ? r.group() : placeByRef.get(ref).toString();
        });
    }

    /** Nối sai ID thì các chỉ số không phụ thuộc bản code đổi theo: dừng thay vì ra số sai. */
    private static void assertSameScore(String run, JsonNode call, Score score) {
        for (Metric m : List.of(Metric.WELL_FORMED, Metric.IDS_VALID, Metric.RIGHT_PLACE, Metric.NO_RETAINED,
                Metric.NO_REPEAT, Metric.NO_EMPTY_DAY, Metric.EXTRA_OK)) {
            JsonNode before = call.get("metrics").get(m.key());
            assertThat(score.passed().get(m)).as("%s %s lần %s, %s", run, call.get("caseId").asText(),
                    call.get("repeat"), m.key()).isEqualTo(before == null ? null : before.asBoolean());
        }
    }

    private static List<Plans> plans(List<RunResult> results) {
        return results.stream().map(RunResult::plans).filter(java.util.Objects::nonNull).toList();
    }

    private static Map<String, Object> outcomes(List<Plans> plans) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("secondCallRuns", plans.stream().filter(Plans::secondCall).count());
        out.put("fillOff", tally(plans, false));
        out.put("fillOn", tally(plans, true));
        return out;
    }

    private static Tally tally(List<Plans> plans, boolean fill) {
        return PlanOutcomeScorer.withTracked(
                PlanOutcomeScorer.tally(plans.stream().map(p -> fill ? p.scoreFillOn() : p.scoreFillOff()).toList()),
                plans.stream().map(p -> fill ? p.trackedFillOn() : p.trackedFillOff()).toList());
    }

    private static String outcomeTable(List<Plans> plans) {
        Tally off = tally(plans, false);
        Tally on = tally(plans, true);
        StringBuilder sb = new StringBuilder("| Lịch cuối cùng | Bù danh mục tắt | Bù danh mục bật |\n|---|---|---|\n");
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("all_paces", "Đủ ba nhịp, trên lượt đủ dữ liệu");
        labels.put("reusing_pairs", "Cặp dùng lại quá nửa, trên lượt đủ địa điểm");
        labels.put("repeating_options", "Phương án có địa điểm lặp");
        labels.put("days_over_target", "Ngày vượt trần của nhịp");
        labels.put("interest_match", "Nơi khớp sở thích (theo dõi)");
        labels.put("days_end_by_15", "Ngày hết lịch lúc 15:00 hoặc sớm hơn (theo dõi)");
        labels.forEach((key, label) -> sb.append("| ").append(label).append(" | ").append(ratio(off, key))
                .append(" | ").append(ratio(on, key)).append(" |\n"));
        sb.append("| Số lượt theo số phương án | ").append(off.optionCounts()).append(" | ").append(on.optionCounts())
                .append(" |\n\n").append(plans.size()).append(" lượt, gọi AI lần hai ở ")
                .append(plans.stream().filter(Plans::secondCall).count()).append(" lượt.\n");
        List<String> failures = PlanOutcomeScorer.gateFailures(off);
        sb.append("Điều kiện merge, bù tắt: ").append(failures.isEmpty() ? "đạt" : "không đạt: "
                + String.join("; ", failures)).append(".\n");
        return sb.toString();
    }

    private static String ratio(Tally tally, String key) {
        int count = tally.metrics().get(key).get("count");
        int total = tally.metrics().get(key).get("total");
        return total == 0 ? "—" : String.format(java.util.Locale.ROOT, "%d/%d (%.1f%%)", count, total,
                100.0 * count / total);
    }

    /** Trần cứng số lần gọi AI (tốn tiền): chỉ bắt đầu một lượt khi còn đủ số lần gọi nhiều nhất của lượt đó. */
    private static final class CallBudget {
        private final int max;
        private int used;
        private int reserved;

        CallBudget(int max) {
            this.max = max;
        }

        synchronized boolean reserveRun() {
            if (used + reserved + MAX_CALLS_PER_RUN > max) {
                return false;
            }
            reserved += MAX_CALLS_PER_RUN;
            return true;
        }

        synchronized void finishRun(int calls) {
            reserved -= MAX_CALLS_PER_RUN;
            used += calls;
        }
    }

    /** Ghi và chấm từng lần gọi trước khi pipeline sửa đầu ra. Mỗi lượt chạy một bản, dùng trong một luồng. */
    private static final class Recorder implements PlannerModel {

        private final String caseId;
        private final int repeat;
        private final int attempt;
        private final PlannerModel delegate;
        private final UsageAppender usage;
        private final List<Call> calls = new ArrayList<>();
        private PlannerRequest firstRequest;
        private boolean secondCall;

        Recorder(String caseId, int repeat, int attempt, PlannerModel delegate, UsageAppender usage) {
            this.caseId = caseId;
            this.repeat = repeat;
            this.attempt = attempt;
            this.delegate = delegate;
            this.usage = usage;
        }

        @Override
        public PlannerResponse plan(PlannerRequest request) {
            usage.take();
            firstRequest = firstRequest == null ? request : firstRequest;
            secondCall |= !request.previousOptions().isEmpty();
            try {
                PlannerResponse response = delegate.plan(request);
                record(request, response, null);
                return response;
            } catch (PlannerModelException e) {
                record(request, null, e.getMessage());
                throw e;
            }
        }

        private void record(PlannerRequest request, PlannerResponse response, String error) {
            Score score = PlannerOutputScorer.score(request, response, error);
            Map<String, Boolean> metrics = new LinkedHashMap<>();
            score.passed().forEach((m, ok) -> metrics.put(m.key(), ok));
            calls.add(new Call(caseId, repeat, attempt, calls.size() + 1, request.previousOptions().isEmpty() ? 1 : 2,
                    !metrics.containsValue(false), metrics, score.problems(), error, usage.take(), response));
        }

        @Override
        public String modelId() {
            return delegate.modelId();
        }

        @Override
        public String promptVersion() {
            return delegate.promptVersion();
        }
    }

    /** Adapter ghi log trong luồng gọi, nên giữ số đo theo luồng. */
    private static final class UsageAppender extends AppenderBase<ILoggingEvent> {

        private final ThreadLocal<Usage> last = new ThreadLocal<>();
        private final Logger logger = (Logger) LoggerFactory.getLogger(GEMINI_LOGGER);

        static UsageAppender attach() {
            UsageAppender appender = new UsageAppender();
            appender.setContext(appender.logger.getLoggerContext());
            appender.start();
            appender.logger.setLevel(Level.INFO);
            appender.logger.setAdditive(false);
            appender.logger.addAppender(appender);
            return appender;
        }

        void detach() {
            logger.detachAppender(this);
            logger.setAdditive(true);
        }

        @Override
        protected void append(ILoggingEvent event) {
            Matcher m = USAGE.matcher(event.getFormattedMessage());
            if (m.matches()) {
                last.set(new Usage(Long.parseLong(m.group(1)), Integer.parseInt(m.group(2)),
                        Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4))));
            }
        }

        Usage take() {
            Usage usage = last.get();
            last.remove();
            return usage;
        }
    }

    // ---------- báo cáo ----------

    private static Map<String, Object> summary(String run, LocalDateTime startedAt, PlannerModel model,
                                               List<Case> cases, int repeats, List<RunResult> results,
                                               Duration took) {
        List<Call> calls = results.stream().flatMap(r -> r.calls().stream()).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("run", run);
        out.put("startedAt", startedAt.withNano(0).toString());
        out.put("commit", git("rev-parse", "HEAD"));
        out.put("uncommittedChanges", !git("status", "--porcelain", "--untracked-files=no").isEmpty());
        out.put("promptVersion", model.promptVersion());
        out.put("model", model.modelId());
        out.put("repeats", repeats);
        out.put("cases", cases.stream().map(Case::id).toList());
        out.put("durationSeconds", took.toSeconds());
        out.put("wellFormedGate", WELL_FORMED_GATE);
        out.put("maxIdsInvalidCalls", MAX_IDS_INVALID_CALLS);
        Map<String, Object> groups = new LinkedHashMap<>();
        groups.put("all", stats(calls));
        groups.put("first", stats(calls.stream().filter(c -> c.round() == 1).toList()));
        groups.put("second", stats(calls.stream().filter(c -> c.round() == 2).toList()));
        out.put("calls", groups);
        out.put("networkErrors", calls.stream().filter(c -> PlanOutcomeScorer.isNetworkError(c.error())).count());
        List<Long> aiMillis = results.stream().filter(r -> r.plans() != null).map(r -> r.calls().stream()
                .filter(c -> c.usage() != null).mapToLong(c -> c.usage().latencyMs()).sum()).sorted().toList();
        out.put("aiMsPerRunP95", percentile(aiMillis, 0.95));
        out.put("runsWithoutPlans", results.stream().collect(Collectors.groupingBy(r -> r.caseId() + " lần "
                        + r.repeat(), java.util.TreeMap::new, Collectors.toList())).entrySet().stream()
                .filter(e -> e.getValue().stream().allMatch(r -> r.plans() == null)).map(Map.Entry::getKey).toList());
        out.put("outcomes", outcomes(plans(results)));
        return out;
    }

    private static Map<String, Object> stats(List<Call> calls) {
        Map<String, Object> metrics = new LinkedHashMap<>();
        for (Metric m : Metric.values()) {
            metrics.put(m.key(), Map.of("passed", count(calls, m, true),
                    "total", count(calls, m, true) + count(calls, m, false)));
        }
        List<Usage> usages = calls.stream().map(Call::usage).filter(java.util.Objects::nonNull).toList();
        List<Long> latencies = calls.stream().filter(c -> c.error() == null && c.usage() != null)
                .map(c -> c.usage().latencyMs()).sorted().toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", calls.size());
        out.put("errors", calls.stream().filter(c -> c.error() != null).count());
        out.put("metrics", metrics);
        out.put("latencyMsP50", percentile(latencies, 0.50));
        out.put("latencyMsP95", percentile(latencies, 0.95));
        out.put("tokensIn", usages.stream().mapToLong(Usage::tokensIn).sum());
        out.put("tokensOut", usages.stream().mapToLong(Usage::tokensOut).sum());
        out.put("tokensThought", usages.stream().mapToLong(Usage::tokensThought).sum());
        return out;
    }

    private static long count(List<Call> calls, Metric metric, boolean passed) {
        return calls.stream().filter(c -> Boolean.valueOf(passed).equals(c.metrics().get(metric.key()))).count();
    }

    private static double rate(List<Call> calls, Metric metric) {
        long passed = count(calls, metric, true);
        long total = passed + count(calls, metric, false);
        return total == 0 ? 0 : (double) passed / total;
    }

    private static Long percentile(List<Long> sorted, double p) {
        return sorted.isEmpty() ? null : sorted.get((int) Math.ceil(p * sorted.size()) - 1);
    }

    @SuppressWarnings("unchecked")
    private static String metricTable(Map<String, Object> summary) {
        Map<String, Object> groups = (Map<String, Object>) summary.get("calls");
        List<Map<String, Object>> columns = List.of((Map<String, Object>) groups.get("all"),
                (Map<String, Object>) groups.get("first"), (Map<String, Object>) groups.get("second"));
        StringBuilder sb = new StringBuilder("| Chỉ số | Mọi lần gọi | Lần gọi một | Lần gọi hai |\n|---|---|---|---|\n");
        row(sb, "Số lần gọi", columns, c -> c.get("total"));
        row(sb, "Lần gọi lỗi", columns, c -> c.get("errors"));
        for (Metric m : Metric.values()) {
            row(sb, "`" + m.key() + "`", columns, c -> {
                Map<String, Long> v = ((Map<String, Map<String, Long>>) c.get("metrics")).get(m.key());
                return v.get("total") == 0 ? null : String.format(java.util.Locale.ROOT, "%d/%d (%.1f%%)",
                        v.get("passed"), v.get("total"), 100.0 * v.get("passed") / v.get("total"));
            });
        }
        row(sb, "Độ trễ p50 (ms)", columns, c -> c.get("latencyMsP50"));
        row(sb, "Độ trễ p95 (ms)", columns, c -> c.get("latencyMsP95"));
        row(sb, "Token vào", columns, c -> c.get("tokensIn"));
        row(sb, "Token ra", columns, c -> c.get("tokensOut"));
        row(sb, "Token suy luận", columns, c -> c.get("tokensThought"));
        return sb.toString();
    }

    private static void row(StringBuilder sb, String label, List<Map<String, Object>> columns,
                            java.util.function.Function<Map<String, Object>, Object> value) {
        sb.append("| ").append(label);
        columns.forEach(c -> {
            Object v = value.apply(c);
            sb.append(" | ").append(v == null ? "—" : v);
        });
        sb.append(" |\n");
    }

    private static void writeReport(Path dir, Map<String, Object> summary, List<RunResult> results,
                                    Map<UUID, String> refById, String apiKey)
            throws IOException {
        StringBuilder md = new StringBuilder("# EVAL-06 · " + summary.get("run") + "\n\n");
        md.append("- Commit: `").append(summary.get("commit")).append('`')
                .append(Boolean.TRUE.equals(summary.get("uncommittedChanges")) ? " (có sửa đổi chưa commit)" : "")
                .append("\n- Prompt: `").append(summary.get("promptVersion")).append("` · mô hình `")
                .append(summary.get("model")).append("`\n- ").append(((List<?>) summary.get("cases")).size())
                .append(" tình huống × ").append(summary.get("repeats")).append(" lần · ")
                .append(summary.get("durationSeconds")).append(" giây\n\n").append(metricTable(summary))
                .append("\nĐộ trễ chỉ tính lần gọi thành công. Lần gọi hai là lần pipeline tự gọi thêm để các phương án "
                        + "khác nhau.\n\n## Lần gọi trượt\n");
        StringBuilder jsonl = new StringBuilder();
        StringBuilder plansJsonl = new StringBuilder();
        for (Plans p : plans(results)) {
            plansJsonl.append(JSON.writeValueAsString(p)).append('\n');
        }
        for (RunResult r : results) {
            for (Call c : r.calls()) {
                jsonl.append(JSON.writeValueAsString(c)).append('\n');
                if (!c.passed()) {
                    md.append("\n### ").append(c.caseId()).append(" · lần ").append(c.repeat()).append(" · gọi ")
                            .append(c.seq()).append(c.round() == 2 ? " (lần gọi hai)" : "").append('\n');
                    c.problems().forEach(p -> md.append("- ").append(p).append('\n'));
                }
            }
        }
        md.append("\n## Lịch cuối cùng\n\n").append(outcomeTable(plans(results))).append("\nSố lỗi mạng: ")
                .append(summary.get("networkErrors")).append(". Lượt không chấm được lịch: ")
                .append(summary.get("runsWithoutPlans")).append(".\n");
        md.append("\n## Kết quả pipeline\n\n| Tình huống | Lần | Số lần gọi | Kết quả |\n|---|---|---|---|\n");
        results.forEach(r -> md.append("| ").append(r.caseId()).append(" | ").append(r.repeat()).append(" | ")
                .append(r.calls().size()).append(" | ").append(r.outcome()).append(" |\n"));

        Map<String, String> files = new LinkedHashMap<>();
        files.put("report.md", md.toString());
        files.put("summary.json", JSON.writerWithDefaultPrettyPrinter().writeValueAsString(summary) + "\n");
        files.put("calls.jsonl", jsonl.toString());
        files.put("plans.jsonl", plansJsonl.toString());
        files.put("places.json", JSON.writeValueAsString(refById));
        assertThat(files.values()).as("báo cáo chứa khoá").noneMatch(content -> content.contains(apiKey));
        Files.createDirectories(dir);
        for (Map.Entry<String, String> f : files.entrySet()) {
            Files.writeString(dir.resolve(f.getKey()), f.getValue(), StandardCharsets.UTF_8);
        }
    }

    private static String git(String... args) {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        try {
            Process p = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            return p.waitFor() == 0 ? out : "";
        } catch (IOException e) {
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        }
    }
}
