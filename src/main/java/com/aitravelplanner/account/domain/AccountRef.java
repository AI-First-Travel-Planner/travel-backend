package com.aitravelplanner.account.domain;

import java.util.UUID;

/** Mã tài khoản ATP của người gọi, luôn lấy từ token (R-03) — nhận qua {@code @CurrentAccount}. */
public record AccountRef(UUID id) {
}
