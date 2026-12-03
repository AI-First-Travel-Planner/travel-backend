package com.aitravelplanner.common.text;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * So khớp chữ không phân biệt dấu/hoa thường ("da lat" khớp "Đà Lạt") — hàm thuần, không phụ thuộc extension
 * {@code unaccent} của PostgreSQL.
 */
public final class TextFold {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{Alnum}]+");

    private TextFold() {
    }

    /** Bỏ dấu, {@code đ → d}, chữ thường, mọi ký tự không phải chữ/số thành một khoảng trắng. {@code null ⇒ ""}. */
    public static String fold(String text) {
        if (text == null) {
            return "";
        }
        String noMarks = MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
        String ascii = noMarks.replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT);
        return NON_ALNUM.matcher(ascii).replaceAll(" ").trim();
    }

    /** {@code text} chứa {@code query} sau khi cùng {@link #fold}. Truy vấn rỗng ⇒ không khớp. */
    public static boolean contains(String text, String query) {
        String q = fold(query);
        return !q.isEmpty() && fold(text).contains(q);
    }
}
