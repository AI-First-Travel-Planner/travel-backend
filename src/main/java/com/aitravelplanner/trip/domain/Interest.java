package com.aitravelplanner.trip.domain;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** Danh mục sở thích AC-F07.6 (OQ-24, {@code account-api.md} §3.3). */
public enum Interest {
    FOOD("Ẩm thực"),
    NATURE("Thiên nhiên"),
    BEACH("Biển"),
    CULTURE_HISTORY("Văn hoá – lịch sử"),
    SHOPPING("Mua sắm"),
    ENTERTAINMENT("Vui chơi giải trí"),
    PHOTOGRAPHY("Chụp ảnh"),
    RELAXATION("Nghỉ dưỡng");

    /** Giá trị hợp lệ trên API, dùng cho {@code @Pattern}. */
    public static final String API_PATTERN =
            "food|nature|beach|culture_history|shopping|entertainment|photography|relaxation";

    private final String labelVi;

    Interest(String labelVi) {
        this.labelVi = labelVi;
    }

    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String labelVi() {
        return labelVi;
    }

    /** Giá trị lạ hoặc cũ ⇒ rỗng, không đoán. */
    public static Optional<Interest> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String normalized = code.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(i -> i.code().equals(normalized)).findFirst();
    }
}
