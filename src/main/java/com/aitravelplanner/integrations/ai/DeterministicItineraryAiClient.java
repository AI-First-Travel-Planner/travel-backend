package com.aitravelplanner.integrations.ai;

import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Bộ xếp lịch theo tiêu chí, <b>không dùng AI</b> — dùng khi chưa có khoá Gemini. Chạy trên dữ liệu thật đã cấp, không
 * bịa địa điểm; vẫn qua bộ kiểm ràng buộc.
 * <ol>
 *   <li>Xếp place theo {@code matchScore} giảm dần; bằng điểm ⇒ theo số trong mã P1, P2, … P10.</li>
 *   <li>Lấp khung giờ Java đã tính cho từng ngày; quán ăn chỉ vào khung bữa ăn; không chờ mở cửa quá {@link #MAX_WAIT}.</li>
 *   <li>Thời lượng lấy đúng {@code avgVisitMinutes}; place thiếu thời lượng không được xếp, không gán mặc định.</li>
 *   <li>Mỗi phương án không dùng lại place của phương án trước; place được chia đều cho các phương án và các ngày.
 *       Không đủ place cho ít nhất 2 hoạt động mỗi ngày ⇒ trả ít phương án hơn, không bù.</li>
 *   <li>Ưu tiên place vừa phần ngân sách còn lại; ngày chưa có hoạt động nào mới nhận place vượt, phần vượt được báo.</li>
 * </ol>
 */
public class DeterministicItineraryAiClient implements ItineraryAiClient {

    static final int ACTIVITIES_PER_DAY = 4;
    private static final int MIN_ACTIVITIES_PER_DAY = 2;
    /** Khoảng trống giữa hai hoạt động để di chuyển, nghỉ. Không phải ETA đã xác minh. */
    static final int GAP_BETWEEN_ACTIVITIES_MINUTES = 30;
    static final Duration MAX_WAIT = Duration.ofMinutes(60);
    static final String RESTAURANT = "RESTAURANT";
    /** Khung bữa ăn: sáng, trưa, tối. */
    static final LocalTime[][] MEAL_WINDOWS = {
            {LocalTime.of(7, 0), LocalTime.of(9, 0)},
            {LocalTime.of(11, 0), LocalTime.of(13, 30)},
            {LocalTime.of(17, 30), LocalTime.of(20, 30)}};
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    @Override
    public String modelName() {
        return "rule-based-v3";
    }

    @Override
    public boolean usesLanguageModel() {
        return false;
    }

    @Override
    public AiPlanSet propose(AiPlanRequest request) {
        List<AiPlanRequest.Candidate> ranked = new ArrayList<>(request.places());
        ranked.sort(Comparator.comparingInt((AiPlanRequest.Candidate c) ->
                        c.matchScore() == null ? 0 : c.matchScore()).reversed()
                .thenComparingInt(c -> aliasNumber(c.id()))
                .thenComparing(AiPlanRequest.Candidate::id));
        Set<String> taken = new HashSet<>();
        if (request.existingPlans() != null) {
            request.existingPlans().forEach(taken::addAll);
        }
        long requiredDays = Math.max(1, request.dayWindows().stream()
                .filter(AiPlanRequest.DayWindow::activityRequired).count());
        List<AiPlanDraft> plans = new ArrayList<>();
        for (int plansLeft = request.maxPlans(); plansLeft > 0; plansLeft--) {
            long unused = ranked.stream().filter(c -> !taken.contains(c.id()) && hasDuration(c)).count();
            // Chia đều place còn lại để đủ phương án, mỗi phương án cần ít nhất 2 hoạt động mỗi ngày; thiếu ⇒ ít phương án hơn
            long affordablePlans = Math.max(1, Math.min(plansLeft, unused / (requiredDays * MIN_ACTIVITIES_PER_DAY)));
            // Chia đều cả place hợp sở thích, để phương án nào cũng khớp ít nhất 1 sở thích khi đủ dữ liệu (AC-F38)
            long matchedUnused = ranked.stream().filter(c -> !taken.contains(c.id()) && hasDuration(c) && isMatched(c))
                    .count();
            int matchedShare = (int) ((matchedUnused + affordablePlans - 1) / affordablePlans);
            AiPlanDraft plan = buildPlan(request, ranked, taken, (int) (unused / affordablePlans), matchedShare);
            if (plan == null) {
                break;
            }
            plans.add(plan);
            plan.days().forEach(d -> d.activities().forEach(a -> taken.add(a.placeId())));
        }
        return new AiPlanSet(plans);
    }

    private static boolean hasDuration(AiPlanRequest.Candidate c) {
        return c.avgVisitMinutes() != null && c.avgVisitMinutes() > 0;
    }

    private static boolean isMatched(AiPlanRequest.Candidate c) {
        return c.matchedInterests() != null && !c.matchedInterests().isEmpty();
    }

    /**
     * Một phương án dùng tối đa {@code placeShare} place, chia cho các ngày còn lại để ngày sau không trống; không lấp
     * được ngày bắt buộc ⇒ {@code null}, không tạo phương án thiếu ngày.
     */
    private AiPlanDraft buildPlan(AiPlanRequest request, List<AiPlanRequest.Candidate> ranked, Set<String> taken,
                                  int placeShare, int matchedShare) {
        int matchedLeft = matchedShare;
        int people = request.numPeople() == null || request.numPeople() < 1 ? 1 : request.numPeople();
        long remaining = request.budgetForPlaces() == null ? Long.MAX_VALUE : request.budgetForPlaces();
        Set<String> used = new HashSet<>(taken);
        List<AiPlanDraft.Day> days = new ArrayList<>();
        int total = 0;
        long requiredDaysLeft = request.dayWindows().stream().filter(AiPlanRequest.DayWindow::activityRequired).count();
        for (AiPlanRequest.DayWindow window : request.dayWindows()) {
            List<AiPlanDraft.Item> items = new ArrayList<>();
            if (window.activitiesAllowed()) {
                LocalTime cursor = parse(window.earliestStart());
                LocalTime dayEnd = parse(window.latestEnd());
                long fairShare = (placeShare - total) / Math.max(1, requiredDaysLeft);
                int dayCap = (int) Math.max(1, Math.min(ACTIVITIES_PER_DAY, fairShare));
                while (items.size() < dayCap && cursor != null) {
                    Slot slot = nextSlot(ranked, used, cursor, dayEnd, people, remaining, matchedLeft > 0);
                    if (slot == null) {
                        slot = nextSlot(ranked, used, cursor, dayEnd, people, remaining, true);
                    }
                    if (slot == null && items.isEmpty() && window.activityRequired()) {
                        slot = nextSlot(ranked, used, cursor, dayEnd, people, Long.MAX_VALUE, true);
                    }
                    if (slot == null) {
                        break;
                    }
                    items.add(new AiPlanDraft.Item(slot.place.id(), slot.start.format(HH_MM), slot.end.format(HH_MM),
                            (RESTAURANT.equals(slot.place.type()) ? "Dùng bữa tại " : "Tham quan ") + slot.place.name()));
                    used.add(slot.place.id());
                    if (isMatched(slot.place)) {
                        matchedLeft--;
                    }
                    if (slot.place.estimatedCost() != null && remaining != Long.MAX_VALUE) {
                        remaining -= costOf(slot.place, people);
                    }
                    LocalTime next = slot.end.plusMinutes(GAP_BETWEEN_ACTIVITIES_MINUTES);
                    cursor = next.isBefore(slot.end) ? null : next; // qua nửa đêm
                }
            }
            if (items.isEmpty() && window.activityRequired()) {
                return null;
            }
            if (window.activityRequired()) {
                requiredDaysLeft--;
            }
            total += items.size();
            days.add(new AiPlanDraft.Day(window.dayNumber(), "Ngày " + window.dayNumber(), items));
        }
        return total == 0 ? null : new AiPlanDraft(days);
    }

    private static long costOf(AiPlanRequest.Candidate c, int people) {
        boolean perPerson = c.priceUnit() == null || "per_person".equals(c.priceUnit());
        return perPerson ? c.estimatedCost() * people : c.estimatedCost();
    }

    private record Slot(AiPlanRequest.Candidate place, LocalTime start, LocalTime end) {
    }

    private static Slot nextSlot(List<AiPlanRequest.Candidate> ranked, Set<String> used, LocalTime cursor,
                                 LocalTime dayEnd, int people, long remaining, boolean allowMatched) {
        for (AiPlanRequest.Candidate c : ranked) {
            if (used.contains(c.id()) || !hasDuration(c) || (!allowMatched && isMatched(c))) {
                continue;
            }
            if (c.estimatedCost() != null && remaining != Long.MAX_VALUE && costOf(c, people) > remaining) {
                continue;
            }
            LocalTime opens = parse(c.opensAt());
            LocalTime closes = parse(c.closesAt());
            LocalTime start = opens != null && cursor.isBefore(opens) ? opens : cursor;
            if (Duration.between(cursor, start).compareTo(MAX_WAIT) > 0) {
                continue;
            }
            if (RESTAURANT.equals(c.type()) && !inMealWindow(start)) {
                continue;
            }
            LocalTime end = start.plusMinutes(c.avgVisitMinutes());
            if (!end.isAfter(start) || end.isAfter(dayEnd) || (closes != null && end.isAfter(closes))) {
                continue;
            }
            return new Slot(c, start, end);
        }
        return null;
    }

    /** "P12" ⇒ 12; mã khác dạng ⇒ lớn nhất (xếp sau). */
    static int aliasNumber(String id) {
        if (id != null && id.length() > 1 && id.charAt(0) == 'P') {
            try {
                return Integer.parseInt(id.substring(1));
            } catch (NumberFormatException ignored) {
                // rơi xuống dưới
            }
        }
        return Integer.MAX_VALUE;
    }

    private static boolean inMealWindow(LocalTime t) {
        for (LocalTime[] w : MEAL_WINDOWS) {
            if (!t.isBefore(w[0]) && !t.isAfter(w[1])) {
                return true;
            }
        }
        return false;
    }

    private static LocalTime parse(String hhmm) {
        if (hhmm == null) {
            return null;
        }
        try {
            return LocalTime.parse(hhmm, HH_MM);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
