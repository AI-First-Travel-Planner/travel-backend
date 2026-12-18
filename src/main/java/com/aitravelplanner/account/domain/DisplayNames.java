package com.aitravelplanner.account.domain;

/**
 * Tên hiển thị của tài khoản ({@code account-api.md} v1.2 §3.1, TASK-067): cắt khoảng trắng hai đầu, 1–50 ký tự đếm theo
 * code point như {@code varchar(50)} của Postgres. Tên là PII — không ghi log.
 */
public final class DisplayNames {

    public static final int MAX = 50;

    private DisplayNames() {
    }

    /** Tên người dùng gửi lên đã chuẩn hoá; {@code null} khi thiếu, rỗng hoặc dài quá. */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String name = raw.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > MAX) {
            return null;
        }
        return name;
    }

    /** Tên lấy từ claim {@code name} của token: cắt còn {@value #MAX} ký tự thay vì báo lỗi; rỗng ⇒ {@code null}. */
    public static String fromClaim(String claim) {
        if (claim == null) {
            return null;
        }
        String name = claim.strip();
        if (name.codePointCount(0, name.length()) > MAX) {
            name = name.substring(0, name.offsetByCodePoints(0, MAX)).strip();
        }
        return name.isEmpty() ? null : name;
    }

    /**
     * Trường {@code displayName} của request. {@code given}: có trong body và khác {@code null}; {@code text}:
     * {@code null} khi giá trị không phải chuỗi.
     */
    public record Input(boolean given, String text) {

        public static final Input ABSENT = new Input(false, null);

        /** Giá trị hợp lệ đã chuẩn hoá, hoặc {@code null}. */
        public String normalized() {
            return given ? normalize(text) : null;
        }

        @Override
        public String toString() {
            return "DisplayNames.Input[given=" + given + "]";
        }
    }
}
