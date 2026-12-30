package com.aitravelplanner.notification.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.notification.application.NotificationSettingsService;
import com.aitravelplanner.notification.domain.NotificationSettings;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code notification-api.md} v0.2 §2.6: công tắc đẩy. PATCH chỉ gửi công tắc cần đổi; field vắng ⇒ giữ nguyên;
 * {@code null}, không phải boolean, hoặc field lạ ⇒ {@code 422 COMMON_VALIDATION_FAILED} tại field đó.
 */
@RestController
public class NotificationSettingsController {

    private static final String TRIP_CHANGES = "tripChanges";
    private static final String COMMUNITY = "community";
    private static final String MESSAGES = "messages";
    private static final Set<String> FIELDS = Set.of(TRIP_CHANGES, COMMUNITY, MESSAGES);

    private final NotificationSettingsService service;

    public NotificationSettingsController(NotificationSettingsService service) {
        this.service = service;
    }

    @GetMapping(ApiPaths.NOTIFICATION_SETTINGS)
    public ApiResponse<NotificationSettings> get(@CurrentAccount AccountRef account) {
        return ApiResponse.ok(service.get(account));
    }

    @PatchMapping(ApiPaths.NOTIFICATION_SETTINGS)
    public ApiResponse<NotificationSettings> patch(@CurrentAccount AccountRef account,
                                                   @RequestBody(required = false) JsonNode body) {
        if (body == null || !body.isObject()) {
            throw invalid(List.of(fieldError("body")));
        }
        List<FieldErrorItem> errors = new ArrayList<>();
        for (Iterator<String> it = body.fieldNames(); it.hasNext(); ) {
            String name = it.next();
            if (!FIELDS.contains(name) || !body.get(name).isBoolean()) {
                errors.add(fieldError(name));
            }
        }
        if (!errors.isEmpty()) {
            throw invalid(errors);
        }
        return ApiResponse.ok(service.patch(account, flag(body, TRIP_CHANGES), flag(body, COMMUNITY),
                flag(body, MESSAGES)));
    }

    private static Boolean flag(JsonNode body, String name) {
        return body.has(name) ? body.get(name).booleanValue() : null;
    }

    private static ApiException invalid(List<FieldErrorItem> errors) {
        return new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
    }

    private static FieldErrorItem fieldError(String field) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }
}
