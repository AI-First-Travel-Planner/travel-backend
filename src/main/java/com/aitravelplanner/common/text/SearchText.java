package com.aitravelplanner.common.text;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** So chữ không phân biệt hoa thường, dấu tiếng Việt (AC-BE-40.6), dùng chung cho tìm địa điểm, người, tin nhắn. */
public final class SearchText {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private SearchText() {
    }

    /** Chữ thường → bỏ dấu → {@code đ} thành {@code d}. */
    public static String normalize(String text) {
        String lower = text.toLowerCase(Locale.ROOT).replace('đ', 'd');
        return MARKS.matcher(Normalizer.normalize(lower, Normalizer.Form.NFD)).replaceAll("");
    }

    /** Postgres không lưu được ký tự rỗng và nửa cặp thay thế Unicode. */
    public static boolean isStorable(String s) {
        return s.indexOf('\u0000') < 0 && s.codePoints().noneMatch(c -> c >= 0xD800 && c <= 0xDFFF);
    }
}
