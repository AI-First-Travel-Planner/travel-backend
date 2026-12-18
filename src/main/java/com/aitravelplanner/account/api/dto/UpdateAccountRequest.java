package com.aitravelplanner.account.api.dto;

import com.aitravelplanner.account.domain.DisplayNames;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Request {@code PATCH /account/me} ({@code account-api.md} v1.2 §2.16). {@code displayName} nhận nguyên nút JSON để
 * giá trị không phải chuỗi trả {@code 422} có lỗi trường thay vì {@code 400}. {@link #toString()} không in tên.
 */
public record UpdateAccountRequest(JsonNode displayName) {

    public DisplayNames.Input displayNameInput() {
        return input(displayName);
    }

    /** Nút JSON của {@code displayName} ⇒ {@link DisplayNames.Input}: vắng hoặc {@code null} ⇒ chưa gửi. */
    public static DisplayNames.Input input(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return DisplayNames.Input.ABSENT;
        }
        return new DisplayNames.Input(true, node.isTextual() ? node.textValue() : null);
    }

    @Override
    public String toString() {
        return "UpdateAccountRequest[]";
    }
}
