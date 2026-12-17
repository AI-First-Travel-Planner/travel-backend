package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.aitravelplanner.community.api.dto.TripShareRequest;
import com.aitravelplanner.community.api.dto.TripShareResponse;
import com.aitravelplanner.community.application.TripShareService;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** {@code community-api.md} v0.1.2 §2.5: cài đặt chia sẻ chuyến, đổi link, chuyến đang chia sẻ của mình. */
@RestController
public class TripShareController {

    private final TripShareService service;
    private final IdempotentExecution idempotent;

    public TripShareController(TripShareService service, IdempotentExecution idempotent) {
        this.service = service;
        this.idempotent = idempotent;
    }

    @GetMapping(ApiPaths.COMMUNITY_TRIP_SHARE)
    public ApiResponse<TripShareResponse> get(@CurrentAccount AccountRef account, @PathVariable String tripId) {
        return ApiResponse.ok(TripShareResponse.from(service.get(account, tripId)));
    }

    /** Tự idempotent. */
    @PutMapping(ApiPaths.COMMUNITY_TRIP_SHARE)
    public ApiResponse<TripShareResponse> put(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                              @RequestBody TripShareRequest body) {
        return ApiResponse.ok(TripShareResponse.from(service.replace(account, tripId, body.getLevel(),
                body.getShowDates(), body.getShowCost(), body.captionPresent(), body.getCaption())));
    }

    @GetMapping(ApiPaths.COMMUNITY_ME_SHARES)
    public ApiResponse<List<MyShare>> mine(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        SharedTripRepository.Page<SharedTripRepository.ShareRef> page = service.listShared(account, limit, offset);
        return ApiResponse.page(page.items().stream()
                        .map(r -> new MyShare(r.tripId(), r.sharedTripId(), r.level().value())).toList(),
                new ApiResponse.Pagination(limit, offset, page.total()));
    }

    /** Một dòng {@code GET /me/shares}. */
    public record MyShare(UUID tripId, UUID sharedTripId, String level) {
    }

    /** Đổi token và chốt bản ghi idempotency trong một giao dịch (BUG-003). */
    @PostMapping(ApiPaths.COMMUNITY_TRIP_SHARE_LINK_ROTATION)
    @Idempotent
    public ApiResponse<TripShareResponse> rotate(@CurrentAccount AccountRef account, @PathVariable String tripId) {
        return idempotent.run(HttpStatus.OK,
                () -> ApiResponse.ok(TripShareResponse.from(service.rotateLink(account, tripId))));
    }
}
