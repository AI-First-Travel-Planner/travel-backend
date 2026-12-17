package com.aitravelplanner.community.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/** Tên người dùng cộng đồng ({@code community-api.md} §2.1): đổi chữ thường rồi kiểm 3–30 ký tự {@code a-z 0-9 _}. */
public final class Usernames {

    private static final Pattern FORMAT = Pattern.compile("^[a-z0-9_]{3,30}$");

    private Usernames() {
    }

    public static String normalize(String raw) {
        return raw == null ? null : raw.toLowerCase(Locale.ROOT);
    }

    /** Kiểm chuỗi đã chuẩn hoá; chữ hoa ⇒ sai. */
    public static boolean isValid(String normalized) {
        return normalized != null && FORMAT.matcher(normalized).matches();
    }
}
