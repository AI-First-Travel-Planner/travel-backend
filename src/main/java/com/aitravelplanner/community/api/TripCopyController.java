package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.aitravelplanner.community.api.dto.TripCopyRequest;
import com.aitravelplanner.community.application.TripCopyService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** {@code community-api.md} v0.1.2 §2.9: chép chuyến được chia sẻ. */
@RestController
public class TripCopyController {

    private final TripCopyService service;
    private final IdempotentExecution idempotent;

    public TripCopyController(TripCopyService service, IdempotentExecution idempotent) {
        this.service = service;
        this.idempotent = idempotent;
    }

    @PostMapping(ApiPaths.COMMUNITY_SHARED_TRIP_COPIES)
    @Idempotent
    public ResponseEntity<ApiResponse<Copied>> copy(@CurrentAccount AccountRef account,
                                                    @PathVariable String sharedTripId,
                                                    @RequestBody TripCopyRequest request) {
        // Tạo chuyến, chép lịch, ghi nhận và chốt bản ghi idempotency trong một giao dịch; chặng tính sau khi commit.
        AtomicReference<TripCopyService.Result> copied = new AtomicReference<>();
        ResponseEntity<ApiResponse<Copied>> response = idempotent.runEntity(() -> {
            TripCopyService.Result r = service.copy(account, sharedTripId, request.startDate(), request.budgetVnd(),
                    request.travelerCount());
            copied.set(r);
            return ResponseEntity.status(r.isNew() ? HttpStatus.CREATED : HttpStatus.OK)
                    .body(ApiResponse.ok(new Copied(r.tripId(), r.isNew())));
        });
        if (copied.get() != null) {
            service.routeLegs(account, copied.get());
        }
        return response;
    }

    /** {@code { tripId, isNew }}. */
    public record Copied(UUID tripId, boolean isNew) {
    }
}
