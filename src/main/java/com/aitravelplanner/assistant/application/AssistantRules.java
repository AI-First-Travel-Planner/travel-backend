package com.aitravelplanner.assistant.application;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** Hằng số của {@code assistant-api.md}. */
public final class AssistantRules {

    /** Ngày tính lượt theo giờ Việt Nam (§3.5). */
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    public static final int MAX_TEXT = 1_000;
    static final int TITLE_LENGTH = 60;
    static final int HISTORY = 6;
    static final int MAX_PLACES = 120;
    static final int MAX_SUGGESTIONS = 5;
    static final int MAX_REASON = 200;
    static final int MAX_ANSWER = 2_000;
    /** Quá hạn này mà chưa có trả lời ⇒ {@code failed} (§2.2). */
    static final Duration REPLY_TIMEOUT = Duration.ofSeconds(60);
    static final Duration RESTORE_WINDOW = Duration.ofSeconds(30);
    /** Dọn sau hạn hoàn tác và sau hạn trả lời, để lượt của câu đang chờ kịp hoàn. */
    static final Duration PURGE_AFTER = Duration.ofMinutes(2);
    static final int QUOTA_KEPT_DAYS = 7;

    private AssistantRules() {
    }

    static LocalDate quotaDay(Instant at) {
        return at.atZone(ZONE).toLocalDate();
    }

    static Instant resetsAt(LocalDate day) {
        return day.plusDays(1).atStartOfDay(ZONE).toInstant();
    }

    /** Dài hơn {@code max} ký tự ⇒ cắt và thêm "…"; không cắt đôi emoji. */
    static String cut(String text, int max) {
        return text.codePointCount(0, text.length()) <= max ? text
                : text.substring(0, text.offsetByCodePoints(0, max)).stripTrailing() + "…";
    }
}
