package com.aitravelplanner.community.domain;

import java.util.regex.Pattern;

/** Tên người dùng cộng đồng ({@code community-api.md} §2.1): đổi chữ thường rồi kiểm 3–30 ký tự {@code a-z 0-9 _}. */
public final class Usernames {

    private static final Pattern FORMAT = Pattern.compile("^[a-z0-9_]{3,30}$");

    private Usernames() {
    }

    /** Chỉ đổi {@code A-Z} thành chữ thường; ký tự ngoài ASCII giữ nguyên để kiểm định dạng loại ra. */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            out.append(c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c);
        }
        return out.toString();
    }

    /** Kiểm chuỗi đã chuẩn hoá; chữ hoa ⇒ sai. */
    public static boolean isValid(String normalized) {
        return normalized != null && FORMAT.matcher(normalized).matches();
    }
}
