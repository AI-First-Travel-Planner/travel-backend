package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.integrations.ai.PlannerModel.Candidate;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionDiversity;
import com.aitravelplanner.planner.domain.OptionDiversity.DayTarget;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.planner.domain.ScheduledPlan;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Chấm các phương án cuối cùng sau khi pipeline cắt, thay và lấp địa điểm (EVAL-06, TASK-139 §10). Hàm thuần. */
final class PlanOutcomeScorer {

    static final int MIN_ALL_PACES_PERCENT = 90;
    static final int MAX_REUSING_PAIRS_PERCENT = 25;
    static final int MAX_REPEATING_OPTIONS_PERCENT = 5;
    private static final LocalTime TRACKED_DAY_END = LocalTime.of(15, 0);

    /** Không nhận được phản hồi của AI. Các mã 4xx khác là yêu cầu sai, tính là trượt. */
    private static final Pattern NETWORK_ERROR = Pattern.compile("^(io |http (408|429|5\\d\\d) ).*");

    /** Điểm tham quan trong lịch. @param retained nơi người dùng giữ lại, có ở mọi phương án */
    record Stop(UUID placeId, boolean retained) {
    }

    /** @param days điểm tham quan theo {@code dayIndex} */
    record Option(OptionPace pace, Map<Integer, List<Stop>> days) {
    }

    /**
     * @param allPaces     có đủ ba nhịp đi; {@code null} khi dữ liệu không cho phép đủ ba nhịp
     * @param pairs        số cặp phương án; 0 khi không đủ địa điểm để làm khác (TASK-139 §6.2)
     * @param reusingPairs số cặp dùng lại quá nửa địa điểm, không tính nơi giữ lại
     * @param days         số ngày của mọi phương án
     */
    record Outcome(int optionCount, Boolean allPaces, int pairs, int reusingPairs, int options, int repeatingOptions,
                   int days, int daysOverTarget) {
    }

    /** @param metrics {@code all_paces} đếm lượt đạt; ba chỉ số còn lại đếm phần trượt */
    record Tally(int runs, Map<Integer, Integer> optionCounts, Map<String, Map<String, Integer>> metrics) {
    }

    /**
     * Hai chỉ số chỉ ghi, không chặn (TASK-144 FR-T144-6).
     *
     * @param matching     nơi khớp ít nhất một sở thích, trên {@code places} nơi không tính nơi giữ lại
     * @param daysEndBy15  ngày xong hoạt động cuối lúc 15:00 hoặc sớm hơn, trên {@code days} ngày có hoạt động
     */
    record Tracked(int matching, int places, int daysEndBy15, int days) {
    }

    private PlanOutcomeScorer() {
    }

    static Option option(GeneratedOption option) {
        return new Option(option.pace(), option.plan().days().stream().collect(Collectors.toMap(d -> d.dayIndex(),
                d -> d.activities().stream().filter(a -> a.place().type() == PlaceType.ATTRACTION)
                        .map(a -> new Stop(a.place().id(), a.isRetained())).toList())));
    }

    /** @param request yêu cầu của lần gọi AI đầu, có {@code targetPlaces} và danh sách ứng viên */
    static Outcome score(PlannerRequest request, List<Option> options) {
        List<DayTarget> targets = PlannerOutputScorer.targets(request);
        Map<UUID, Integer> usable = PlannerOutputScorer.usable(request);
        Boolean allPaces = OptionDiversity.reachablePaces(targets, usable) < OptionPace.values().length ? null
                : options.stream().map(Option::pace).collect(Collectors.toSet())
                        .containsAll(List.of(OptionPace.values()));
        boolean enough = OptionDiversity.enoughPlaces(targets, usable);
        int pairs = enough ? options.size() * (options.size() - 1) / 2 : 0;
        int reusing = enough ? OptionDiversity.reusingPairs(options.stream().map(PlanOutcomeScorer::chosen).toList())
                : 0;
        int repeating = (int) options.stream().filter(PlanOutcomeScorer::repeats).count();
        int days = options.stream().mapToInt(o -> o.days().size()).sum();
        int over = options.stream().mapToInt(o -> daysOverTarget(request, o)).sum();
        return new Outcome(options.size(), allPaces, pairs, reusing, options.size(), repeating, days, over);
    }

    static Tracked tracked(List<Interest> interests, List<Candidate> candidates, List<ScheduledPlan> plans) {
        Set<UUID> matchingIds = candidates.stream().filter(c -> c.interestTags().stream().anyMatch(interests::contains))
                .map(Candidate::id).collect(Collectors.toSet());
        List<UUID> places = interests.isEmpty() ? List.of() : plans.stream().flatMap(p -> p.days().stream())
                .flatMap(d -> d.activities().stream())
                .filter(a -> !a.isRetained() && a.place().type() == PlaceType.ATTRACTION).map(a -> a.place().id())
                .toList();
        List<LocalTime> ends = plans.stream().flatMap(p -> p.days().stream()).filter(d -> !d.activities().isEmpty())
                .map(d -> d.activities().stream().map(ScheduledPlan.Activity::endTime).max(LocalTime::compareTo)
                        .orElseThrow()).toList();
        return new Tracked((int) places.stream().filter(matchingIds::contains).count(), places.size(),
                (int) ends.stream().filter(e -> !e.isAfter(TRACKED_DAY_END)).count(), ends.size());
    }

    /** Thêm {@code interest_match}, {@code days_end_by_15} vào các chỉ số đã gộp. */
    static Tally withTracked(Tally tally, List<Tracked> tracked) {
        Map<String, Map<String, Integer>> metrics = new LinkedHashMap<>(tally.metrics());
        metrics.put("interest_match", sum(tracked, Tracked::matching, Tracked::places));
        metrics.put("days_end_by_15", sum(tracked, Tracked::daysEndBy15, Tracked::days));
        return new Tally(tally.runs(), tally.optionCounts(), metrics);
    }

    private static Set<UUID> chosen(Option option) {
        return option.days().values().stream().flatMap(List::stream).filter(s -> !s.retained()).map(Stop::placeId)
                .collect(Collectors.toSet());
    }

    private static boolean repeats(Option option) {
        Set<UUID> seen = new HashSet<>();
        return option.days().values().stream().flatMap(List::stream).anyMatch(s -> !seen.add(s.placeId()));
    }

    private static int daysOverTarget(PlannerRequest request, Option option) {
        return (int) request.days().stream().filter(d -> option.days().getOrDefault(d.dayIndex(), List.of()).stream()
                .filter(s -> !s.retained()).count() > d.targetPlaces().toList().get(option.pace().ordinal())).count();
    }

    static Tally tally(List<Outcome> outcomes) {
        Map<Integer, Integer> optionCounts = new TreeMap<>();
        outcomes.forEach(o -> optionCounts.merge(o.optionCount(), 1, Integer::sum));
        List<Outcome> paced = outcomes.stream().filter(o -> o.allPaces() != null).toList();
        Map<String, Map<String, Integer>> metrics = new LinkedHashMap<>();
        metrics.put("all_paces", Map.of("count", (int) paced.stream().filter(Outcome::allPaces).count(),
                "total", paced.size()));
        metrics.put("reusing_pairs", sum(outcomes, Outcome::reusingPairs, Outcome::pairs));
        metrics.put("repeating_options", sum(outcomes, Outcome::repeatingOptions, Outcome::options));
        metrics.put("days_over_target", sum(outcomes, Outcome::daysOverTarget, Outcome::days));
        return new Tally(outcomes.size(), optionCounts, metrics);
    }

    /** Điều kiện merge trên lịch cuối cùng, bù danh mục tắt (TASK-139 §10). @return chỉ số không đạt, rỗng khi đạt hết */
    static List<String> gateFailures(Tally tally) {
        List<String> failures = new ArrayList<>();
        check(failures, tally, "all_paces", MIN_ALL_PACES_PERCENT, true);
        check(failures, tally, "reusing_pairs", MAX_REUSING_PAIRS_PERCENT, false);
        check(failures, tally, "repeating_options", MAX_REPEATING_OPTIONS_PERCENT, false);
        check(failures, tally, "days_over_target", 0, false);
        return failures;
    }

    private static void check(List<String> failures, Tally tally, String key, int percent, boolean atLeast) {
        int count = tally.metrics().get(key).get("count");
        int total = tally.metrics().get(key).get("total");
        boolean ok = atLeast ? 100 * count >= percent * total : 100 * count <= percent * total;
        if (!ok) {
            failures.add(key + " " + count + "/" + total + ", cần " + (atLeast ? "từ " : "tối đa ") + percent + "%");
        }
    }

    private static <T> Map<String, Integer> sum(List<T> outcomes, ToIntFunction<T> count, ToIntFunction<T> total) {
        return Map.of("count", outcomes.stream().mapToInt(count).sum(),
                "total", outcomes.stream().mapToInt(total).sum());
    }

    /** @param error lý do ở {@code PlannerModelException}, {@code null} khi có đầu ra */
    static boolean isNetworkError(String error) {
        return error != null && NETWORK_ERROR.matcher(error).matches();
    }
}
