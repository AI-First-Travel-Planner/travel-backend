package com.aitravelplanner.account.api.dto;

import com.aitravelplanner.common.api.json.StrictInteger;
import com.aitravelplanner.common.api.json.StrictLong;
import com.aitravelplanner.common.api.json.StrictString;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.util.List;

/**
 * Body {@code PUT /account/me/travel-profile} ({@code account-api.md} §2.8). Field vắng = {@code null} = trống.
 * Enum nhận dạng chuỗi để bộ kiểm báo {@code ACCOUNT_PROFILE_ENUM_INVALID} tại trường (Jackson parse enum lỗi ⇒ 400).
 * Sai kiểu JSON ⇒ {@code 400} (TASK-004 §6, BUG-001): số nguyên chỉ nhận số nguyên JSON ({@code 10.5}, {@code "29"}
 * bị từ chối), trường chuỗi chỉ nhận chuỗi JSON ({@code 1}, {@code true} bị từ chối).
 * {@code updatedAt} nếu client gửi thì bị bỏ qua.
 */
public record TravelProfileRequest(@JsonDeserialize(using = StrictInteger.class) Integer age,
                                   @JsonDeserialize(contentUsing = StrictString.class) List<String> interests,
                                   @JsonDeserialize(using = StrictString.class) String travelStyle,
                                   @JsonDeserialize(using = StrictLong.class) Long usualBudgetVnd,
                                   @JsonDeserialize(using = StrictString.class) String preferredTransport) {

    @Override
    public String toString() {
        return "TravelProfileRequest[]";
    }
}
