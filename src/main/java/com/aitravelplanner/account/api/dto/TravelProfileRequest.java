package com.aitravelplanner.account.api.dto;

import java.util.List;

/**
 * Body {@code PUT /account/me/travel-profile} ({@code account-api.md} §2.8). Field vắng = {@code null} = trống.
 * Enum nhận dạng chuỗi để bộ kiểm báo {@code ACCOUNT_PROFILE_ENUM_INVALID} tại trường (Jackson parse enum lỗi ⇒ 400).
 * {@code updatedAt} nếu client gửi thì bị bỏ qua.
 */
public record TravelProfileRequest(Integer age, List<String> interests, String travelStyle, Long usualBudgetVnd,
                                   String preferredTransport) {

    @Override
    public String toString() {
        return "TravelProfileRequest[]";
    }
}
