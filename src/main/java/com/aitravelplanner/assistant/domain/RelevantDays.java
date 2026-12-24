package com.aitravelplanner.assistant.domain;

import java.text.Normalizer;
import java.time.DayOfWeek;
import com.aitravelplanner.planner.domain.DiningChoices.Meal;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chọn ngày của lịch trình cần gửi AI (TASK-074 FR-T074-3) — hàm thuần: ngày được nêu trong câu và ngày có nơi được
 * nhắc tên. Không nhận ra ngày nào ⇒ rỗng: không gửi lịch, nhờ sửa thì hỏi lại ngày.
 */
public final class RelevantDays {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern WHOLE = Pattern.compile(
            "\\b(?:ca chuyen|ca lich|toan bo|moi ngay|cac ngay|tat ca ngay|ca \\d{1,2} ngay)\\b");
    private static final Pattern RANGE = Pattern.compile(
            "\\bngay (\\d{1,2})(?: den | toi | ?- ?)(?:ngay )?(\\d{1,2})\\b(?! ?/| thang)");
    /** "ngày 2", "ngày 1 và 3", "ngày 1, 2"; không phải ngày tháng. */
    private static final Pattern NUMBERS = Pattern.compile(
            "\\bngay (\\d{1,2}(?:(?: ?, ?| va )\\d{1,2})*)\\b(?! ?[/.-] ?\\d| thang)");
    private static final Pattern DATE = Pattern.compile("\\b(\\d{1,2})(?: ?[/-] ?| thang )(\\d{1,2})\\b");
    private static final Pattern WEEKDAY = Pattern.compile("\\bngay thu (?:([2-7])|(hai|ba|tu|nam|sau|bay))\\b");
    private static final List<String> WEEKDAYS = List.of("hai", "ba", "tu", "nam", "sau", "bay");

    private static final Pattern ITINERARY = Pattern.compile(
            "\\blich(?: trinh)? (?:nay|hien tai|minh|cua (?:minh|toi|em|chung minh))\\b"
                    + "|\\bchuyen(?: di)? nay\\b.*\\b(?:day qua|kin qua|thua qua|hop ly|on khong|trung gio)\\b");

    private static final String SWAP = "\\b(?:doi|thay|them|chon) .{0,20}?\\b(?<!tham )";
    private static final Pattern SWAP_DINING = Pattern.compile(SWAP + "(?:quan|nha hang|cho an)\\b");
    private static final Pattern SWAP_LODGING = Pattern.compile(
            SWAP + "(?:khach san|cho o|noi o|cho ngu|homestay|resort|hostel|nha nghi)\\b");

    /** "ăn trưa", "bữa trưa", "trưa nay"; "tối nay", "ăn tối" — không lấy "tối" trần vì trùng "tôi" khi bỏ dấu. */
    private static final Pattern LUNCH = Pattern.compile("\\btrua\\b");
    private static final Pattern DINNER = Pattern.compile(
            "\\b(?:an|bua|buoi|quan|com|nha hang|cho an|di an) toi\\b|\\btoi (?:nay|mai|hom)\\b"
                    + "|\\btrua (?:va|hay|,|voi) toi\\b");
    private static final Pattern CAFE = Pattern.compile("\\b(?:ca phe|cafe|caphe|coffee|cf|tra sua)\\b");

    private RelevantDays() {
    }

    /** Bữa người dùng nêu trong câu (TASK-081 FR-T081-2); rỗng khi không nêu. */
    public static Set<Meal> meals(String question) {
        String text = plain(question);
        Set<Meal> out = EnumSet.noneOf(Meal.class);
        if (LUNCH.matcher(text).find()) {
            out.add(Meal.LUNCH);
        }
        if (DINNER.matcher(text).find()) {
            out.add(Meal.DINNER);
        }
        if (CAFE.matcher(text).find()) {
            out.add(Meal.CAFE);
        }
        return out;
    }

    /** Câu gọi đủ tên một trong các quán ({@code names}). */
    public static boolean namesAny(String question, List<String> names) {
        String text = plain(question);
        return names.stream().filter(n -> n != null && !n.isBlank())
                .anyMatch(n -> has(text, Pattern.quote(plain(n))));
    }

    /**
     * @param placeNames tên nơi của các hoạt động trong ngày
     * @param dining     tên các quán của ngày; phải gọi đủ tên, vì "đổi quán ăn", "nhà hàng khác" không chỉ ra ngày nào
     */
    public record Day(int index, LocalDate date, List<String> placeNames, List<String> dining) {
    }

    /**
     * @param earlier câu người dùng hỏi trước đó, mới trước; dùng khi câu này không nêu ngày ("muộn hơn 15 phút nữa")
     * @return số thứ tự ngày; rỗng khi không rõ
     */
    public static Set<Integer> select(String question, List<String> earlier, List<Day> days, LocalDate today) {
        if (days.size() == 1) {
            return Set.of(days.get(0).index());
        }
        Set<Integer> found = named(question, days, today);
        for (int i = 0; found.isEmpty() && i < earlier.size(); i++) {
            found = named(earlier.get(i), days, today);
        }
        return found;
    }

    /** Câu nói về lịch đang có, nên không trả lời được khi chưa rõ ngày. */
    public static boolean asksAboutItinerary(String question) {
        return ITINERARY.matcher(plain(question)).find();
    }

    /** Nhờ đổi hoặc thêm quán: phải rõ ngày. */
    public static boolean asksToChangeDining(String question) {
        return SWAP_DINING.matcher(plain(question)).find();
    }

    /** Nhờ đổi chỗ ở: phải rõ điểm đến. */
    public static boolean asksToChangeLodging(String question) {
        return SWAP_LODGING.matcher(plain(question)).find();
    }

    private static Set<Integer> named(String question, List<Day> days, LocalDate today) {
        String text = plain(question);
        Set<Integer> out = new TreeSet<>();
        if (WHOLE.matcher(text).find()) {
            add(out, days, d -> true);
            return out;
        }
        Matcher range = RANGE.matcher(text);
        while (range.find()) {
            int from = Integer.parseInt(range.group(1));
            int to = Integer.parseInt(range.group(2));
            add(out, days, d -> d.index() >= from && d.index() <= to);
        }
        Matcher numbers = NUMBERS.matcher(text);
        while (numbers.find()) {
            for (String n : numbers.group(1).split(" ?, ?| va ")) {
                int number = Integer.parseInt(n);
                // Lớn hơn số ngày của chuyến ⇒ người dùng nói ngày trong tháng
                add(out, days, d -> number <= days.size() ? d.index() == number
                        : d.date().getDayOfMonth() == number);
            }
        }
        Matcher date = DATE.matcher(text);
        while (date.find()) {
            int day = Integer.parseInt(date.group(1));
            int month = Integer.parseInt(date.group(2));
            add(out, days, d -> d.date().getDayOfMonth() == day && d.date().getMonthValue() == month);
        }
        Matcher weekday = WEEKDAY.matcher(text);
        while (weekday.find()) {
            int n = weekday.group(1) != null ? Integer.parseInt(weekday.group(1))
                    : WEEKDAYS.indexOf(weekday.group(2)) + 2;
            add(out, days, d -> d.date().getDayOfWeek() == DayOfWeek.of(n - 1));
        }
        if (has(text, "chu nhat")) {
            add(out, days, d -> d.date().getDayOfWeek() == DayOfWeek.SUNDAY);
        }
        if (has(text, "hom nay") || has(text, "(?:sang|trua|chieu|toi) nay")) {
            add(out, days, d -> d.date().equals(today));
        }
        if (has(text, "(?:ngay|sang|trua|chieu|toi) mai")) {
            add(out, days, d -> d.date().equals(today.plusDays(1)));
        }
        if (has(text, "ngay dau")) {
            add(out, days, d -> d == days.get(0));
        }
        if (has(text, "ngay cuoi(?! tuan)")) {
            add(out, days, d -> d == days.get(days.size() - 1));
        }
        add(out, days, d -> d.placeNames().stream().anyMatch(n -> mentions(text, plain(n)))
                || d.dining().stream().filter(n -> n != null && !n.isBlank())
                        .anyMatch(n -> has(text, Pattern.quote(plain(n)))));
        return out;
    }

    /** Cả tên, hoặc hai từ đầu ("bảo tàng", "bãi biển") vì người dùng hay gọi tắt. */
    private static boolean mentions(String text, String name) {
        String[] words = name.split(" ");
        return has(text, Pattern.quote(words.length < 3 ? name : words[0] + " " + words[1]));
    }

    private static boolean has(String text, String regex) {
        return Pattern.compile("(?<![a-z0-9])" + regex + "(?![a-z0-9])").matcher(text).find();
    }

    private static void add(Set<Integer> out, List<Day> days, Predicate<Day> matches) {
        days.stream().filter(matches).map(Day::index).forEach(out::add);
    }

    private static String plain(String text) {
        return MARKS.matcher(Normalizer.normalize(text.toLowerCase(Locale.ROOT).replace('đ', 'd').replace('–', '-'),
                Normalizer.Form.NFD)).replaceAll("").replaceAll("\\s+", " ").strip();
    }
}
