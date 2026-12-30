package com.aitravelplanner.community.application;

import java.util.regex.Pattern;

/**
 * Làm sạch lời kể ({@code community-api.md} v0.3 §2.12, AC-KP-62.6): giữ {@code **đậm**}, {@code *nghiêng*}, dòng
 * {@code - } và xuống dòng; bỏ thẻ HTML, tiêu đề, trích dẫn, mã, gạch ngang, liên kết, ảnh, giữ phần chữ. Hàm thuần.
 * Mỗi mẫu có giới hạn độ dài nên thời gian chạy không tăng vọt với đầu vào cố tình xấu.
 */
final class StoryText {

    private static final Pattern TAG = Pattern.compile("</?[A-Za-z][^<>]{0,500}>");
    private static final Pattern COMMENT_MARK = Pattern.compile("<!--|-->");
    private static final Pattern LINK = Pattern.compile("!?\\[([^\\[\\]\\n]{0,500})]\\([^()\\n]{0,1000}\\)");
    private static final Pattern FENCE = Pattern.compile("(?m)^[ \\t]{0,3}(?:`{3,}|~{3,})[^\\n]*(?:\\n|\\z)");
    private static final Pattern LINE_MARK = Pattern.compile("(?m)^[ \\t]{0,3}(?:#{1,6}[ \\t]+|>[ \\t]*)+");
    private static final int MAX_PASSES = 20;

    private StoryText() {
    }

    /** {@code null} khi không còn chữ nào. */
    static String clean(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.replace("\r\n", "\n").replace('\r', '\n');
        s = FENCE.matcher(s).replaceAll("");
        // Bỏ một thẻ có thể ghép hai nửa còn lại thành thẻ mới, nên lặp tới khi không đổi.
        for (int i = 0; i < MAX_PASSES; i++) {
            String next = COMMENT_MARK.matcher(TAG.matcher(s).replaceAll("")).replaceAll("");
            next = LINK.matcher(next).replaceAll("$1");
            if (next.equals(s)) {
                break;
            }
            s = next;
            if (i == MAX_PASSES - 1) {
                s = s.replace("<", "").replace(">", "");
            }
        }
        s = LINE_MARK.matcher(s).replaceAll("").replace("`", "").replace("~~", "");
        s = s.strip();
        return s.isEmpty() ? null : s;
    }
}
