package com.aitravelplanner.account.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Handler (hoặc controller) gọi được khi token hợp lệ nhưng chưa có tài khoản ATP.
 * Mặc định mọi endpoint cần đăng nhập trả {@code 403 ACCOUNT_NOT_REGISTERED} ({@code account-api.md} §1.1);
 * contract chỉ miễn {@code POST /account/me}.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface AllowUnregistered {
}
