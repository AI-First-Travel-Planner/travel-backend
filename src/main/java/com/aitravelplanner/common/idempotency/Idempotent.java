package com.aitravelplanner.common.idempotency;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Đánh dấu handler bắt buộc header {@code Idempotency-Key} và xử lý theo R-BE-02:
 * cùng key + cùng body ⇒ phát lại response đầu kèm {@code Idempotent-Replayed: true}, không chạy handler lần hai.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {

    /** Bean đổi body khi lưu và khi phát lại; mặc định nguyên văn. */
    Class<? extends IdempotentBodyCodec> codec() default IdempotentBodyCodec.Identity.class;
}
