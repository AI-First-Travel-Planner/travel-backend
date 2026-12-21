package com.aitravelplanner.assistant.domain;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chọn ngày của lịch trình cần gửi AI (TASK-074 FR-T074-3) — hàm thuần. Chỉ bớt ngày khi câu nêu rõ "ngày N"; còn
 * nghi ngờ thì gửi đủ, vì thiếu ngày làm AI hiểu sai câu.
 */
public final class RelevantDays {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern DAY_WORD = Pattern.compile("\\bngay\\b");
    private static final Pattern DAY_NUMBER = Pattern.compile("\\bngay (\\d{1,2})\\b(?! ?[/.-] ?\\d| thang)");
    private static final Pattern RANGE = Pattern.compile("\\b(?:den|toi) ngay\\b|\\b(?:cac|moi|tat ca) ngay\\b|ngay \\d{1,2} ?-");
    /** Có thể kéo theo ngày không nêu, vd "Dời bảo tàng sang ngày 2". */
    private static final Pattern ACROSS_DAYS = Pattern.compile(
            "\\b(?:tu|den|toi|sang|qua|doi|chuyen|dua|ca)\\b");

    private RelevantDays() {
    }

    /** @param days số thứ tự mọi ngày của lịch trình */
    public static Set<Integer> select(String question, Set<Integer> days) {
        String text = MARKS.matcher(Normalizer.normalize(question.toLowerCase(Locale.ROOT).replace('đ', 'd'),
                Normalizer.Form.NFD)).replaceAll("").replaceAll("\\s+", " ");
        Set<Integer> named = new TreeSet<>();
        int numbered = 0;
        Matcher m = DAY_NUMBER.matcher(text);
        while (m.find()) {
            numbered++;
            named.add(Integer.parseInt(m.group(1)));
        }
        long mentions = DAY_WORD.matcher(text).results().count();
        boolean sure = numbered > 0 && numbered == mentions && days.containsAll(named)
                && !RANGE.matcher(text).find() && (named.size() == 2 || !ACROSS_DAYS.matcher(text).find());
        return sure ? named : Set.copyOf(days);
    }
}
