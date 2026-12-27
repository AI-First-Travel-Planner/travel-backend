package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel.Candidate;
import com.aitravelplanner.integrations.ai.PlannerModel.Day;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.ai.PlannerModel.Retained;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.domain.OptionDiversity;
import com.aitravelplanner.planner.domain.OptionDiversity.DayTarget;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.planner.domain.TripFrame;

import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Chấm đầu ra của một lần gọi AI trước khi pipeline sửa hay bù (EVAL-06, TASK-116 §6). Hàm thuần. */
final class PlannerOutputScorer {

    static final int EXPECTED_OPTIONS = 3;
    static final int EXTRAS_PER_DAY = 3;

    enum Metric {
        WELL_FORMED, IDS_VALID, RIGHT_PLACE, NO_RETAINED, NO_REPEAT, NO_EMPTY_DAY, EXTRA_OK, PACE_OK, OPTIONS_DIFFER;

        String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /**
     * @param passed   chỉ số không áp dụng cho lần gọi này thì không có trong map
     * @param problems lý do trượt, mỗi dòng bắt đầu bằng tên chỉ số
     */
    record Score(Map<Metric, Boolean> passed, List<String> problems) {
    }

    private final PlannerRequest request;
    private final Map<UUID, Candidate> candidates = new HashMap<>();
    private final Map<Integer, Day> days = new HashMap<>();
    private final Set<UUID> retained;
    private final Map<Metric, Boolean> passed = new EnumMap<>(Metric.class);
    private final List<String> problems = new ArrayList<>();

    private PlannerOutputScorer(PlannerRequest request) {
        this.request = request;
        request.candidates().forEach(c -> candidates.put(c.id(), c));
        request.days().forEach(d -> days.put(d.dayIndex(), d));
        this.retained = request.retained().stream().map(Retained::placeId).collect(Collectors.toSet());
    }

    /** @param error lý do lần gọi lỗi, {@code null} khi có đầu ra */
    static Score score(PlannerRequest request, PlannerResponse response, String error) {
        PlannerOutputScorer scorer = new PlannerOutputScorer(request);
        if (error != null || response == null) {
            // Không có đầu ra: các chỉ số chặn trượt, chỉ số báo cáo không tính
            scorer.fail(Metric.WELL_FORMED, error == null ? "không có đầu ra" : error);
            scorer.fail(Metric.IDS_VALID, "không có đầu ra");
        } else {
            scorer.scoreOutput(response);
        }
        return new Score(Collections.unmodifiableMap(scorer.passed), List.copyOf(scorer.problems));
    }

    private void scoreOutput(PlannerResponse response) {
        for (Metric m : List.of(Metric.WELL_FORMED, Metric.IDS_VALID, Metric.RIGHT_PLACE, Metric.NO_REPEAT,
                Metric.EXTRA_OK)) {
            passed.put(m, true);
        }
        if (!retained.isEmpty()) {
            passed.put(Metric.NO_RETAINED, true);
        }
        List<OptionChoice> options = response.options() == null ? List.of() : response.options();
        if (options.size() != EXPECTED_OPTIONS) {
            fail(Metric.WELL_FORMED, options.size() + " phương án");
        } else if (!PlanPipeline.isWellFormed(response, request.calendarDays())) {
            fail(Metric.WELL_FORMED, "thiếu ngày, trùng ngày hoặc thiếu buổi");
        }
        List<Set<UUID>> mainSets = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i) != null && options.get(i).days() != null) {
                mainSets.add(scoreOption("PA" + (i + 1), options.get(i)));
            }
        }
        scorePace(options);
        scoreDiversity(mainSets);
    }

    /**
     * Không ngày nào nhiều địa điểm hơn {@code targetPlaces}; tổng của phương án 1, 2 đạt mức tối thiểu của nhịp dày,
     * vừa (TASK-139 §10). Chỉ tính khi dữ liệu cho phép đủ ba nhịp.
     */
    private void scorePace(List<OptionChoice> options) {
        List<DayTarget> targets = targets(request);
        if (OptionDiversity.reachablePaces(targets, usable(request)) < EXPECTED_OPTIONS) {
            return;
        }
        passed.put(Metric.PACE_OK, true);
        for (OptionPace pace : OptionPace.values()) {
            String option = "PA" + (pace.ordinal() + 1);
            if (options.size() <= pace.ordinal() || options.get(pace.ordinal()) == null
                    || options.get(pace.ordinal()).days() == null) {
                fail(Metric.PACE_OK, option + ": không có");
                continue;
            }
            int total = 0;
            for (DayChoice day : options.get(pace.ordinal()).days()) {
                Day requested = day == null ? null : days.get(day.dayIndex());
                if (requested == null) {
                    continue;
                }
                int count = (int) slots(day).values().stream().flatMap(List::stream).filter(candidates::containsKey)
                        .count();
                int target = requested.targetPlaces().toList().get(pace.ordinal());
                total += count;
                if (count > target) {
                    fail(Metric.PACE_OK, option + " ngày " + day.dayIndex() + ": " + count + " địa điểm, tối đa "
                            + target);
                }
            }
            if (pace == OptionPace.RELAXED) {
                continue; // nhịp thưa không có mức tối thiểu
            }
            int least = OptionDiversity.minimumPlaces(OptionDiversity.total(targets, pace),
                    OptionDiversity.total(targets, OptionPace.values()[pace.ordinal() + 1]));
            if (total < least) {
                fail(Metric.PACE_OK, option + ": " + total + " địa điểm, cần từ " + least);
            }
        }
    }

    static List<DayTarget> targets(PlannerRequest request) {
        return request.days().stream().map(d -> new DayTarget(d.destinationId(), d.targetPlaces().toList())).toList();
    }

    /** Địa điểm dùng được theo điểm đến, cùng cách đếm với pipeline (TASK-139 §6.2). */
    static Map<UUID, Integer> usable(PlannerRequest request) {
        Set<UUID> retained = request.retained().stream().map(Retained::placeId).collect(Collectors.toSet());
        Map<UUID, Integer> usable = new HashMap<>();
        request.candidates().stream()
                .filter(c -> c.type() == PlaceType.ATTRACTION && c.visitDurationMinutes() != null
                        && !retained.contains(c.id()))
                .forEach(c -> usable.merge(c.destinationId(), 1, Integer::sum));
        return usable;
    }

    /** @return bộ địa điểm ba buổi, chỉ gồm ID có trong ứng viên */
    private Set<UUID> scoreOption(String option, OptionChoice choice) {
        Set<UUID> main = new HashSet<>();
        for (DayChoice day : choice.days()) {
            if (day == null) {
                continue;
            }
            String where = option + " ngày " + day.dayIndex();
            Map<String, List<UUID>> slots = slots(day);
            int known = 0;
            for (Map.Entry<String, List<UUID>> slot : slots.entrySet()) {
                for (UUID id : checkIds(where + " " + slot.getKey(), day.dayIndex(), slot.getValue())) {
                    known++;
                    if (!main.add(id)) {
                        fail(Metric.NO_REPEAT, where + ": " + name(id));
                    }
                }
            }
            Day requested = days.get(day.dayIndex());
            if (requested != null && hasRoom(requested)) {
                passed.putIfAbsent(Metric.NO_EMPTY_DAY, true);
                if (known == 0) {
                    fail(Metric.NO_EMPTY_DAY, where);
                }
            }
        }
        for (DayChoice day : choice.days()) {
            if (day != null) {
                scoreExtras(option + " ngày " + day.dayIndex(), day, main);
            }
        }
        return main;
    }

    private void scoreExtras(String where, DayChoice day, Set<UUID> main) {
        List<UUID> known = checkIds(where + " extra", day.dayIndex(), day.extra());
        if (day.extra().size() != EXTRAS_PER_DAY) {
            fail(Metric.EXTRA_OK, where + ": " + day.extra().size() + " địa điểm");
        }
        // Pipeline bỏ ID lạ, nên địa điểm dự phòng đó không dùng được
        if (known.size() != day.extra().size()) {
            fail(Metric.EXTRA_OK, where + ": " + (day.extra().size() - known.size())
                    + " địa điểm không có trong ứng viên");
        }
        if (new HashSet<>(known).size() != known.size()) {
            fail(Metric.EXTRA_OK, where + ": trùng trong extra");
        }
        known.stream().filter(main::contains)
                .forEach(id -> fail(Metric.EXTRA_OK, where + ": đã có ở ba buổi, " + name(id)));
    }

    /** Kiểm ID, điểm đến, loại, địa điểm giữ lại. @return các ID có trong ứng viên, giữ thứ tự */
    private List<UUID> checkIds(String where, int dayIndex, List<UUID> ids) {
        List<UUID> known = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            UUID id = ids.get(i);
            Candidate c = id == null ? null : candidates.get(id);
            if (c == null) {
                fail(Metric.IDS_VALID, where + " vị trí " + (i + 1) + ": " + (id == null ? "không đọc được" : id));
                continue;
            }
            known.add(id);
            Day day = days.get(dayIndex);
            if (c.type() != PlaceType.ATTRACTION) {
                fail(Metric.RIGHT_PLACE, where + ": không phải điểm tham quan, " + c.name());
            } else if (day != null && !day.destinationId().equals(c.destinationId())) {
                fail(Metric.RIGHT_PLACE, where + ": sai điểm đến, " + c.name());
            }
            if (retained.contains(id)) {
                fail(Metric.NO_RETAINED, where + ": " + c.name());
            }
        }
        return known;
    }

    /** Chỉ tính khi đủ địa điểm để làm khác, cùng điều kiện với pipeline (TASK-139 §6.2). */
    private void scoreDiversity(List<Set<UUID>> mainSets) {
        if (mainSets.size() < 2 || !OptionDiversity.enoughPlaces(targets(request), usable(request))) {
            return;
        }
        // Không tính địa điểm giữ lại (FR-T139-3)
        int reusing = OptionDiversity.reusingPairs(mainSets.stream().map(s -> s.stream()
                .filter(id -> !retained.contains(id)).collect(Collectors.toSet())).toList());
        passed.put(Metric.OPTIONS_DIFFER, true);
        if (reusing > 0) {
            fail(Metric.OPTIONS_DIFFER, reusing + " cặp dùng lại quá nửa");
        }
    }

    /** Còn khoảng trống liền từ 2 giờ sau khi trừ hoạt động giữ lại của ngày. */
    private boolean hasRoom(Day day) {
        if (day.windowStart() == null || day.windowEnd() == null) {
            return false;
        }
        LocalTime free = day.windowStart();
        List<Retained> taken = request.retained().stream().filter(r -> r.dayIndex() == day.dayIndex())
                .sorted(Comparator.comparing(Retained::startTime)).toList();
        for (Retained r : taken) {
            if (longEnough(free, r.startTime())) {
                return true;
            }
            free = r.endTime().isAfter(free) ? r.endTime() : free;
        }
        return longEnough(free, day.windowEnd());
    }

    private static boolean longEnough(LocalTime from, LocalTime to) {
        return Duration.between(from, to).compareTo(TripFrame.SHORT_WINDOW) >= 0;
    }

    private static Map<String, List<UUID>> slots(DayChoice day) {
        Map<String, List<UUID>> slots = new LinkedHashMap<>();
        slots.put("sáng", day.morning() == null ? List.of() : day.morning());
        slots.put("chiều", day.afternoon() == null ? List.of() : day.afternoon());
        slots.put("tối", day.evening() == null ? List.of() : day.evening());
        return slots;
    }

    private String name(UUID id) {
        return candidates.get(id).name();
    }

    private void fail(Metric metric, String reason) {
        passed.put(metric, false);
        problems.add(metric.key() + ": " + reason);
    }
}
