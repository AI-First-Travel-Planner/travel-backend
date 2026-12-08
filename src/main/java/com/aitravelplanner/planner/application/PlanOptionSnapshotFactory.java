package com.aitravelplanner.planner.application;

import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.place.api.dto.PlaceResponse;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.ScheduledPlan;
import com.aitravelplanner.planner.domain.StayChoices;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Dựng bản chụp {@code plan_option.snapshot} theo {@code PlanOption} ({@code itinerary-api.md} §3.2 → §3.5, §3.8),
 * trừ {@code id}, {@code jobId}, {@code rank}, {@code kind}, {@code createdAt} (đã là cột) — TASK-015 §5b.
 * Lựa chọn lưu trú/ăn uống theo TASK-028 (§3.7); chỉ có chặng liên tỉnh (TASK-012), chưa có chặng nội thành.
 */
@Component
public class PlanOptionSnapshotFactory {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final ObjectMapper json;

    public PlanOptionSnapshotFactory(ObjectMapper json) {
        this.json = json;
    }

    public String toJson(GeneratedOption option, PlanningInput input, Map<UUID, Place> places) {
        try {
            return json.writeValueAsString(snapshot(option, input, places));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize plan option snapshot", e);
        }
    }

    Map<String, Object> snapshot(GeneratedOption option, PlanningInput input, Map<UUID, Place> places) {
        Map<UUID, List<PlanValidator.Warning>> warnings = new LinkedHashMap<>();
        option.warnings().forEach(w -> warnings.computeIfAbsent(w.activityId(), k -> new ArrayList<>()).add(w));

        List<Object> days = new ArrayList<>();
        List<List<Place>> diningByDay = option.stayChoices().diningByDay();
        for (ScheduledPlan.Day day : option.plan().days()) {
            List<Object> activities = new ArrayList<>();
            for (ScheduledPlan.Activity a : day.activities()) {
                Map<String, Object> act = new LinkedHashMap<>();
                act.put("id", a.id());
                act.put("date", a.date().toString());
                act.put("startTime", a.startTime().format(HH_MM));
                act.put("endTime", a.endTime().format(HH_MM));
                act.put("place", PlaceResponse.from(places.get(a.place().id())));
                act.put("isPinned", a.pinned()); // hoạt động giữ lại khi tạo lại mang cờ của nó (TASK-023)
                act.put("isManuallyEdited", a.manuallyEdited());
                List<Object> ws = new ArrayList<>();
                for (PlanValidator.Warning w : warnings.getOrDefault(a.id(), List.of())) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("type", w.type().value());
                    m.put("relatedActivityId", null);
                    ws.add(m);
                }
                act.put("warnings", ws);
                activities.add(act);
            }
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("date", day.date().toString());
            d.put("dayIndex", day.dayIndex());
            d.put("destinationId", day.destinationId());
            d.put("isIntercityTravelDay", day.isIntercityTravelDay());
            d.put("activities", activities);
            d.put("legs", legs(day));
            int i = day.dayIndex() - 1;
            d.put("diningOptions", i < diningByDay.size() ? dining(diningByDay.get(i)) : List.of());
            days.add(d);
        }

        List<Object> unscheduled = new ArrayList<>();
        for (ScheduledPlan.UnscheduledSuggestion u : option.plan().unscheduledSuggestions()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("place", PlaceResponse.from(places.get(u.place().id())));
            m.put("reason", u.reason().value());
            m.put("date", u.date() == null ? null : u.date().toString());
            unscheduled.add(m);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("violations", List.of());
        out.put("calendarDays", input.calendarDays());
        out.put("timezone", input.timezone());
        out.put("days", days);
        out.put("unscheduledSuggestions", unscheduled);
        out.put("lodgingOptions", lodging(option.stayChoices().lodging()));
        out.put("costEstimate", cost(option.costEstimate()));
        return out;
    }

    /** {@code LodgingOptions} §3.7: {@code isUsedForCost} chỉ ở hạng 1; mốc đo khoảng cách chưa chốt (CQ-IT-05). */
    private static List<Object> lodging(List<StayChoices.LodgingOptions> options) {
        List<Object> out = new ArrayList<>();
        for (StayChoices.LodgingOptions o : options) {
            List<Object> choices = new ArrayList<>();
            for (int k = 0; k < o.choices().size(); k++) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("rank", k + 1);
                c.put("place", PlaceResponse.from(o.choices().get(k)));
                c.put("distance", unknown("meters"));
                c.put("isUsedForCost", k == 0);
                choices.add(c);
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("destinationId", o.destinationId());
            m.put("choices", choices);
            out.add(m);
        }
        return out;
    }

    /** {@code DiningOption} §3.7: hạng theo thứ tự, {@code isUsedForCost} chỉ ở hạng 1. */
    private static List<Object> dining(List<Place> places) {
        List<Object> out = new ArrayList<>();
        for (int k = 0; k < places.size(); k++) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("rank", k + 1);
            c.put("place", PlaceResponse.from(places.get(k)));
            c.put("isUsedForCost", k == 0);
            out.add(c);
        }
        return out;
    }

    /**
     * Ngày liên tỉnh: đúng một chặng {@code intercity}, phương tiện {@code null} (chưa đề xuất được — FR-BE-29),
     * thời lượng/khoảng cách/chi phí {@code unknown} ({@code itinerary-api.md} v0.3 §3.6, TASK-012). Chặng nội thành
     * chưa có (FR-BE-29).
     */
    private static List<Object> legs(ScheduledPlan.Day day) {
        if (!day.isIntercityTravelDay()) {
            return List.of();
        }
        Map<String, Object> leg = new LinkedHashMap<>();
        leg.put("id", com.aitravelplanner.common.id.UuidV7.next());
        leg.put("scope", "intercity");
        leg.put("fromActivityId", null);
        leg.put("toActivityId", null);
        leg.put("fromDestinationId", day.intercityLeg().fromDestinationId());
        leg.put("toDestinationId", day.intercityLeg().toDestinationId());
        leg.put("transportMode", null);
        leg.put("duration", unknown("minutes"));
        leg.put("distance", unknown("meters"));
        leg.put("cost", unknown("amountVnd"));
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("name", "Chưa có dữ liệu tuyến");
        source.put("isEstimate", true);
        source.put("updatedAt", null);
        leg.put("source", source);
        leg.put("routeStatus", "unavailable");
        return List.of(leg);
    }

    private static Map<String, Object> unknown(String valueField) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(valueField, null);
        m.put("status", "unknown");
        return m;
    }

    private static Map<String, Object> cost(CostEstimate c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("isEstimate", c.isEstimate());
        m.put("totalVnd", c.totalVnd());
        m.put("budgetVnd", c.budgetVnd());
        m.put("isOverBudget", c.isOverBudget());
        m.put("overBudgetVnd", c.overBudgetVnd());
        m.put("isIncomplete", c.isIncomplete());
        m.put("notIncluded", c.notIncluded().stream().map(CostEstimate.CostCategory::value).toList());
        m.put("travelerCountUsed", c.travelerCountUsed());
        m.put("isTravelerCountAssumed", c.isTravelerCountAssumed());
        List<Object> categories = new ArrayList<>();
        for (CostEstimate.CategoryCost cc : c.categories()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("category", cc.category().value());
            x.put("amountVnd", cc.amountVnd());
            x.put("status", cc.status().value());
            x.put("basedOnTopChoice", cc.basedOnTopChoice());
            List<Object> sources = new ArrayList<>();
            for (CostEstimate.Source s : cc.sources()) {
                Map<String, Object> sm = new LinkedHashMap<>();
                sm.put("name", s.name());
                sm.put("updatedAt", s.updatedAt() == null ? null : s.updatedAt().toString());
                sources.add(sm);
            }
            x.put("sources", sources);
            categories.add(x);
        }
        m.put("categories", categories);
        m.put("calculatedAt", c.calculatedAt().toString());
        return m;
    }
}
