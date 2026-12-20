package com.aitravelplanner.notification.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.notification.api.dto.NotificationResponse;
import com.aitravelplanner.notification.application.NotificationService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** {@code notification-api.md} v0.1 §2.1–2.4: hộp thông báo. Không cần {@code Idempotency-Key}. */
@RestController
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    /** {@code limit}/{@code offset} ngoài khoảng ⇒ {@code 422 COMMON_VALIDATION_FAILED}. */
    @GetMapping(ApiPaths.NOTIFICATION_NOTIFICATIONS)
    public ApiResponse<List<NotificationResponse>> list(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        NotificationService.Page p = service.list(account, unreadOnly, limit, offset);
        return ApiResponse.page(p.items().stream().map(NotificationResponse::from).toList(),
                new ApiResponse.Pagination(p.limit(), p.offset(), p.total()));
    }

    @PostMapping(ApiPaths.NOTIFICATION_READ)
    public ApiResponse<ReadResponse> read(@CurrentAccount AccountRef account, @PathVariable String notificationId) {
        NotificationService.ReadResult r = service.read(account, notificationId);
        return ApiResponse.ok(new ReadResponse(NotificationResponse.from(r.notification()), r.unreadCount()));
    }

    @PostMapping(ApiPaths.NOTIFICATION_READ_ALL)
    public ApiResponse<ReadAllResponse> readAll(@CurrentAccount AccountRef account) {
        NotificationService.ReadAllResult r = service.readAll(account);
        return ApiResponse.ok(new ReadAllResponse(r.markedCount(), r.unreadCount()));
    }

    @GetMapping(ApiPaths.NOTIFICATION_UNREAD_COUNT)
    public ApiResponse<UnreadCountResponse> unreadCount(@CurrentAccount AccountRef account) {
        return ApiResponse.ok(new UnreadCountResponse(service.unreadCount(account)));
    }

    public record ReadResponse(NotificationResponse notification, long unreadCount) {
    }

    public record ReadAllResponse(int markedCount, long unreadCount) {
    }

    public record UnreadCountResponse(long unreadCount) {
    }
}
