package com.aitravelplanner.integrations.ai;

import com.aitravelplanner.place.domain.Place.PlaceType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bản mock tất định của {@link PlannerModel} (ADR-E07; TASK-011 §6). Chọn kịch bản theo {@code budgetVnd}; mặc định
 * phương án {@code k} lấy địa điểm tham quan của điểm đến theo id tăng dần, xoay vòng từ vị trí {@code k − 1},
 * mỗi ngày tối đa 2 sáng + 1 chiều. Chỉ dùng ID trong {@code candidates}. Không dùng ở prod.
 */
public class MockPlannerModel implements PlannerModel {

    static final long AI_UNAVAILABLE = 1_000_001L;
    static final long NO_OPTION = 1_000_002L;
    static final long TWO_OPTIONS = 1_000_005L;
    private static final int PER_DAY_MORNING = 2;
    private static final int PER_DAY_AFTERNOON = 1;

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

        Map<UUID, List<UUID>> attractions = new HashMap<>();
        for (Candidate c : request.candidates()) {
            if (c.type() == PlaceType.ATTRACTION) {
                attractions.computeIfAbsent(c.destinationId(), k -> new ArrayList<>()).add(c.id());
            }
        }
        attractions.values().forEach(list -> list.sort(Comparator.naturalOrder()));

        List<OptionChoice> options = new ArrayList<>();
        for (int k = 1; k <= optionCount; k++) {
            Map<UUID, Integer> cursor = new HashMap<>();
            List<DayChoice> days = new ArrayList<>();
            for (Day day : request.days()) {
                List<UUID> pool = attractions.getOrDefault(day.destinationId(), List.of());
                int start = cursor.getOrDefault(day.destinationId(), k - 1);
                List<UUID> picked = new ArrayList<>();
                int take = Math.min(PER_DAY_MORNING + PER_DAY_AFTERNOON, pool.size());
                for (int i = 0; i < take; i++) {
                    picked.add(pool.get((start + i) % pool.size()));
                }
                cursor.put(day.destinationId(), start + take);
                int split = Math.min(PER_DAY_MORNING, picked.size());
                days.add(new DayChoice(day.dayIndex(), List.copyOf(picked.subList(0, split)),
                        List.copyOf(picked.subList(split, picked.size())), List.of()));
            }
            options.add(new OptionChoice(List.copyOf(days)));
        }
        return new PlannerResponse(List.copyOf(options));
    }
}
