package com.aitravelplanner.planner.application;

import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.place.api.dto.PlaceResponse;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.DaySelection;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.IntracityLeg;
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
 * Lựa chọn lưu trú/ăn uống theo TASK-028 (§3.7); chặng liên tỉnh (TASK-012) rồi chặng nội thành (TASK-030).
 */
@Component
public class PlanOptionSnapshotFactory {

    /** Khoá đường vẽ của chặng nội thành trong bản chụp — chỉ dùng nội bộ (TASK-032 FR-T032-2). */
    public static final String ENCODED_POLYLINE = "encodedPolyline";
    /** {@code Leg.scope} của chặng liên tỉnh (§3.6). */
    static final String INTERCITY_SCOPE = "intercity";
    /** Nguồn chặng liên tỉnh khi chuyến đi đã chọn phương tiện mà bảng không có dòng (TASK-036 §5). */
    static final String NO_INTERCITY_DATA = "Chưa có dữ liệu chặng liên tỉnh";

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
        List<List<DiningChoices.Choice>> diningByDay = option.stayChoices().diningByDay();
        for (ScheduledPlan.Day day : option.plan().days()) {
            List<Object> activities = new ArrayList<>();
            for (ScheduledPlan.Activity a : day.activities()) {
                Map<String, Object> act = new LinkedHashMap<>();
                act.put("id", a.id());
                act.put("date", a.date().toString());
                act.put("startTime", a.startTime().format(HH_MM));
                act.put("endTime", a.endTime().format(HH_MM));
                act.put("place", PlaceResponse.forStorage(places.get(a.place().id())
                        .inDestination(day.destinationId())));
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
            int i = day.dayIndex() - 1;
            d.put("legs", legs(day, option.intracityLegsOfDay(option.plan().days().indexOf(day))));
            d.put("diningOptions", i < diningByDay.size() ? dining(diningByDay.get(i)) : List.of());
            days.add(d);
        }

        List<Object> unscheduled = new ArrayList<>();
        for (ScheduledPlan.UnscheduledSuggestion u : option.plan().unscheduledSuggestions()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("place", PlaceResponse.forStorage(places.get(u.place().id())));
            m.put("reason", u.reason().value());
            m.put("date", u.date() == null ? null : u.date().toString());
            unscheduled.add(m);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pace", option.pace() == null ? null : option.pace().value());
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
                c.put("place", PlaceResponse.forStorage(o.choices().get(k)));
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

    /**
     * {@code DiningOption} §3.7 v0.13: trưa, tối, cà phê; {@code rank} từ 1 trong từng bữa; {@code isUsedForCost} ở quán
     * trưa, tối đang chọn, không bao giờ ở cà phê (TASK-080).
     */
    private static List<Object> dining(List<DiningChoices.Choice> choices) {
        List<Object> out = new ArrayList<>();
        Map<DiningChoices.Meal, Integer> ranks = new java.util.EnumMap<>(DiningChoices.Meal.class);
        for (DiningChoices.Choice choice : choices) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("meal", choice.meal().value());
            c.put("rank", ranks.merge(choice.meal(), 1, Integer::sum));
            c.put("isSelected", choice.selected());
            c.put("place", PlaceResponse.forStorage(choice.place()));
            c.put("isUsedForCost", choice.usedForCost());
            out.add(c);
        }
        return out;
    }

    /**
     * Ngày liên tỉnh: một chặng {@code intercity} đứng đầu, phương tiện theo chuyến đi, thời lượng/khoảng cách/nguồn từ
     * bảng chặng liên tỉnh, thiếu ⇒ {@code unknown}; chi phí {@code unknown} ({@code itinerary-api.md} v0.6 §3.6,
     * TASK-012, TASK-036). Sau đó chặng nội
     * thành theo thứ tự hoạt động (TASK-030 FR-T030-8); chi phí chặng nội thành chưa tính.
     */
    private static List<Object> legs(ScheduledPlan.Day day, List<IntracityLeg> intracity) {
        List<Object> out = new ArrayList<>();
        if (day.isIntercityTravelDay()) {
            out.add(intercityLeg(day));
        }
        for (IntracityLeg l : intracity) {
            Map<String, Object> leg = new LinkedHashMap<>();
            leg.put("id", com.aitravelplanner.common.id.UuidV7.next());
            leg.put("scope", "intracity");
            leg.put("fromActivityId", l.fromActivityId());
            leg.put("toActivityId", l.toActivityId());
            leg.put("fromDestinationId", day.destinationId());
            leg.put("toDestinationId", day.destinationId());
            leg.put("transportMode", l.transportMode().value());
            leg.put("duration", measure("minutes", l.durationMinutes()));
            leg.put("distance", measure("meters", l.distanceMeters()));
            leg.put("cost", unknown("amountVnd"));
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("name", l.sourceName());
            source.put("isEstimate", true);
            source.put("updatedAt", l.sourceUpdatedAt() == null ? null : l.sourceUpdatedAt().toString());
            leg.put("source", source);
            leg.put("routeStatus", l.routeAvailable() ? "available" : "unavailable");
            // Khoá nội bộ: đi tới itinerary_leg khi chọn phương án, bỏ khỏi danh sách phương án (TASK-032 FR-T032-2).
            leg.put(ENCODED_POLYLINE, l.routeAvailable() ? l.encodedPolyline() : null);
            out.add(leg);
        }
        return out;
    }

    private static Map<String, Object> measure(String valueField, Integer value) {
        if (value == null) {
            return unknown(valueField);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(valueField, value);
        m.put("status", "known");
        return m;
    }

    private static Map<String, Object> intercityLeg(ScheduledPlan.Day day) {
        Map<String, Object> leg = new LinkedHashMap<>();
        leg.put("id", com.aitravelplanner.common.id.UuidV7.next());
        leg.put("scope", INTERCITY_SCOPE);
        leg.put("fromActivityId", null);
        leg.put("toActivityId", null);
        leg.put("fromDestinationId", day.intercityLeg().fromDestinationId());
        leg.put("toDestinationId", day.intercityLeg().toDestinationId());
        DaySelection.IntercityLeg l = day.intercityLeg();
        leg.put("transportMode", l.transportMode() == null ? null : l.transportMode().value());
        leg.put("duration", l.hasData() ? measure("minutes", l.durationMinutes()) : unknown("minutes"));
        leg.put("distance", l.hasData() ? measure("meters", l.distanceMeters()) : unknown("meters"));
        leg.put("cost", unknown("amountVnd")); // CQ-IT-04
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("name", l.hasData() ? l.sourceName()
                : l.transportMode() != null ? NO_INTERCITY_DATA : "Chưa có dữ liệu tuyến");
        source.put("isEstimate", true);
        source.put("updatedAt", l.hasData() && l.sourceUpdatedAt() != null ? l.sourceUpdatedAt().toString() : null);
        leg.put("source", source);
        leg.put("routeStatus", "unavailable");
        return leg;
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
