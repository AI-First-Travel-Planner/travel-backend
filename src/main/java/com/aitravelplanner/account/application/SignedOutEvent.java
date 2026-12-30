package com.aitravelplanner.account.application;

import java.util.UUID;

/** Phát trong giao dịch đăng xuất (TASK-202). {@code token} là token vừa bị thu hồi: không ghi log, không lưu. */
public record SignedOutEvent(UUID accountId, String token) {

    @Override
    public String toString() {
        return "SignedOutEvent[]";
    }
}
