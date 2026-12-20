package com.aitravelplanner.notification.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.notification.application.NotificationDeviceService;
import com.aitravelplanner.notification.domain.PushPermission;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * {@code notification-api.md} v0.1 §2.5: đăng ký, gỡ máy nhận đẩy. Không cần {@code Idempotency-Key}. {@code fcmToken}
 * nhạy cảm: không ghi log, không trả lại.
 */
@RestController
public class NotificationDeviceController {

    private static final int MAX_TOKEN = 4096;
    private static final Pattern APP_VERSION = Pattern.compile("\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}");

    private final NotificationDeviceService service;

    public NotificationDeviceController(NotificationDeviceService service) {
        this.service = service;
    }

    @PutMapping(ApiPaths.NOTIFICATION_DEVICE)
    public ApiResponse<DeviceResponse> put(@CurrentAccount AccountRef account, @PathVariable String deviceId,
                                           @RequestBody(required = false) JsonNode body) {
        List<FieldErrorItem> errors = new ArrayList<>();
        UUID id = parse(deviceId);
        if (id == null) {
            errors.add(fieldError("deviceId"));
        }
        JsonNode b = body == null || !body.isObject() ? null : body;
        String token = text(b, "fcmToken");
        if (token == null || token.isEmpty() || token.length() > MAX_TOKEN) {
            errors.add(fieldError("fcmToken"));
        }
        String rawPermission = text(b, "permission");
        PushPermission permission = rawPermission == null ? null : PushPermission.fromValue(rawPermission);
        if (permission == null) {
            errors.add(fieldError("permission"));
        }
        String platform = text(b, "platform");
        if (!"android".equals(platform)) {
            errors.add(fieldError("platform"));
        }
        String appVersion = text(b, "appVersion");
        if (appVersion == null || !APP_VERSION.matcher(appVersion).matches()) {
            errors.add(fieldError("appVersion"));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        Instant updatedAt = service.register(account, id, token, permission, platform, appVersion);
        return ApiResponse.ok(new DeviceResponse(id, permission.value(), updatedAt));
    }

    /** Không có, của người khác hoặc sai dạng id ⇒ {@code 404 NOTIFICATION_DEVICE_NOT_FOUND}. */
    @DeleteMapping(ApiPaths.NOTIFICATION_DEVICE)
    public ApiResponse<DeletedResponse> delete(@CurrentAccount AccountRef account, @PathVariable String deviceId) {
        UUID id = parse(deviceId);
        if (id == null) {
            throw new ApiException(ErrorCode.NOTIFICATION_DEVICE_NOT_FOUND);
        }
        service.unregister(account, id);
        return ApiResponse.ok(new DeletedResponse(id, true));
    }

    private static String text(JsonNode body, String field) {
        if (body == null || !body.has(field) || !body.get(field).isTextual()) {
            return null;
        }
        return body.get(field).textValue();
    }

    private static UUID parse(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            return null;
        }
    }

    private static FieldErrorItem fieldError(String field) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }

    public record DeviceResponse(UUID deviceId, String permission, Instant updatedAt) {
    }

    public record DeletedResponse(UUID deviceId, boolean deleted) {
    }
}
