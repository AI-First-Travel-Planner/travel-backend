package com.aitravelplanner.collab.domain;

import java.security.SecureRandom;
import java.util.Locale;

/** Mã tham gia ({@code collab-api.md} §2.4): 6 ký tự, bỏ {@code 0 O 1 I L} vì dễ đọc nhầm. */
public final class JoinCodes {

    static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    static final int LENGTH = 6;
    private static final SecureRandom RANDOM = new SecureRandom();

    private JoinCodes() {
    }

    public static String next() {
        StringBuilder out = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return out.toString();
    }

    /** Bỏ khoảng trắng, viết hoa. {@code null} khi không thể là mã. */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String code = raw.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        return code.length() == LENGTH && code.chars().allMatch(c -> ALPHABET.indexOf(c) >= 0) ? code : null;
    }
}
