package com.aitravelplanner.assistant.domain;

import java.util.regex.Pattern;

/**
 * Che email và số điện thoại Việt Nam trong chữ người dùng gõ trước khi gửi AI (TASK-074 FR-T074-3) — hàm thuần. Tên
 * người và địa chỉ không nhận ra được bằng luật, nên App nhắc người dùng không gõ thông tin riêng.
 */
public final class PersonalData {

    private static final Pattern EMAIL = Pattern.compile("[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}-]+(?:\\.[\\p{L}\\p{N}-]+)+");
    /** {@code 0} hoặc {@code +84}, {@code 84} rồi 9 chữ số, cách nhau tối đa một dấu cách, chấm hoặc gạch. */
    private static final Pattern PHONE = Pattern.compile("(?<![\\p{N}])(?:\\+?84|0)(?:[ .-]?\\d){9}(?!\\p{N})");

    private PersonalData() {
    }

    public static String mask(String text) {
        return PHONE.matcher(EMAIL.matcher(text).replaceAll("[email]")).replaceAll("[số điện thoại]");
    }
}
