package com.aitravelplanner.account.application;

import java.util.regex.Pattern;

/** Số điện thoại Việt Nam ({@code account-api.md} v1.0 §2.11, §2.12; ADR-E06 P3). Hàm thuần. */
public final class PhoneNumbers {

    private static final Pattern E164_VN = Pattern.compile("\\+84[0-9]{9}");
    private static final Pattern LOCAL_VN = Pattern.compile("0[0-9]{9}");
    static final String INTERNAL_EMAIL_DOMAIN = "@phone.invalid";

    private PhoneNumbers() {
    }

    /** {@code +84} + 9 chữ số giữ nguyên; {@code 0} + 9 chữ số ⇒ {@code +84} + 9 chữ số; khác ⇒ {@code null}. */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        if (E164_VN.matcher(raw).matches()) {
            return raw;
        }
        if (LOCAL_VN.matcher(raw).matches()) {
            return "+84" + raw.substring(1);
        }
        return null;
    }

    /** Số E.164 lấy từ claim của token có phải số Việt Nam không. */
    public static boolean isSupported(String e164) {
        return e164 != null && E164_VN.matcher(e164).matches();
    }

    /** Email nội bộ gắn ở IdP (ADR-E06 P2): {@code <số bỏ +>@phone.invalid}. Không bao giờ ra response, log. */
    public static String internalEmail(String e164) {
        return e164.substring(1) + INTERNAL_EMAIL_DOMAIN;
    }
}
