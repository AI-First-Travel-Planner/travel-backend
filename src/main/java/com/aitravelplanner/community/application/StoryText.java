package com.aitravelplanner.community.application;

import java.util.regex.Pattern;

/**
 * Làm sạch lời kể ({@code community-api.md} v0.3 §2.12, AC-KP-62.6): giữ {@code **đậm**}, {@code *nghiêng*}, dòng
 * {@code - } và xuống dòng; bỏ thẻ HTML, tiêu đề, trích dẫn, mã, gạch ngang, liên kết, ảnh, giữ phần chữ. Hàm thuần.
 */
final class StoryText {

    private static final Pattern TAG = Pattern.compile("</?[A-Za-z][^<>]*+>");
    private static final Pattern COMMENT_MARK = Pattern.compile("<!--|-->");
    /** Chữ và địa chỉ có thể chứa một tầng ngoặc cùng loại. */
    private static final Pattern LINK = Pattern.compile("!?\\[([^\\[\\]\\n]*+(?:\\[[^\\[\\]\\n]*+][^\\[\\]\\n]*+)*+)]"
            + "\\([^()\\n]*+(?:\\([^()\\n]*+\\)[^()\\n]*+)*+\\)");
    /** Dòng chỉ có dấu mở, đóng khối mã, kèm tối đa tên ngôn ngữ. */
    private static final Pattern FENCE = Pattern.compile(
            "(?m)^[ \\t]{0,3}(?:`{3,}|~{3,})[ \\t]*[A-Za-z0-9+#._-]*[ \\t]*(?:\\n|\\z)");
    private static final Pattern LINE_MARK = Pattern.compile("(?m)^[ \\t]{0,3}(?:#{1,6}[ \\t]+|>[ \\t]*)+");
    private static final Pattern INLINE_MARK = Pattern.compile("`|~~");
    private static final int MAX_PASSES = 20;

    private StoryText() {
    }

    /** {@code null} khi không còn chữ nào. */
    static String clean(String raw) {
        if (raw == null) {
            return null;
        }
        String s = FENCE.matcher(raw.replace("\r\n", "\n").replace('\r', '\n')).replaceAll("");
        // Bỏ một dấu có thể ghép hai nửa còn lại thành dấu mới, nên lặp cả lượt tới khi không đổi.
        boolean stable = false;
        for (int i = 0; i < MAX_PASSES && !stable; i++) {
            String next = pass(s);
            stable = next.equals(s);
            s = next;
        }
        if (!stable) {
            // Cố tình lồng quá sâu: bỏ hẳn ký tự tạo thẻ, liên kết.
            s = pass(s.replaceAll("[<>\\[\\]~]", ""));
        }
        s = s.strip();
        return s.isEmpty() ? null : s;
    }

    private static String pass(String s) {
        String next = INLINE_MARK.matcher(s).replaceAll("");
        next = TAG.matcher(COMMENT_MARK.matcher(next).replaceAll("")).replaceAll("");
        next = LINK.matcher(next).replaceAll("$1");
        return LINE_MARK.matcher(next).replaceAll("");
    }
}
