package com.aitravelplanner.account.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Tham số kiểu {@code AccountRef}: tài khoản của người gọi, tra từ token — không bao giờ từ path/query/body (R-03).
 * Ví dụ: {@code getTrip(@CurrentAccount AccountRef account, @PathVariable UUID tripId)}.
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface CurrentAccount {
}
