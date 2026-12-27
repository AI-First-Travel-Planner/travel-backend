package com.aitravelplanner.integrations.ai;

import com.aitravelplanner.place.domain.Place.PlaceType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Bản mock tất định của {@link PlannerModel} (ADR-E07; TASK-011 §6). Chọn kịch bản theo {@code budgetVnd}; mặc định
 * phương án {@code k} lấy địa điểm tham quan của điểm đến theo id tăng dần (chưa biết thời lượng đứng sau), xoay vòng từ
 * vị trí {@code k − 1}; ba phương án có 4, 3, 2 nơi mỗi ngày (TASK-138), tối đa 2 buổi sáng, còn lại buổi chiều. Không lặp
 * địa điểm trong một phương án: thiếu địa điểm thì chia đều cho các ngày. Chỉ dùng ID trong {@code candidates}. Không
 * dùng ở prod.
 * <p>Tạo lại (TASK-024 FR-T024-4): bỏ địa điểm của {@code retained} khỏi mọi ngày; ngày có {@code r} hoạt động giữ
 * lại chọn bớt đi {@code r} địa điểm. {@code retained = []} ⇒ như trên. Mock không tính giờ trống: hoạt
 * động giữ lại dài có thể khiến địa điểm mock chọn không có chỗ xếp.
 */
public class MockPlannerModel implements PlannerModel {

    static final long AI_UNAVAILABLE = 1_000_001L;
    static final long NO_OPTION = 1_000_002L;
    static final long TWO_OPTIONS = 1_000_005L;
    private static final int PER_DAY_MORNING = 2;
    private static final int[] PER_DAY = {4, 3, 2};

    @Override
    public String modelId() {
        return "mock";
    }

    @Override
    public String promptVersion() {
        return "mock";
    }

    @Override
    public PlannerResponse plan(PlannerRequest request) {
        if (request.budgetVnd() == AI_UNAVAILABLE) {
            throw new PlannerModelException("mock: AI service unavailable");
        }
        if (request.budgetVnd() == NO_OPTION) {
            List<DayChoice> empty = request.days().stream()
                    .map(d -> new DayChoice(d.dayIndex(), List.of(), List.of(), List.of()))
                    .toList();
            return new PlannerResponse(List.of(new OptionChoice(empty)));
        }
        int optionCount = request.budgetVnd() == TWO_OPTIONS ? 2 : 3;

        Set<UUID> retainedPlaces = new HashSet<>();
        Map<Integer, Integer> retainedPerDay = new HashMap<>();
        for (Retained r : request.retained()) {
            retainedPlaces.add(r.placeId());
            retainedPerDay.merge(r.dayIndex(), 1, Integer::sum);
        }
        Map<UUID, List<Candidate>> attractions = new HashMap<>();
        for (Candidate c : request.candidates()) {
            if (c.type() == PlaceType.ATTRACTION && !retainedPlaces.contains(c.id())) {
                attractions.computeIfAbsent(c.destinationId(), k -> new ArrayList<>()).add(c);
            }
        }
        attractions.values().forEach(list -> list.sort(Comparator
                .comparing((Candidate c) -> c.visitDurationMinutes() == null).thenComparing(Candidate::id)));

        List<OptionChoice> options = new ArrayList<>();
        for (int k = 1; k <= optionCount; k++) {
            Map<UUID, Integer> used = new HashMap<>();
            Map<UUID, Integer> daysLeft = new HashMap<>();
            request.days().forEach(d -> daysLeft.merge(d.destinationId(), 1, Integer::sum));
            List<DayChoice> days = new ArrayList<>();
            for (Day day : request.days()) {
                List<Candidate> pool = attractions.getOrDefault(day.destinationId(), List.of());
                int from = used.getOrDefault(day.destinationId(), 0);
                int left = pool.size() - from;
                int sharing = daysLeft.merge(day.destinationId(), -1, Integer::sum) + 1;
                int perDay = Math.max(0, PER_DAY[k - 1] - retainedPerDay.getOrDefault(day.dayIndex(), 0));
                int take = Math.min(perDay, (left + sharing - 1) / sharing);
                List<UUID> picked = new ArrayList<>();
                for (int i = 0; i < take; i++) {
                    picked.add(pool.get((k - 1 + from + i) % pool.size()).id());
                }
                used.put(day.destinationId(), from + take);
                int split = Math.min(PER_DAY_MORNING, picked.size());
                days.add(new DayChoice(day.dayIndex(), List.copyOf(picked.subList(0, split)),
                        List.copyOf(picked.subList(split, picked.size())), List.of()));
            }
            options.add(new OptionChoice(List.copyOf(days)));
        }
        return new PlannerResponse(List.copyOf(options));
    }
}
