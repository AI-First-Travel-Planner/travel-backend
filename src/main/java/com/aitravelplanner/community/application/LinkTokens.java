package com.aitravelplanner.community.application;

import java.security.SecureRandom;
import java.util.Base64;

/** {@code linkToken}: 16 byte {@link SecureRandom}, base64url không đệm, 22 ký tự (TASK-052 FR-T052-4). */
public final class LinkTokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    private LinkTokens() {
    }

    public static String next() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
