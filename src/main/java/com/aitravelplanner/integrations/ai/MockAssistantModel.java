package com.aitravelplanner.integrations.ai;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Bản giả tất định của {@link AssistantModel} theo chữ trong câu ({@code assistant-api.md} §5). */
class MockAssistantModel implements AssistantModel {

    private static final Pattern DAY = Pattern.compile("ngày (\\d{1,2})");
    private static final Pattern DATE = Pattern.compile("(\\d{1,2})/(\\d{1,2})/(\\d{4})");
    private static final Pattern DAYS = Pattern.compile("(\\d{1,2}) ngày");
    private static final Pattern MILLION = Pattern.compile("(\\d{1,3}) triệu");
    private static final Pattern PEOPLE = Pattern.compile("(\\d{1,2}) người");
    private static final Pattern MOVE = Pattern.compile("dời ngày (\\d{1,2}) sang ngày (\\d{1,2})");
    private static final List<String> WEEK = List.of("T2", "T3", "T4", "T5", "T6", "T7", "CN");
    private static final Pattern HOURS_PART = Pattern.compile("(T[2-7]|CN)(?:-(T[2-7]|CN))? (.+)");

    @Override
    public Reply reply(Request r) {
        String q = r.question().toLowerCase(Locale.ROOT);
        if (q.contains("lỗi hệ thống")) {
            throw new AssistantModelException("mock failure", false);
        }
        if (q.contains("đặt vé")) {
            return new Reply(Outcome.UNSUPPORTED, "", List.of(), List.of());
        }
        if (q.contains("quán cà phê")) {
            return new Reply(Outcome.CHANGE, "", List.of(), cafe(r, q));
        }
        if (q.contains("đổi quán ăn") || q.contains("đổi khách sạn")) {
            return new Reply(Outcome.CHANGE, "", List.of(), choice(r, q));
        }
        Matcher move = MOVE.matcher(q);
        boolean moves = move.find();
        if (moves || q.contains("bắt đầu muộn hơn") || q.contains("đi nhẹ hơn") || q.contains("đổi điểm đầu ngày")
                || q.contains("thêm ngày")) {
            int target = moves ? Integer.parseInt(move.group(2)) : 0;
            return new Reply(Outcome.CHANGE, "", List.of(), changes(r, q, target));
        }
        if (r.draft() != null && (q.contains("lên lịch") || r.draft().known() != null)) {
            Plan plan = plan(r, q);
            return new Reply(Outcome.ANSWER, plan.intent() == Intent.PLAN ? "Nghe vui đó!" : "Mình trả lời bạn nhé.",
                    List.of(), List.of(), plan);
        }
        return new Reply(Outcome.ANSWER, "Mình gợi ý vài nơi để bạn tham khảo nhé.", r.places().stream()
                .filter(p -> !"lodging".equals(p.type())).limit(3)
                .map(p -> new Suggestion(p.id(), "Hợp với điều bạn đang tìm.")).toList(), List.of());
    }

    /** "Lên lịch {điểm đến} N ngày", "dd/MM/yyyy", "N triệu", "N người", "thôi không đi". */
    private static Plan plan(Request r, String q) {
        List<String> stops = r.draft().supportedDestinations().stream()
                .filter(d -> q.contains(d.toLowerCase(Locale.ROOT))).toList();
        Matcher date = DATE.matcher(q);
        Integer days = number(DAYS, q);
        Integer million = number(MILLION, q);
        Integer people = number(PEOPLE, q);
        LocalDate start = date.find() ? LocalDate.of(Integer.parseInt(date.group(3)),
                Integer.parseInt(date.group(2)), Integer.parseInt(date.group(1))) : null;
        Intent intent = q.contains("thôi không đi") ? Intent.CANCEL : q.contains("lên lịch") || !stops.isEmpty()
                || start != null || days != null || million != null || people != null ? Intent.PLAN : Intent.NONE;
        return new Plan(intent, stops, false, start, null, days, million == null ? null : million * 1_000_000L, null,
                null, people, List.of(), null, null);
    }

    private static Integer number(Pattern pattern, String q) {
        Matcher m = pattern.matcher(q);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    /** Nơi đầu danh sách khác nơi đang chọn. */
    private static List<Change> choice(Request r, String q) {
        if (r.trip() == null) {
            return List.of();
        }
        boolean dining = q.contains("đổi quán ăn");
        Matcher m = DAY.matcher(q);
        int index = m.find() ? Integer.parseInt(m.group(1)) : 1;
        Meal meal = !dining ? null : q.contains("trưa") ? Meal.LUNCH : q.contains("tối") ? Meal.DINNER : null;
        Set<UUID> current = Stream.concat(
                        r.trip().days().stream().filter(d -> dining && d.dayIndex() == index)
                                .flatMap(d -> Stream.concat(Stream.of(d.lunch(), d.dinner()), d.cafes().stream())),
                        r.trip().lodging().stream().filter(s -> !dining).map(Stay::choice))
                .filter(Objects::nonNull).map(Choice::id).collect(Collectors.toSet());
        return r.places().stream()
                .filter(p -> (dining ? "dining" : "lodging").equals(p.type()) && !current.contains(p.id())
                        && !(dining && isCafe(p.name())))
                .limit(1)
                .map(p -> new Change(dining ? Operation.SET_DINING : Operation.SET_LODGING, null, p.id(),
                        dining ? index : null, null, null, meal, null)).toList();
    }

    /** "Thêm / đổi / bỏ một quán cà phê ngày N". */
    private static List<Change> cafe(Request r, String q) {
        if (r.trip() == null) {
            return List.of();
        }
        Matcher m = DAY.matcher(q);
        int index = m.find() ? Integer.parseInt(m.group(1)) : 1;
        List<Choice> cafes = r.trip().days().stream().filter(d -> d.dayIndex() == index)
                .flatMap(d -> d.cafes().stream()).toList();
        if (q.contains("bỏ")) {
            return cafes.isEmpty() ? List.of() : List.of(new Change(Operation.REMOVE_DINING, null,
                    cafes.get(cafes.size() - 1).id(), index, null, null, Meal.CAFE, null));
        }
        Set<UUID> used = r.trip().days().stream().filter(d -> d.dayIndex() == index)
                .flatMap(d -> Stream.concat(Stream.of(d.lunch(), d.dinner()), d.cafes().stream()))
                .filter(Objects::nonNull).map(Choice::id).collect(Collectors.toSet());
        UUID replaced = q.contains("thêm") || cafes.isEmpty() ? null : cafes.get(0).id();
        return r.places().stream().filter(p -> "dining".equals(p.type()) && isCafe(p.name())
                        && !used.contains(p.id())).limit(1)
                .map(p -> new Change(Operation.SET_DINING, null, p.id(), index, null, null, Meal.CAFE, replaced))
                .toList();
    }

    private static boolean isCafe(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.contains("cà phê") || n.contains("coffee") || n.contains("cafe");
    }

    private static List<Change> changes(Request r, String q, int moveTo) {
        Matcher m = DAY.matcher(q);
        int index = m.find() ? Integer.parseInt(m.group(1)) : 1;
        List<Activity> day = r.trip() == null ? List.of() : r.trip().days().stream()
                .filter(d -> d.dayIndex() == index && d.activities() != null).flatMap(d -> d.activities().stream()).toList();
        if (day.isEmpty()) {
            return List.of();
        }
        Activity first = day.get(0);
        Activity last = day.get(day.size() - 1);
        if (moveTo > 0) {
            return List.of(new Change(Operation.MOVE_DAY, last.id(), null, moveTo, null, null));
        }
        if (q.contains("bắt đầu muộn hơn")) {
            return day.stream().map(a -> new Change(Operation.SET_TIME, a.id(), null, null,
                    a.startTime().plusMinutes(60), a.endTime().plusMinutes(60))).toList();
        }
        if (q.contains("đi nhẹ hơn")) {
            return List.of(new Change(Operation.REMOVE, last.id(), null, null, null, null));
        }
        Set<String> used = r.trip().days().stream().filter(d -> d.activities() != null).flatMap(d -> d.activities().stream()).map(Activity::name)
                .collect(Collectors.toSet());
        LocalDate date = r.trip().days().stream().filter(d -> d.dayIndex() == index).map(Day::date)
                .filter(Objects::nonNull).findFirst().orElse(null);
        PlaceInfo free = r.places().stream().filter(p -> "attraction".equals(p.type()) && !used.contains(p.name())
                        && (date == null || !closedOn(p.openingHours(), date.getDayOfWeek())))
                .findFirst().orElse(null);
        if (free == null) {
            return List.of();
        }
        if (q.contains("đổi điểm đầu ngày")) {
            return List.of(new Change(Operation.REPLACE_PLACE, first.id(), free.id(), null, null, null));
        }
        LocalTime start = last.endTime().plusMinutes(60);
        return List.of(new Change(Operation.ADD, null, free.id(), index, start, null));
    }

    /** Đọc giờ dạng chữ {@code T2 đóng; T3-CN 08:00-17:00} (BUG-010). Chưa biết giờ ⇒ coi như mở. */
    static boolean closedOn(String hours, DayOfWeek day) {
        if (hours == null) {
            return false;
        }
        for (String part : hours.split(";\\s*")) {
            Matcher m = HOURS_PART.matcher(part.trim());
            if (m.matches()) {
                int from = WEEK.indexOf(m.group(1)) + 1;
                int to = m.group(2) == null ? from : WEEK.indexOf(m.group(2)) + 1;
                if (day.getValue() >= from && day.getValue() <= to) {
                    return "đóng".equals(m.group(3).trim());
                }
            }
        }
        return false;
    }
}
