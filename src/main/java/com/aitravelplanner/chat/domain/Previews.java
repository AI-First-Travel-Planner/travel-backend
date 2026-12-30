package com.aitravelplanner.chat.domain;

import com.aitravelplanner.common.text.SearchText;

import java.util.Arrays;

/** Dòng xem trước của tin ({@code chat-api.md} v0.1 §3.1, §3.4): một dòng, tối đa {@link #MAX} ký tự. */
public final class Previews {

    static final int MAX = 80;
    private static final int BEFORE_MATCH = 20;
    private static final String CUT = "…";

    public static final String RECALLED = "Tin nhắn đã thu hồi";
    public static final String IMAGE = "Đã gửi một ảnh";
    public static final String PLACE = "Đã gửi một địa điểm";
    public static final String POST = "Đã gửi một bài viết";

    private Previews() {
    }

    public static String of(String text) {
        return window(oneLine(text), 0);
    }

    /** Đoạn chữ có chứa chỗ khớp {@code normalizedQuery} ({@link SearchText#normalize}). */
    public static String around(String text, String normalizedQuery) {
        int[] line = oneLine(text);
        // Bỏ dấu từng ký tự để biết chỗ khớp ứng với ký tự gốc nào.
        StringBuilder normalized = new StringBuilder();
        int[] origin = new int[line.length * 4 + 1];
        for (int i = 0; i < line.length; i++) {
            String n = SearchText.normalize(new String(line, i, 1));
            for (int k = 0; k < n.length(); k++) {
                if (normalized.length() == origin.length) {
                    origin = Arrays.copyOf(origin, origin.length * 2);
                }
                origin[normalized.length()] = i;
                normalized.append(n.charAt(k));
            }
        }
        int[] query = oneLine(normalizedQuery);
        int at = normalized.indexOf(new String(query, 0, query.length));
        return window(line, at < 0 ? 0 : Math.max(0, origin[at] - BEFORE_MATCH));
    }

    private static int[] oneLine(String text) {
        return text.strip().replaceAll("\\s+", " ").codePoints().toArray();
    }

    private static String window(int[] line, int wantedStart) {
        if (line.length <= MAX) {
            return new String(line, 0, line.length);
        }
        String head = wantedStart > 0 ? CUT : "";
        int room = MAX - head.length();
        if (line.length - wantedStart <= room) {
            return head + new String(line, wantedStart, line.length - wantedStart);
        }
        return head + new String(line, wantedStart, room - CUT.length()) + CUT;
    }
}
